package com.harrix.gallery.views

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import kotlin.math.ceil

/**
 * Right-aligned action rail anchored to the bottom of its available height.
 * Keeps 48dp touch targets and wraps into additional columns on short (landscape) screens.
 */
class HxVideoRail @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    init {
        clipChildren = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableWidth = MeasureSpec.getSize(widthMeasureSpec)
        val availableHeight = MeasureSpec.getSize(heightMeasureSpec)
        val count = childCount
        if (count == 0) {
            setMeasuredDimension(0, availableHeight)
            return
        }
        val childWidthSpec = MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(availableHeight, MeasureSpec.AT_MOST)
        for (i in 0 until count) {
            getChildAt(i).measure(childWidthSpec, childHeightSpec)
        }
        val childWidth = getChildAt(0).measuredWidth
        val childHeight = getChildAt(0).measuredHeight
        val maxRows = if (childHeight > 0) (availableHeight / childHeight).coerceAtLeast(1) else count
        val columns = ceil(count.toDouble() / maxRows.toDouble()).toInt().coerceAtLeast(1)
        setMeasuredDimension(childWidth * columns, availableHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val count = childCount
        if (count == 0) return
        val cellWidth = getChildAt(0).measuredWidth
        val cellHeight = getChildAt(0).measuredHeight
        if (cellWidth <= 0 || cellHeight <= 0) return

        val viewWidth = r - l
        val viewHeight = b - t
        val maxRows = (viewHeight / cellHeight).coerceAtLeast(1)
        val columns = ceil(count.toDouble() / maxRows.toDouble()).toInt().coerceAtLeast(1)

        val basePerColumn = count / columns
        val extra = count % columns
        var index = 0
        for (column in 0 until columns) {
            val countInColumn = basePerColumn + if (column < extra) 1 else 0
            val columnRight = viewWidth - (columns - 1 - column) * cellWidth
            val columnLeft = columnRight - cellWidth
            val topStart = viewHeight - countInColumn * cellHeight
            for (i in 0 until countInColumn) {
                val child = getChildAt(index++)
                val top = topStart + i * cellHeight
                child.layout(columnLeft, top, columnRight, top + cellHeight)
            }
        }
    }
}
