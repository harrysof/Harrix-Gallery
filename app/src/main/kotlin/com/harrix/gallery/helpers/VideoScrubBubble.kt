package com.harrix.gallery.helpers

import android.view.View
import android.widget.SeekBar
import android.widget.TextView

/** Small floating time pill shown above the progress row while scrubbing. */
object VideoScrubBubble {
    fun showAtSeekBar(
        bubble: TextView,
        overlay: View,
        bottomBar: View,
        seekBar: SeekBar,
        fraction: Float,
        text: CharSequence,
    ) {
        val gap = 8f * overlay.resources.displayMetrics.density
        val f = fraction.coerceIn(0f, 1f)
        prepare(bubble, overlay, text, gap)
        val centerX = bottomBar.x + seekBar.x + f * seekBar.width
        placeHorizontally(bubble, overlay, centerX, gap)
        bubble.y = (bottomBar.y - bubble.measuredHeight - gap * 0.75f).coerceAtLeast(gap)
    }

    fun showCentered(
        bubble: TextView,
        overlay: View,
        bottomBar: View,
        text: CharSequence,
    ) {
        val gap = 8f * overlay.resources.displayMetrics.density
        prepare(bubble, overlay, text, gap)
        bubble.x = ((overlay.width - bubble.measuredWidth) / 2f).coerceAtLeast(gap)
        bubble.y = (bottomBar.y - bubble.measuredHeight - gap * 1.5f).coerceAtLeast(gap)
    }

    fun hide(bubble: TextView) {
        bubble.visibility = View.GONE
    }

    private fun prepare(bubble: TextView, overlay: View, text: CharSequence, gap: Float) {
        bubble.text = text
        bubble.visibility = View.VISIBLE
        val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        bubble.measure(spec, spec)
        if (bubble.measuredWidth > overlay.width - gap * 2 && overlay.width > 0) {
            bubble.measure(
                View.MeasureSpec.makeMeasureSpec((overlay.width - gap * 2).toInt(), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
        }
    }

    private fun placeHorizontally(bubble: TextView, overlay: View, centerX: Float, gap: Float) {
        val maxX = (overlay.width - bubble.measuredWidth - gap).coerceAtLeast(gap)
        bubble.x = (centerX - bubble.measuredWidth / 2f).coerceIn(gap, maxX)
    }
}
