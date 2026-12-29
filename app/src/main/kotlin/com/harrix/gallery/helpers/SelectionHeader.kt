package com.harrix.gallery.helpers

/**
 * Shared selection-mode contract implemented by both the Compose home header and the XML
 * media/search header so the same floating selection bar can drive every selection screen.
 */
interface SelectionHeader {
    var onSelectionCloseListener: (() -> Unit)?
    var onSelectionSelectAllListener: (() -> Unit)?
    val isSelectionMode: Boolean
    fun enterSelectionMode()
    fun exitSelectionMode()
    fun updateSelectionState(count: Int, allSelected: Boolean, canSelectAll: Boolean)
}
