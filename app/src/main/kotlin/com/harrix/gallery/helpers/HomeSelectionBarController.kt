package com.harrix.gallery.helpers

import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.widget.PopupMenu
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import com.harrix.gallery.R
import com.harrix.gallery.activities.SimpleActivity
import com.harrix.gallery.compose.HarrixColors
import com.harrix.gallery.compose.HarrixTheme
import com.harrix.gallery.compose.HomeSelectionBarContent
import com.harrix.gallery.compose.HomeSelectionBarUiState
import com.harrix.gallery.compose.SelectionActionUi
import com.harrix.gallery.compose.SelectionMenuActionUi
import com.harrix.gallery.compose.resolveHarrixColors
import com.harrix.gallery.extensions.config

/**
 * Compose selection bar for the redesigned home screen. SelectionActionMode and adapter
 * callbacks remain the source of truth for actions, visibility and ordering; this class only
 * changes how the quick actions and More button are presented.
 */
class HomeSelectionBarController(
    private val activity: SimpleActivity,
    private val coordinator: CoordinatorLayout,
    private val topBar: SelectionHeader,
    private val recycler: androidx.recyclerview.widget.RecyclerView,
    private val kind: SelectionKind,
) : SelectionActionMode.Listener {

    private val density = activity.resources.displayMetrics.density
    private val composeView = ComposeView(activity).apply {
        id = R.id.home_selection_bar_compose
        visibility = View.GONE
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }
    private var mode: SelectionActionMode? = null
    private var adapter: SelectionAdapterActions? = null
    private var baseRecyclerBottomPadding = -1
    private var originalClipToPadding = true
    private var barShown = false
    private var colors: HarrixColors by mutableStateOf(resolveHarrixColors(activity))
    private var uiState: HomeSelectionBarUiState by mutableStateOf(HomeSelectionBarUiState())
    private var quickMenuItems: List<MenuItem> = emptyList()
    private var moreMenuItemById: Map<Int, MenuItem> = emptyMap()
    private var slideAnimation: SpringAnimation? = null
    private var fadeAnimation: ViewPropertyAnimator? = null

    val isActive: Boolean
        get() = mode?.isActive == true

    init {
        val params = CoordinatorLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.BOTTOM
        }
        coordinator.addView(composeView, params)
        originalClipToPadding = recycler.clipToPadding

        composeView.setContent {
            val currentColors = colors
            val currentState = uiState
            HarrixTheme(currentColors) {
                HomeSelectionBarContent(
                    colors = currentColors,
                    state = currentState,
                    onAction = ::onActionClicked,
                    onMoreAction = ::onMoreActionClicked,
                )
            }
        }

        topBar.onSelectionCloseListener = {
            adapter?.finishSelection()
        }
        topBar.onSelectionSelectAllListener = {
            adapter?.toggleSelectAllSelection()
        }
        composeView.doOnLayout {
            if (barShown) updateRecyclerPadding()
        }
        refreshColors()
    }

    fun startActionMode(callback: android.view.ActionMode.Callback, adapter: SelectionAdapterActions): android.view.ActionMode? {
        mode?.finish()
        this.adapter = adapter
        val newMode = SelectionActionMode(activity, callback, this)
        mode = newMode
        val started = newMode.start()
        if (started == null) {
            mode = null
            this.adapter = null
        }
        return started
    }

    override fun onSelectionModeCreated(mode: SelectionActionMode) {
        if (this.mode !== mode) return
        topBar.enterSelectionMode()
    }

    override fun onSelectionModeInvalidated(mode: SelectionActionMode) {
        if (this.mode !== mode) return
        refreshUi()
    }

    override fun onSelectionModeFinished(mode: SelectionActionMode) {
        if (this.mode !== mode) return
        this.mode = null
        this.adapter = null
        quickMenuItems = emptyList()
        moreMenuItemById = emptyMap()
        topBar.exitSelectionMode()
        hideBar()
    }

    fun updateColors() {
        refreshColors()
    }

    fun release() {
        mode = null
        adapter = null
        slideAnimation?.cancel()
        fadeAnimation?.cancel()
        restoreRecyclerPadding()
        if (topBar.isSelectionMode) {
            topBar.exitSelectionMode()
        }
    }

    private fun refreshUi() {
        val activeAdapter = adapter ?: return
        val activeMode = mode ?: return
        val count = activeAdapter.selectionCount()
        if (count <= 0) return
        val total = activeAdapter.selectionTotalCount()
        val allSelected = total > 0 && count >= total

        topBar.updateSelectionState(count, allSelected, total > 1)
        rebuildBar(activeMode)
        if (uiState.actions.isEmpty() && !uiState.showMore) {
            hideBar()
            return
        }
        refreshColors()
        showBar()
    }

    private fun rebuildBar(activeMode: SelectionActionMode) {
        val menu = activeMode.menu
        val topItems = visibleTopItems(menu)
        val configured = when (kind) {
            SelectionKind.MEDIA -> activity.config.selectionMediaActions
            SelectionKind.FOLDERS -> activity.config.selectionFolderActions
        }
        val quickItems = topItems
            .filter { item ->
                val key = keyOf(item)
                key != null && configured.contains(key)
            }
            .sortedWith(compareBy<MenuItem> { priorityOf(keyOf(it)) }.thenBy { indexOfItem(topItems, it) })
            .take(MAX_QUICK_ACTIONS)

        val quickKeys = quickItems.mapNotNull { keyOf(it) }.toHashSet()
        val moreItems = topItems.filter { item ->
            val key = keyOf(item)
            key == null || !quickKeys.contains(key)
        }

        val menuItemById = HashMap<Int, MenuItem>()
        val moreEntries = ArrayList<SelectionMenuActionUi>()
        moreItems.forEach { item ->
            val subMenu = item.subMenu
            val children = ArrayList<SelectionMenuActionUi>()
            if (subMenu != null) {
                for (i in 0 until subMenu.size()) {
                    val child = subMenu.getItem(i)
                    if (!child.isVisible) continue
                    menuItemById[child.itemId] = child
                    children.add(
                        SelectionMenuActionUi(
                            id = child.itemId,
                            title = child.title?.toString().orEmpty(),
                            enabled = child.isEnabled,
                        )
                    )
                }
            }
            if (children.isNotEmpty()) {
                moreEntries.add(
                    SelectionMenuActionUi(
                        id = item.itemId,
                        title = item.title?.toString().orEmpty(),
                        enabled = item.isEnabled,
                        children = children,
                    )
                )
            } else if (subMenu == null) {
                menuItemById[item.itemId] = item
                moreEntries.add(
                    SelectionMenuActionUi(
                        id = item.itemId,
                        title = item.title?.toString().orEmpty(),
                        enabled = item.isEnabled,
                    )
                )
            }
        }
        quickMenuItems = quickItems
        moreMenuItemById = menuItemById
        uiState = HomeSelectionBarUiState(
            actions = quickItems.map { item ->
                SelectionActionUi(
                    id = item.itemId,
                    title = item.title?.toString().orEmpty(),
                    iconRes = iconResForKey(keyOf(item)) ?: R.drawable.ic_more_horiz_vector,
                    enabled = item.isEnabled,
                )
            },
            moreActions = moreEntries,
            showMore = moreEntries.isNotEmpty(),
        )
    }

    private fun onActionClicked(itemId: Int) {
        val activeMode = mode ?: return
        val item = quickMenuItems.firstOrNull { it.itemId == itemId } ?: return
        if (item.hasSubMenu()) {
            showSubmenu(composeView, item, activeMode)
        } else {
            performItem(item, activeMode)
        }
    }

    private fun onMoreActionClicked(itemId: Int) {
        val activeMode = mode ?: return
        val item = moreMenuItemById[itemId] ?: return
        if (item.hasSubMenu()) return
        performItem(item, activeMode)
    }

    private fun showSubmenu(anchor: View, parent: MenuItem, activeMode: SelectionActionMode) {
        val subMenu = parent.subMenu ?: return
        val popup = PopupMenu(activity, anchor)
        val childById = HashMap<Int, MenuItem>()
        for (i in 0 until subMenu.size()) {
            val child = subMenu.getItem(i)
            if (!child.isVisible) continue
            val added = popup.menu.add(Menu.NONE, child.itemId, popup.menu.size(), child.title)
            added.isEnabled = child.isEnabled
            childById[child.itemId] = child
        }
        if (childById.isEmpty()) return
        popup.setOnMenuItemClickListener { clicked ->
            val child = childById[clicked.itemId] ?: return@setOnMenuItemClickListener false
            performItem(child, activeMode)
            true
        }
        popup.show()
    }

    private fun showMoreMenu(anchor: View, items: List<MenuItem>, activeMode: SelectionActionMode) {
        if (items.isEmpty()) return
        val popup = PopupMenu(activity, anchor)
        val originals = HashMap<Int, MenuItem>()
        fun addItem(target: Menu, source: MenuItem) {
            val subMenu = source.subMenu
            if (subMenu != null) {
                val parent = target.addSubMenu(Menu.NONE, source.itemId, target.size(), source.title)
                parent.item.isEnabled = source.isEnabled
                originals[source.itemId] = source
                for (i in 0 until subMenu.size()) {
                    val child = subMenu.getItem(i)
                    if (child.isVisible) addItem(parent, child)
                }
            } else {
                val added = target.add(Menu.NONE, source.itemId, target.size(), source.title)
                added.isEnabled = source.isEnabled
                originals[source.itemId] = source
            }
        }
        items.forEach { addItem(popup.menu, it) }
        popup.setOnMenuItemClickListener { clicked ->
            val item = originals[clicked.itemId] ?: return@setOnMenuItemClickListener false
            if (item.hasSubMenu()) return@setOnMenuItemClickListener false
            performItem(item, activeMode)
            true
        }
        popup.show()
    }

    private fun performItem(item: MenuItem, activeMode: SelectionActionMode) {
        activeMode.performItemAction(item)
        if (mode === activeMode && activeMode.isActive) {
            activeMode.invalidate()
        }
    }

    private fun visibleTopItems(menu: Menu): List<MenuItem> {
        val result = ArrayList<MenuItem>()
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            if (item.isVisible) {
                result.add(item)
            }
        }
        return result
    }

    private fun indexOfItem(items: List<MenuItem>, target: MenuItem): Int =
        items.indexOfFirst { it.itemId == target.itemId }

    private fun keyOf(item: MenuItem): String? = menuItemStableKey(item, activity.resources)

    private fun priorityOf(key: String?): Int {
        val list = when (kind) {
            SelectionKind.MEDIA -> MEDIA_ACTION_PRIORITY
            SelectionKind.FOLDERS -> FOLDER_ACTION_PRIORITY
        }
        val index = if (key == null) -1 else list.indexOf(key)
        return if (index < 0) 100 else index
    }

    private fun iconResForKey(key: String?): Int? = when (key) {
        "cab_rename" -> R.drawable.ic_rename_vector
        "cab_share" -> R.drawable.ic_share_vector
        "cab_move_to" -> R.drawable.ic_move_vector
        "cab_copy_to" -> R.drawable.ic_copy_vector
        "cab_delete" -> R.drawable.ic_delete_vector
        "cab_edit" -> R.drawable.ic_edit_vector
        "cab_add_to_favorites" -> R.drawable.ic_star_outline_vector
        "cab_remove_from_favorites" -> R.drawable.ic_star_vector
        "cab_rotate", "cab_rotate_right", "cab_rotate_one_eighty" -> R.drawable.ic_rotate_right_vector
        "cab_rotate_left" -> R.drawable.ic_rotate_left_vector
        "cab_properties" -> R.drawable.ic_info_vector
        "cab_compress" -> R.drawable.ic_compress_vector
        "cab_convert" -> R.drawable.ic_convert_vector
        "cab_resize" -> R.drawable.ic_size_vector
        "cab_set_as" -> R.drawable.ic_set_as_vector
        "cab_open_with" -> R.drawable.ic_explore_vector
        "cab_create_shortcut" -> R.drawable.ic_plus_vector
        "cab_hide" -> R.drawable.ic_hide_vector
        "cab_unhide" -> R.drawable.ic_unhide_vector
        "cab_pin" -> R.drawable.ic_pin_vector
        "cab_unpin" -> R.drawable.ic_pin_filled_vector
        "cab_lock" -> R.drawable.ic_lock_vector
        "cab_unlock" -> R.drawable.ic_lock_open_vector
        "cab_exclude" -> R.drawable.ic_explore_off_vector
        "cab_change_cover_image", "cab_select_photo" -> R.drawable.ic_image_vector
        "cab_use_default" -> R.drawable.ic_restore_vector
        "cab_fix_date_taken", "cab_restore_recycle_bin_files" -> R.drawable.ic_restore_vector
        "cab_empty_recycle_bin" -> R.drawable.ic_delete_filled_vector
        "cab_empty_disable_recycle_bin" -> R.drawable.ic_delete_vector
        "cab_move_to_top" -> R.drawable.ic_move_to_top_vector
        "cab_move_to_bottom" -> R.drawable.ic_move_to_bottom_vector
        "cab_change_order" -> R.drawable.ic_drag_handle_vector
        "cab_confirm_selection" -> R.drawable.ic_check_vector
        "cab_select_all" -> R.drawable.ic_select_all_vector
        "cab_resize_or_crop" -> R.drawable.ic_crop_vector
        else -> null
    }

    private fun showBar() {
        if (barShown) return
        barShown = true
        composeView.visibility = View.VISIBLE
        slideAnimation?.cancel()
        fadeAnimation?.cancel()
        if (HxMotion.animationsEnabled(activity)) {
            val offset = 28f * density
            composeView.alpha = 0f
            composeView.translationY = offset
            fadeAnimation = composeView.animate()
                .alpha(1f)
                .setDuration(HxMotion.FAST)
                .setInterpolator(DecelerateInterpolator())
            fadeAnimation?.start()
            slideAnimation = SpringAnimation(composeView, DynamicAnimation.TRANSLATION_Y, 0f).apply {
                setStartValue(offset)
                spring = HxMotion.spring(0f)
                start()
            }
        } else {
            composeView.alpha = 1f
            composeView.translationY = 0f
        }
        composeView.post { updateRecyclerPadding() }
    }

    private fun hideBar() {
        if (!barShown) {
            if (composeView.isVisible) finishHide()
            return
        }
        barShown = false
        restoreRecyclerPadding()
        slideAnimation?.cancel()
        fadeAnimation?.cancel()
        if (HxMotion.animationsEnabled(activity) && composeView.height > 0) {
            val offset = 28f * density
            fadeAnimation = composeView.animate()
                .alpha(0f)
                .setDuration(HxMotion.FAST)
                .withEndAction { finishHide() }
            fadeAnimation?.start()
            slideAnimation = SpringAnimation(composeView, DynamicAnimation.TRANSLATION_Y, offset).apply {
                spring = HxMotion.spring(offset)
                addEndListener { _, _, _, _ ->
                    if (!barShown) finishHide()
                }
                start()
            }
        } else {
            finishHide()
        }
    }

    private fun finishHide() {
        if (barShown) return
        composeView.visibility = View.GONE
        composeView.alpha = 1f
        composeView.translationY = 0f
        fadeAnimation = null
        slideAnimation = null
    }

    private fun updateRecyclerPadding() {
        if (!barShown) return
        if (baseRecyclerBottomPadding < 0) {
            baseRecyclerBottomPadding = recycler.paddingBottom
        }
        val barHeight = composeView.height.takeIf { it > 0 } ?: composeView.measuredHeight
        recycler.clipToPadding = false
        recycler.updatePadding(bottom = baseRecyclerBottomPadding + barHeight + (4f * density).toInt())
    }

    private fun restoreRecyclerPadding() {
        if (baseRecyclerBottomPadding >= 0) {
            recycler.updatePadding(bottom = baseRecyclerBottomPadding)
            recycler.clipToPadding = originalClipToPadding
            baseRecyclerBottomPadding = -1
        }
    }

    private fun refreshColors() {
        colors = resolveHarrixColors(activity)
    }

    private companion object {
        const val MAX_QUICK_ACTIONS = 5

        val MEDIA_ACTION_PRIORITY = listOf(
            "cab_rename", "cab_share", "cab_move_to", "cab_copy_to", "cab_delete", "cab_edit",
            "cab_compress", "cab_convert", "cab_resize", "cab_rotate",
            "cab_add_to_favorites", "cab_remove_from_favorites", "cab_properties",
            "cab_hide", "cab_unhide", "cab_set_as", "cab_open_with",
            "cab_fix_date_taken", "cab_create_shortcut", "cab_restore_recycle_bin_files",
            "cab_confirm_selection"
        )

        val FOLDER_ACTION_PRIORITY = listOf(
            "cab_rename", "cab_move_to", "cab_copy_to", "cab_delete", "cab_properties",
            "cab_pin", "cab_unpin", "cab_hide", "cab_unhide", "cab_lock", "cab_unlock",
            "cab_change_cover_image", "cab_create_shortcut", "cab_exclude",
            "cab_empty_recycle_bin", "cab_empty_disable_recycle_bin"
        )
    }
}
