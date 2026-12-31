package com.harrix.gallery.views

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.MaterialToolbar
import com.harrix.gallery.R
import com.harrix.gallery.compose.HarrixTheme
import com.harrix.gallery.compose.HomeMenuAction
import com.harrix.gallery.compose.HomeTopBarContent
import com.harrix.gallery.compose.HomeTopBarMenuState
import com.harrix.gallery.compose.resolveHarrixColors
import org.fossify.commons.activities.BaseSimpleActivity
import com.harrix.gallery.helpers.SelectionHeader
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.views.MyAppBarLayout

/**
 * Main-screen-only Compose header. The MaterialToolbar stays in the hierarchy purely as the
 * source of truth for the existing menu, hidden-menu settings and third-party intent menus.
 */
class HomeTopBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : MyAppBarLayout(context, attrs, defStyleAttr), SelectionHeader {

    var isSearchOpen by mutableStateOf(false)
        private set

    override var isSelectionMode by mutableStateOf(false)
        private set

    var onSearchOpenListener: (() -> Unit)? = null
    var onSearchClosedListener: (() -> Unit)? = null
    var onSearchTextChangedListener: ((text: String) -> Unit)? = null
    var onNavigateBackClickListener: (() -> Unit)? = null
    var onSearchBackPressedListener: (() -> Unit)? = null
    override var onSelectionCloseListener: (() -> Unit)? = null
    override var onSelectionSelectAllListener: (() -> Unit)? = null
    var onMenuItemClickListener: ((MenuItem) -> Boolean)? = null

    private val toolbarView = MaterialToolbar(context).apply {
        visibility = View.GONE
    }
    private val composeView = ComposeView(context).apply {
        id = R.id.home_top_bar_compose
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }

    override val toolbar: MaterialToolbar
        get() = toolbarView

    private var colors by mutableStateOf(resolveHarrixColors(context))
    private var collapseFraction by mutableFloatStateOf(0f)
    private var query by mutableStateOf("")
    private var hint by mutableStateOf(context.getString(org.fossify.commons.R.string.search))
    private var focusRequestKey by mutableIntStateOf(0)
    private var menuVersion by mutableIntStateOf(0)
    private var selectionCount by mutableIntStateOf(0)
    private var selectionAllSelected by mutableStateOf(false)
    private var selectionCanSelectAll by mutableStateOf(false)
    private var useArrowIcon by mutableStateOf(false)

