package com.harrix.gallery.helpers

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Very thin grey metallic hairline used around album covers and media thumbnails.
 * Drawn as a view overlay so it follows rounded corners without changing bitmap decoding.
 */
class MetallicOutlineDrawable(density: Float, val cornerRadius: Float) : Drawable() {
    private val strokeWidth = (0.8f * density).coerceAtLeast(1f)
    private val rect = RectF()
    private val shaderMatrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.strokeWidth = this@MetallicOutlineDrawable.strokeWidth
    }
    private val gradient = LinearGradient(
        0f, 0f, 1f, 1f,
        intArrayOf(
            0xB39AA0AB.toInt(), 0xFFE6EAF2.toInt(), 0x99838894.toInt(),
            0xFFD4DAE3.toInt(), 0xB38F95A1.toInt()
        ),
        floatArrayOf(0f, 0.24f, 0.48f, 0.74f, 1f),
        Shader.TileMode.CLAMP
    )

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        shaderMatrix.setScale(bounds.width().toFloat(), bounds.height().toFloat())
        gradient.setLocalMatrix(shaderMatrix)
        paint.shader = gradient
        val inset = strokeWidth / 2f
        rect.set(
            bounds.left + inset,
            bounds.top + inset,
            bounds.right - inset,
            bounds.bottom - inset
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
