package com.harrix.gallery.helpers

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.harrix.gallery.R
import kotlin.math.roundToInt

/**
 * Uniform spacing for the rounded home-folder grid.
 *
 * Every cell gets the same horizontal inset so all columns keep exactly the same width at every
 * span count. The outer side margin is applied as RecyclerView padding instead of per-column
 * margins, which previously made the middle columns wider than the edge columns.
 */
class FolderGridSpacingDecoration(context: Context) : RecyclerView.ItemDecoration() {
    private val halfGap = (context.resources.getDimension(R.dimen.album_grid_gap) / 2f).roundToInt()
    private val verticalSpacing = context.resources.getDimensionPixelSize(R.dimen.album_grid_vertical_spacing)

    var enabled: Boolean = true

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        if (!enabled) return
        val layoutManager = parent.layoutManager as? GridLayoutManager ?: return
        if (layoutManager.orientation != RecyclerView.VERTICAL) return
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) return
        outRect.left = halfGap
        outRect.right = halfGap
        outRect.bottom = verticalSpacing
    }
}
