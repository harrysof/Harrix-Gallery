package org.fossify.gallery.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import org.fossify.gallery.helpers.VideoCropRect
import kotlin.math.abs
import kotlin.math.min

class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var previewBounds: RectF = RectF()
        set(value) {
            field = RectF(value)
            invalidate()
        }

    var crop: VideoCropRect = VideoCropRect()
        set(value) {
            field = value
            invalidate()
        }

    /** Width / height in pixels. Null means free-form. */
    var fixedAspectRatio: Float? = null
        set(value) {
            field = value
            invalidate()
        }

    var isActive: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onCropChanged: ((VideoCropRect, Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
        color = 0xCCFFFFFF.toInt()
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * density
        color = 0x99FFFFFF.toInt()
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.SQUARE
        color = 0xFFFFFFFF.toInt()
    }
    private val handleLength = 18f * density
    private val handleTouchRadius = 30f * density
    private val minSizePx = 56f * density

    private var mode = MODE_NONE
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastX = 0f
    private var lastY = 0f

    init {
        isClickable = true
    }

    fun setCropSilently(newCrop: VideoCropRect) {
        crop = newCrop
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isActive || previewBounds.isEmpty) return
        val cropPx = cropRectInView()
        if (cropPx.isEmpty) return

        canvas.drawRect(0f, 0f, width.toFloat(), cropPx.top, dimPaint)
        canvas.drawRect(0f, cropPx.bottom, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRect(0f, cropPx.top, cropPx.left, cropPx.bottom, dimPaint)
        canvas.drawRect(cropPx.right, cropPx.top, width.toFloat(), cropPx.bottom, dimPaint)

        canvas.drawRect(cropPx, borderPaint)

        val thirdWidth = cropPx.width() / 3f
        val thirdHeight = cropPx.height() / 3f
        for (i in 1..2) {
            val x = cropPx.left + thirdWidth * i
            val y = cropPx.top + thirdHeight * i
            canvas.drawLine(x, cropPx.top, x, cropPx.bottom, gridPaint)
            canvas.drawLine(cropPx.left, y, cropPx.right, y, gridPaint)
        }

        drawCorner(canvas, cropPx.left, cropPx.top, 1f, 1f)
        drawCorner(canvas, cropPx.right, cropPx.top, -1f, 1f)
        drawCorner(canvas, cropPx.left, cropPx.bottom, 1f, -1f)
        drawCorner(canvas, cropPx.right, cropPx.bottom, -1f, -1f)
    }

    private fun drawCorner(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float) {
        canvas.drawLine(x, y, x + handleLength * dx, y, handlePaint)
        canvas.drawLine(x, y, x, y + handleLength * dy, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isActive || previewBounds.isEmpty) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
                mode = detectMode(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(true)
                return mode != MODE_NONE
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.findPointerIndex(activePointerId) < 0) return false
                val x = event.getX(event.findPointerIndex(activePointerId))
                val y = event.getY(event.findPointerIndex(activePointerId))
                when {
                    mode == MODE_MOVE -> moveCrop(x - lastX, y - lastY)
                    mode == MODE_TOP_LEFT -> resizeCorner(0, x, y)
                    mode == MODE_TOP_RIGHT -> resizeCorner(1, x, y)
                    mode == MODE_BOTTOM_LEFT -> resizeCorner(2, x, y)
                    mode == MODE_BOTTOM_RIGHT -> resizeCorner(3, x, y)
                    else -> return false
                }
                lastX = x
                lastY = y
                onCropChanged?.invoke(crop.copy(), false)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mode != MODE_NONE) {
                    onCropChanged?.invoke(crop.copy(), true)
                    performClick()
                }
                mode = MODE_NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun detectMode(x: Float, y: Float): Int {
        val cropPx = cropRectInView()
        val corners = listOf(
            MODE_TOP_LEFT to (cropPx.left to cropPx.top),
            MODE_TOP_RIGHT to (cropPx.right to cropPx.top),
            MODE_BOTTOM_LEFT to (cropPx.left to cropPx.bottom),
            MODE_BOTTOM_RIGHT to (cropPx.right to cropPx.bottom),
        )
        for ((cornerMode, point) in corners) {
            if (abs(x - point.first) <= handleTouchRadius && abs(y - point.second) <= handleTouchRadius) {
                return cornerMode
            }
        }
        return if (cropPx.contains(x, y)) MODE_MOVE else MODE_NONE
    }

    private fun moveCrop(deltaX: Float, deltaY: Float) {
        val cropPx = cropRectInView()
        cropPx.offset(deltaX, deltaY)
        val fixX = when {
            cropPx.left < previewBounds.left -> previewBounds.left - cropPx.left
            cropPx.right > previewBounds.right -> previewBounds.right - cropPx.right
            else -> 0f
        }
        val fixY = when {
            cropPx.top < previewBounds.top -> previewBounds.top - cropPx.top
            cropPx.bottom > previewBounds.bottom -> previewBounds.bottom - cropPx.bottom
            else -> 0f
        }
        cropPx.offset(fixX, fixY)
        setCropFromPixels(cropPx)
    }

    private fun resizeCorner(corner: Int, x: Float, y: Float) {
        val old = cropRectInView()
        val clampX = x.coerceIn(previewBounds.left, previewBounds.right)
        val clampY = y.coerceIn(previewBounds.top, previewBounds.bottom)

        val anchorX = when (corner) {
            0, 2 -> old.right
            else -> old.left
        }
        val anchorY = when (corner) {
            0, 1 -> old.bottom
            else -> old.top
        }

        var newWidth = abs(clampX - anchorX)
        var newHeight = abs(clampY - anchorY)
        val ratio = fixedAspectRatio
        if (ratio != null) {
            if (newWidth / newHeight > ratio) {
                newWidth = newHeight * ratio
            } else {
                newHeight = newWidth / ratio
            }
            newWidth = newWidth.coerceAtLeast(minSizePx)
            newHeight = newHeight.coerceAtLeast(minSizePx / ratio)
            val maxWidth = if (anchorX < previewBounds.centerX()) {
                previewBounds.right - anchorX
            } else {
                anchorX - previewBounds.left
            }
            val maxHeight = if (anchorY < previewBounds.centerY()) {
                previewBounds.bottom - anchorY
            } else {
                anchorY - previewBounds.top
            }
            val scale = min(1f, min(maxWidth / newWidth, maxHeight / newHeight))
            newWidth *= scale
            newHeight *= scale
        } else {
            newWidth = newWidth.coerceAtLeast(minSizePx)
            newHeight = newHeight.coerceAtLeast(minSizePx)
        }

        val left = if (anchorX <= clampX) anchorX else (anchorX - newWidth)
        val right = left + newWidth
        val top = if (anchorY <= clampY) anchorY else (anchorY - newHeight)
        val bottom = top + newHeight
        setCropFromPixels(RectF(left, top, right, bottom))
    }

    private fun setCropFromPixels(rect: RectF) {
        crop.left = ((rect.left - previewBounds.left) / previewBounds.width()).coerceIn(0f, 1f)
        crop.top = ((rect.top - previewBounds.top) / previewBounds.height()).coerceIn(0f, 1f)
        crop.right = ((rect.right - previewBounds.left) / previewBounds.width()).coerceIn(0f, 1f)
        crop.bottom = ((rect.bottom - previewBounds.top) / previewBounds.height()).coerceIn(0f, 1f)
    }

    private fun cropRectInView(): RectF {
        return RectF(
            previewBounds.left + crop.left * previewBounds.width(),
            previewBounds.top + crop.top * previewBounds.height(),
            previewBounds.left + crop.right * previewBounds.width(),
            previewBounds.top + crop.bottom * previewBounds.height(),
        )
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val MODE_NONE = 0
        const val MODE_MOVE = 1
        const val MODE_TOP_LEFT = 2
        const val MODE_TOP_RIGHT = 3
        const val MODE_BOTTOM_LEFT = 4
        const val MODE_BOTTOM_RIGHT = 5
    }
}
