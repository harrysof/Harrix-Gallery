package com.harrix.gallery.helpers

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Subtle 1dp hairline drawn over rounded thumbnails. A faint dark outer edge plus a soft
 * light inner edge keeps the border legible over both bright and dark photos.
 */
class MetallicOutlineDrawable(density: Float, val cornerRadius: Float) : Drawable() {
    private val strokeWidth = (1f * density).coerceAtLeast(1f)
    private val rect = RectF()
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.strokeWidth = this@MetallicOutlineDrawable.strokeWidth
        color = 0x33000000
    }
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.strokeWidth = (0.75f * density).coerceAtLeast(1f)
        color = 0x38FFFFFF
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        val inset = strokeWidth / 2f
        rect.set(
            bounds.left + inset,
            bounds.top + inset,
            bounds.right - inset,
            bounds.bottom - inset
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, darkPaint)
        val inner = strokeWidth * 0.75f
        rect.inset(inner, inner)
        canvas.drawRoundRect(rect, (cornerRadius - inner).coerceAtLeast(0f), (cornerRadius - inner).coerceAtLeast(0f), lightPaint)
    }

    override fun setAlpha(alpha: Int) {
        darkPaint.alpha = (0x33 * alpha / 255)
        lightPaint.alpha = (0x38 * alpha / 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        darkPaint.colorFilter = colorFilter
        lightPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
