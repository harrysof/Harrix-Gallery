package com.harrix.gallery.helpers

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.harrix.gallery.models.Medium
import com.harrix.gallery.models.ThumbnailItem

class GridSpacingItemDecoration(
    val spanCount: Int, val spacing: Int, val isScrollingHorizontally: Boolean, val addSideSpacing: Boolean,
    var items: ArrayList<ThumbnailItem>, val useGridPosition: Boolean
) : RecyclerView.ItemDecoration() {

    override fun toString() = "spanCount: $spanCount, spacing: $spacing, isScrollingHorizontally: $isScrollingHorizontally, addSideSpacing: $addSideSpacing, " +
        "items: ${items.hashCode()}, useGridPosition: $useGridPosition"

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        if (spacing <= 1) {
            return
        }

        val position = parent.getChildAdapterPosition(view)
        val medium = items.getOrNull(position) as? Medium ?: return
        val gridPositionToUse = if (useGridPosition) medium.gridPosition else position
        // Follow the live GridLayoutManager span count so cells stay aligned while a pinch
        // reflow temporarily changes the column count before the settle callback refreshes this.
        val liveSpanCount = ((parent.layoutManager as? GridLayoutManager)?.spanCount ?: spanCount)
            .coerceAtLeast(1)
        val column = gridPositionToUse % liveSpanCount

        if (isScrollingHorizontally) {
            if (addSideSpacing) {
                outRect.top = spacing - column * spacing / liveSpanCount
                outRect.bottom = (column + 1) * spacing / liveSpanCount
                outRect.right = spacing

                if (position < liveSpanCount) {
                    outRect.left = spacing
                }
            } else {
                outRect.top = column * spacing / liveSpanCount
                outRect.bottom = spacing - (column + 1) * spacing / liveSpanCount
                if (position >= liveSpanCount) {
                    outRect.left = spacing
                }
            }
        } else {
            if (addSideSpacing) {
                outRect.left = spacing - column * spacing / liveSpanCount
                outRect.right = (column + 1) * spacing / liveSpanCount
                outRect.bottom = spacing

                if (position < liveSpanCount && !useGridPosition) {
                    outRect.top = spacing
                }
            } else {
                outRect.left = column * spacing / liveSpanCount
                outRect.right = spacing - (column + 1) * spacing / liveSpanCount

                if (gridPositionToUse >= liveSpanCount) {
                    outRect.top = spacing
                }
            }
        }
    }
}