    init {
        orientation = VERTICAL
        setBackgroundColor(colors.background.toArgb())
        addView(toolbarView, AppBarLayout.LayoutParams(0, 0))
        addView(composeView, AppBarLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        composeView.setContent {
            val menuState = remember(menuVersion) { buildMenuState() }
            val currentColors = colors
            HarrixTheme(currentColors) {
                HomeTopBarContent(
                    colors = currentColors,
                    collapseFraction = if (useArrowIcon) 0f else collapseFraction,
                    isSelectionMode = isSelectionMode,
                    selectionCount = selectionCount,
                    selectionAllSelected = selectionAllSelected,
                    selectionCanSelectAll = selectionCanSelectAll,
                    isSearchOpen = isSearchOpen,
                    query = query,
                    hint = hint,
                    menuState = menuState,
                    focusRequestKey = focusRequestKey,
                    onQueryChange = ::updateQuery,
                    onOpenSearch = ::openSearch,
                    onCloseSearch = ::closeSearch,
                    onSelectionClose = { onSelectionCloseListener?.invoke() },
                    onSelectionToggleAll = { onSelectionSelectAllListener?.invoke() },
                    onAction = ::performMenuAction,
                    onMoreAction = ::performMenuAction,
                )
            }
        }
    }

    fun setupMenu() = Unit

    fun syncMenu() {
        menuVersion++
    }

    fun getCurrentQuery() = query

    fun updateHintText(text: String) {
        if (hint != text) {
            hint = text
        }
    }

    fun focusView() {
        openSearch()
    }

    fun openSearch() {
        if (isSearchOpen || isSelectionMode) return
        isSearchOpen = true
        focusRequestKey++
        onSearchOpenListener?.invoke()
    }

    fun closeSearch() {
        val wasOpen = isSearchOpen
        isSearchOpen = false
        val hadQuery = query.isNotEmpty()
        if (hadQuery) {
            query = ""
            onSearchTextChangedListener?.invoke("")
        }
        (context as? Activity)?.hideKeyboard()
        if (wasOpen) {
            onSearchClosedListener?.invoke()
        }
    }

    override fun enterSelectionMode() {
        if (isSearchOpen) {
            closeSearch()
        }
        isSelectionMode = true
    }

    override fun exitSelectionMode() {
        if (!isSelectionMode) return
        isSelectionMode = false
    }

    override fun updateSelectionState(count: Int, allSelected: Boolean, canSelectAll: Boolean) {
        selectionCount = count
        selectionAllSelected = allSelected
        selectionCanSelectAll = canSelectAll
    }

    fun onGridScrolled(dy: Int) {
        if (isSelectionMode || useArrowIcon) return
        val range = 38f * resources.displayMetrics.density
        val next = (collapseFraction + dy / range).coerceIn(0f, 1f)
        if (next != collapseFraction) {
            collapseFraction = next
        }
    }

    fun resetCollapse() {
        if (collapseFraction != 0f) {
            collapseFraction = 0f
        }
    }

    fun updateColors() {
        val next = resolveHarrixColors(context)
        colors = next
        setBackgroundColor(next.background.toArgb())
        (context as? BaseSimpleActivity)?.updateTopBarColors(this, next.background.toArgb())
    }

    @Suppress("unused", "DEPRECATION")
    fun toggleHideOnScroll(hideOnScroll: Boolean) = Unit

    fun toggleForceArrowBackIcon(useArrowBack: Boolean) {
        useArrowIcon = useArrowBack
    }

    private fun updateQuery(text: String) {
        if (query == text) return
        query = text
        onSearchTextChangedListener?.invoke(text)
    }

    private fun performMenuAction(itemId: Int) {
        val item = toolbarView.menu.findItem(itemId) ?: return
        if (!item.isEnabled) return
        onMenuItemClickListener?.invoke(item)
    }

    private fun buildMenuState(): HomeTopBarMenuState {
        val menu = toolbarView.menu
        val directActions = ArrayList<HomeMenuAction>(2)
        val directIds = HashSet<Int>()

        fun addDirect(id: Int, iconRes: Int) {
            val item = menu.findItem(id) ?: return
            if (!item.isVisible) return
            directIds.add(id)
            directActions.add(
                HomeMenuAction(
                    id = item.itemId,
                    title = item.title?.toString().orEmpty(),
                    iconRes = iconRes,
                    enabled = item.isEnabled,
                )
            )
        }

        addDirect(R.id.sort, R.drawable.ic_sort_vector)
        val recycleItem = menu.findItem(R.id.open_recycle_bin)
        if (recycleItem != null && recycleItem.isVisible) {
            addDirect(R.id.open_recycle_bin, R.drawable.ic_recycle_bin_vector)
        } else {
            addDirect(R.id.filter, R.drawable.ic_filter_vector)
        }

        val showSearch = menu.findItem(R.id.search)?.isVisible != false
        val overflow = (0 until menu.size())
            .map { menu.getItem(it) }
            .filter { it.isVisible && it.itemId != R.id.search && !directIds.contains(it.itemId) }
            .map {
                HomeMenuAction(
                    id = it.itemId,
                    title = it.title?.toString().orEmpty(),
                    iconRes = R.drawable.ic_three_dots_vector,
                    enabled = it.isEnabled,
                )
            }

        return HomeTopBarMenuState(
            showSearch = showSearch,
            directActions = directActions,
            overflowActions = overflow,
        )
    }
}
