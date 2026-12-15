package org.fossify.gallery.extensions

import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import org.fossify.commons.extensions.toast
import kotlin.math.roundToInt

fun View.sendFakeClick(x: Float, y: Float) {
    val uptime = SystemClock.uptimeMillis()
    val event = MotionEvent.obtain(uptime, uptime, MotionEvent.ACTION_DOWN, x, y, 0)
    dispatchTouchEvent(event)
    event.action = MotionEvent.ACTION_UP
    dispatchTouchEvent(event)
}

fun View.showContentDescriptionOnLongClick() {
    setOnLongClickListener {
        val contentDescription = contentDescription
        if (contentDescription != null) {
            context.toast(contentDescription.toString())
        }
        true
    }
}

fun TextView.applyExtendedDetailsAppearance(scalePercent: Int, opacityPercent: Int) {
    val scale = scalePercent.coerceIn(50, 150) / 100f
    val baseTextSizePx = resources.getDimension(org.fossify.commons.R.dimen.smaller_text_size)
    setTextSize(TypedValue.COMPLEX_UNIT_PX, baseTextSizePx * scale)

    val basePadding = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.medium_margin)
    val padding = (basePadding * scale).roundToInt().coerceAtLeast(0)
    setPadding(padding, padding, padding, padding)

    background?.mutate()?.alpha = (opacityPercent.coerceIn(0, 100) * 255f / 100f).roundToInt()
}
