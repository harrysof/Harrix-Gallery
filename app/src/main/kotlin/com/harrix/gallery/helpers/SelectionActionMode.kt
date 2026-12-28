package com.harrix.gallery.helpers

import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.widget.PopupMenu

/**
 * Implemented by directory / media adapters so the custom bottom selection bar can drive the
 * same selection state and actions as the original contextual action mode.
 */
interface SelectionAdapterActions {
    fun selectionCount(): Int

    fun selectionTotalCount(): Int

    fun toggleSelectAllSelection()

    fun finishSelection()

    fun performSelectionAction(itemId: Int)
}

/** Identifies which kind of selection toolbar configuration is in use. */
enum class SelectionKind {
    FOLDERS,
    MEDIA,
}

/**
 * Lightweight [ActionMode] implementation that stays invisible. The framework action mode
 * overlay toolbar is replaced by the app's own selection header (count + select all) and the
 * bottom selection bar, while the adapter callback still drives menu inflation, preparation,
 * action dispatch and teardown exactly like before.
 */
class SelectionActionMode(
    private val context: Context,
    private val callback: ActionMode.Callback,
    private val listener: Listener,
) : ActionMode() {

    interface Listener {
        fun onSelectionModeCreated(mode: SelectionActionMode)
        fun onSelectionModeInvalidated(mode: SelectionActionMode)
        fun onSelectionModeFinished(mode: SelectionActionMode)
    }

    private val popupMenu = PopupMenu(context, View(context))
    private val actionMenu: Menu = popupMenu.menu
    private var created = false
    private var isFinished = false
    private var currentTitle: CharSequence? = null
    private var customView: View? = null

    val isActive: Boolean
        get() = created && !isFinished

    /**
     * Runs the adapter's create/prepare callbacks and notifies the UI listener.
     * Must be called exactly once right after construction.
     */
    fun start(): ActionMode? {
        if (created) return this
        created = callback.onCreateActionMode(this, actionMenu)
        if (!created) {
            isFinished = true
            return null
        }
        listener.onSelectionModeCreated(this)
        callback.onPrepareActionMode(this, actionMenu)
        listener.onSelectionModeInvalidated(this)
        return this
    }

    fun performItemAction(item: MenuItem): Boolean {
        if (!isActive) return false
        return callback.onActionItemClicked(this, item)
    }

    override fun finish() {
        if (isFinished) return
        isFinished = true
        if (created) {
            callback.onDestroyActionMode(this)
        }
        listener.onSelectionModeFinished(this)
    }

    override fun invalidate() {
        if (!isActive) return
        callback.onPrepareActionMode(this, actionMenu)
        listener.onSelectionModeInvalidated(this)
    }

    override fun getMenu(): Menu = actionMenu

    override fun getMenuInflater(): MenuInflater = MenuInflater(context)

    override fun getTitle(): CharSequence? = currentTitle

    override fun setTitle(title: CharSequence?) {
        currentTitle = title
    }

    override fun setTitle(resId: Int) {
        currentTitle = context.getString(resId)
    }

    override fun getSubtitle(): CharSequence? = null

    override fun setSubtitle(subtitle: CharSequence?) {
        // The selection header only displays the selected item count.
    }

    override fun setSubtitle(resId: Int) {
        // The selection header only displays the selected item count.
    }

    override fun setCustomView(view: View?) {
        customView = view
    }

    override fun getCustomView(): View? = customView

    override fun getTitleOptionalHint(): Boolean = false

    override fun setTitleOptionalHint(optional: Boolean) {}

    override fun isTitleOptional(): Boolean = false
}
