package com.harrix.gallery.extensions

import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import org.fossify.commons.extensions.toast
import com.harrix.gallery.R
import com.harrix.gallery.helpers.MetallicOutlineDrawable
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

fun ImageView.applyMetallicThumbnailOutline(cornerRadiusPx: Float) {
    val existing = getTag(R.id.metallic_outline_tag) as? MetallicOutlineDrawable
    if (existing != null && existing.cornerRadius == cornerRadiusPx && foreground === existing) {
        return
    }
    val outline = MetallicOutlineDrawable(resources.displayMetrics.density, cornerRadiusPx)
    // A ViewOverlay drawable never receives bounds automatically, which made the old
    // overlay outline invisible. A foreground drawable is sized by the framework and is
    // drawn above the thumbnail image, so it works for every thumbnail style.
    foreground = outline
    setTag(R.id.metallic_outline_tag, outline)
}
