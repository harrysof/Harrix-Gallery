package org.fossify.gallery.models

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

/**
 * A single imported image placed on top of the edited photo.
 *
 * The transform is stored in normalized canvas coordinates so it can be rendered
 * at any resolution: [centerX] / [centerY] are relative to the canvas size and
 * [widthFraction] is the layer width relative to the canvas width.
 *
 * Destructive-free cut/restore edits are stored in an optional pixel [mask] that has
 * the same dimensions as [bitmap]. Opaque mask pixels keep the layer visible, erased
 * pixels are transparent and can be painted back later. Use [editedBitmap] whenever
 * the layer should be drawn or composited.
 */
data class EditorLayer(
    val id: Long,
    var bitmap: Bitmap,
    val name: String,
    var centerX: Float = 0.5f,
    var centerY: Float = 0.5f,
    var widthFraction: Float = 0.5f,
    var rotation: Float = 0f,
    var alpha: Int = 255,
    var visible: Boolean = true,
) {
    val aspectRatio: Float
        get() = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)

    /** Opaque where the layer is visible, transparent where it has been erased. */
    var mask: Bitmap? = null
        private set

    private var editedCache: Bitmap? = null

    fun hasMask() = mask != null

    /**
     * Returns the layer bitmap with its erase mask applied. When there is no mask the
     * original bitmap is returned directly, without copying it.
     */
    @Synchronized
    fun editedBitmap(): Bitmap {
        val currentMask = mask ?: return bitmap
        val cached = editedCache
        if (cached != null && !cached.isRecycled &&
            cached.width == bitmap.width && cached.height == bitmap.height
        ) {
            return cached
        }
        return buildEditedBitmap(currentMask)
    }

    private fun buildEditedBitmap(currentMask: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawBitmap(currentMask, 0f, 0f, paint)
        editedCache = result
        return result
    }

    /**
     * Applies one brush segment in layer pixel coordinates. When [restore] is true the
     * mask is painted back opaque so erased pixels from [bitmap] become visible again,
     * otherwise the segment is cleared from both the mask and the cached result.
     */
    @Synchronized
    fun applyMaskStroke(
        fromX: Float?,
        fromY: Float?,
        toX: Float,
        toY: Float,
        radius: Float,
        restore: Boolean,
    ) {
        if (restore && mask == null) return

        val currentMask: Bitmap
        val cache: Bitmap
        val existingMask = mask
        if (existingMask == null) {
            currentMask = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
            }
            mask = currentMask
            cache = bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: editedBitmap()
            editedCache = cache
        } else {
            currentMask = existingMask
            val cached = editedCache
            cache = if (cached != null && !cached.isRecycled &&
                cached.width == bitmap.width && cached.height == bitmap.height
            ) {
                cached
            } else {
                buildEditedBitmap(existingMask)
            }
        }

        val strokeRadius = radius.coerceAtLeast(0.5f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = if (fromX == null || fromY == null) Paint.Style.FILL else Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = strokeRadius * 2f
            color = if (restore) Color.WHITE else Color.TRANSPARENT
            xfermode = PorterDuffXfermode(if (restore) PorterDuff.Mode.SRC_OVER else PorterDuff.Mode.CLEAR)
        }

        val maskCanvas = Canvas(currentMask)
        if (fromX == null || fromY == null) {
            maskCanvas.drawCircle(toX, toY, strokeRadius, paint)
        } else {
            maskCanvas.drawLine(fromX, fromY, toX, toY, paint)
        }

        val cacheCanvas = Canvas(cache)
        if (!restore) {
            if (fromX == null || fromY == null) {
                cacheCanvas.drawCircle(toX, toY, strokeRadius, paint)
            } else {
                cacheCanvas.drawLine(fromX, fromY, toX, toY, paint)
            }
            return
        }

        // Rebuild only the touched region of the cached bitmap from the original pixels
        // and the updated mask, so restoring stays responsive even for large layers.
        val pad = strokeRadius + 2f
        val left = (if (fromX == null) toX else min(fromX, toX)) - pad
        val right = (if (fromX == null) toX else max(fromX, toX)) + pad
        val top = (if (fromY == null) toY else min(fromY, toY)) - pad
        val bottom = (if (fromY == null) toY else max(fromY, toY)) + pad
        val dirty = RectF(
            left.coerceAtLeast(0f),
            top.coerceAtLeast(0f),
            right.coerceAtMost(bitmap.width.toFloat()),
            bottom.coerceAtMost(bitmap.height.toFloat()),
        )
        if (dirty.isEmpty) return

        cacheCanvas.save()
        cacheCanvas.clipRect(dirty)
        cacheCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        cacheCanvas.drawBitmap(bitmap, 0f, 0f, null)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        cacheCanvas.drawBitmap(currentMask, 0f, 0f, maskPaint)
        cacheCanvas.restore()
    }

    /** Crops the layer pixels in place; the caller is responsible for fixing the transform. */
    @Synchronized
    fun cropPixels(left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return
        val croppedBitmap = Bitmap.createBitmap(bitmap, left, top, width, height)
        val croppedMask = mask?.let { Bitmap.createBitmap(it, left, top, width, height) }
        bitmap = croppedBitmap
        mask = croppedMask
        editedCache = null
    }
}
