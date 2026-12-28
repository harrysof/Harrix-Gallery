package com.harrix.gallery.helpers

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import android.widget.LinearLayout
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.harrix.gallery.R
import com.harrix.gallery.activities.SimpleActivity
import com.harrix.gallery.databinding.ItemSelectionActionBinding
import com.harrix.gallery.databinding.ViewSelectionBarBinding
import com.harrix.gallery.extensions.config
import com.harrix.gallery.views.HarrixSearchMenu
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

/**
 * Samsung-style selection experience: the contextual action bar is replaced by a large
 * "N selected" header with a select-all pill and a rounded bottom action bar. Quick actions
 * shown in the bar are user configurable; everything else stays available under More.
 */
class SelectionBarController(
    private val activity: SimpleActivity,
    private val coordinator: CoordinatorLayout,
    private val topBar: HarrixSearchMenu,
    private val recycler: androidx.recyclerview.widget.RecyclerView,
    private val kind: SelectionKind,
) : SelectionActionMode.Listener {

    private val density = activity.resources.displayMetrics.density
    private val binding = ViewSelectionBarBinding.inflate(activity.layoutInflater, coordinator, false)
    private var mode: SelectionActionMode? = null
    private var adapter: SelectionAdapterActions? = null
    private var baseRecyclerBottomPadding = -1
    private var originalClipToPadding = true
    private var barShown = false

    val isActive: Boolean
        get() = mode?.isActive == true

    init {
        val params = CoordinatorLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM
        }
        coordinator.addView(binding.root, params)
        originalClipToPadding = recycler.clipToPadding

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bottom = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            ).bottom
            view.updatePadding(bottom = (8f * density).toInt() + bottom)
            if (barShown) {
                view.post { updateRecyclerPadding() }
            }
            insets
        }

        topBar.onSelectionCloseListener = {
            adapter?.finishSelection()
        }
        topBar.onSelectionSelectAllListener = {
            adapter?.toggleSelectAllSelection()
        }
        binding.root.doOnLayout {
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
        topBar.exitSelectionMode()
        hideBar()
    }

    /** Re-applies theme colors, e.g. after the activity refreshed its menu colors. */
    fun updateColors() {
        refreshColors()
    }

    fun release() {
        mode = null
        adapter = null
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
        rebuildBar(activeMode, activeAdapter)
        refreshColors()
        showBar()
    }

    private fun rebuildBar(activeMode: SelectionActionMode, activeAdapter: SelectionAdapterActions) {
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
        val showMore = moreItems.isNotEmpty()

        binding.selectionBarActions.removeAllViews()
        quickItems.forEach { item ->
            val view = createQuickItemView(item, activeMode)
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (2f * density).toInt()
                marginEnd = (2f * density).toInt()
            }
            binding.selectionBarActions.addView(view, params)
        }
        if (showMore) {
            lateinit var moreView: View
            moreView = createQuickItemView(
                item = null,
                activeMode = activeMode,
                titleOverride = activity.getString(R.string.more),
                iconOverride = R.drawable.ic_three_dots_vector,
                onClick = {
                    showMoreMenu(moreView, moreItems, activeMode)
                }
            )
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (2f * density).toInt()
                marginEnd = (2f * density).toInt()
            }
            binding.selectionBarActions.addView(moreView, params)
        }
        if (binding.selectionBarActions.childCount == 0) {
            hideBar()
        }
    }

    private fun createQuickItemView(
        item: MenuItem?,
        activeMode: SelectionActionMode,
        titleOverride: String? = null,
        iconOverride: Int? = null,
        onClick: (() -> Unit)? = null,
    ): View {
        val itemBinding = ItemSelectionActionBinding.inflate(
            LayoutInflater.from(activity),
            binding.selectionBarActions,
            false
        )
        val key = item?.let { keyOf(it) }
        val title = titleOverride ?: item?.title?.toString().orEmpty()
        itemBinding.selectionActionLabel.text = title
        if (iconOverride != null) {
            itemBinding.selectionActionIcon.setImageResource(iconOverride)
        } else {
            applyActionIcon(itemBinding.selectionActionIcon, item, key)
        }
        itemBinding.root.contentDescription = title
        itemBinding.root.setOnClickListener {
            onClick?.invoke() ?: item?.let { performItem(it, activeMode, itemBinding.root) }
        }
        return itemBinding.root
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
            performItem(child, activeMode, anchor)
            true
        }
        popup.show()
    }

    /**
     * Bottom-right overflow: the same anchored overflow menu as the toolbar's top-right
     * three-dot menu, simply moved down with the selection bar. Every remaining action is
     * listed in the original menu order and nested submenus are kept intact.
     */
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
            performItem(item, activeMode, anchor)
            true
        }
        popup.show()
    }

    private fun performItem(item: MenuItem, activeMode: SelectionActionMode, anchor: View? = null) {
        val subMenu = item.subMenu
        if (subMenu != null && anchor != null) {
            showSubmenu(anchor, item, activeMode)
            return
        }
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

    private fun applyActionIcon(imageView: android.widget.ImageView, item: MenuItem?, key: String?) {
        val mapped = iconResForKey(key)
        if (mapped != null) {
            imageView.setImageResource(mapped)
            return
        }
        val drawable = item?.icon?.constantState?.newDrawable()?.mutate()
        if (drawable != null) {
            imageView.setImageDrawable(drawable)
        } else {
            imageView.setImageResource(R.drawable.ic_more_horiz_vector)
        }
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
        binding.root.isVisible = true
        if (HxMotion.animationsEnabled(activity)) {
            binding.root.alpha = 0f
            binding.root.translationY = 22f * density
            binding.root.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(HxMotion.STANDARD)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        } else {
            binding.root.alpha = 1f
            binding.root.translationY = 0f
        }
        binding.root.post { updateRecyclerPadding() }
    }

    private fun hideBar() {
        if (!barShown) {
            binding.root.isVisible = false
            return
        }
        barShown = false
        restoreRecyclerPadding()
        binding.root.animate().cancel()
        if (HxMotion.animationsEnabled(activity)) {
            binding.root.animate()
                .alpha(0f)
                .translationY(18f * density)
                .setDuration(HxMotion.FAST)
                .withEndAction {
                    if (!barShown) {
                        binding.root.isVisible = false
                        binding.root.alpha = 1f
                        binding.root.translationY = 0f
                    }
                }
                .start()
        } else {
            binding.root.alpha = 1f
            binding.root.translationY = 0f
            binding.root.isVisible = false
        }
    }

    private fun updateRecyclerPadding() {
        if (!barShown) return
        if (baseRecyclerBottomPadding < 0) {
            baseRecyclerBottomPadding = recycler.paddingBottom
        }
        val barHeight = binding.root.height.takeIf { it > 0 } ?: (binding.root.measuredHeight)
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
        val backgroundColor = activity.getProperBackgroundColor()
        val textColor = activity.getProperTextColor()
        val density = activity.resources.displayMetrics.density
        val surface = ColorUtils.blendARGB(backgroundColor, textColor, 0.075f)
        val hairline = ColorUtils.blendARGB(backgroundColor, textColor, 0.13f)

        val barBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                24f * density, 24f * density,
                24f * density, 24f * density,
                0f, 0f, 0f, 0f
            )
            setColor(surface)
            setStroke((0.8f * density).toInt().coerceAtLeast(1), hairline)
        }
        binding.root.background = barBackground

        val tint = ColorStateList.valueOf(textColor)
        for (i in 0 until binding.selectionBarActions.childCount) {
            val child = binding.selectionBarActions.getChildAt(i)
            val icon = child.findViewById<android.widget.ImageView>(R.id.selection_action_icon)
            val label = child.findViewById<TextView>(R.id.selection_action_label)
            icon?.imageTintList = tint
            label?.setTextColor(textColor)
        }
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
