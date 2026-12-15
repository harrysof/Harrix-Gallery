package org.fossify.gallery.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import org.fossify.gallery.models.EditorLayer
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renders a base image with an ordered stack of imported image layers on top.
 *
 * One finger drags the selected layer, two fingers scale and rotate it. Dragging
 * a selection corner also scales the layer. Layer transforms are normalized to
 * the canvas, which lets [compositeOn] render them into a full resolution bitmap
 * when the edit is saved.
 */
class EditorLayersView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val MODE_NONE = 0
        const val MODE_DRAG = 1
        const val MODE_SCALE = 2
        const val MODE_TRANSFORM = 3

        const val TOOL_NONE = 0
        const val TOOL_ERASE = 1
        const val TOOL_RESTORE = 2
        const val TOOL_CROP = 3

        const val MIN_WIDTH_FRACTION = 0.04f
        const val MAX_WIDTH_FRACTION = 4f

        private const val CROP_NONE = 0
        private const val CROP_MOVE = 1
        private const val CROP_TOP_LEFT = 2
        private const val CROP_TOP_RIGHT = 3
        private const val CROP_BOTTOM_LEFT = 4
        private const val CROP_BOTTOM_RIGHT = 5
        private const val CROP_LEFT = 6
        private const val CROP_TOP = 7
        private const val CROP_RIGHT = 8
        private const val CROP_BOTTOM = 9

        /**
         * Draws [layers] over [base] at the full resolution of [base]. The caller owns the
         * returned bitmap. If nothing is visible, [base] itself is returned.
         */
        fun compositeOn(base: Bitmap, layers: List<EditorLayer>): Bitmap {
            val visibleLayers = layers.filter { it.visible && it.alpha > 0 }
            if (visibleLayers.isEmpty()) return base

            val result = base.copy(Bitmap.Config.ARGB_8888, true)
                ?: Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888).also { copy ->
                    Canvas(copy).drawBitmap(base, 0f, 0f, null)
                }
            val canvas = Canvas(result)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val destination = RectF()

            visibleLayers.forEach { layer ->
                val width = base.width * layer.widthFraction
                val height = width / layer.aspectRatio
                val centerX = layer.centerX * base.width
                val centerY = layer.centerY * base.height
                destination.set(centerX - width / 2f, centerY - height / 2f, centerX + width / 2f, centerY + height / 2f)

                paint.alpha = layer.alpha
                canvas.save()
                canvas.rotate(layer.rotation, centerX, centerY)
                canvas.drawBitmap(layer.editedBitmap(), null, destination, paint)
                canvas.restore()
            }
            return result
        }
    }

    private val density = resources.displayMetrics.density
    private val handleRadius = 7f * density
    private val minTouchSize = 44f * density

    private val layers = ArrayList<EditorLayer>()
    private val layerLock = Any()
    private val layerIdGenerator = AtomicLong(1L)

    private var baseBitmap: Bitmap? = null
    private var selectedLayerId: Long? = null
    private val imageRect = RectF()

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.WHITE
        pathEffect = DashPathEffect(floatArrayOf(9f * density, 6f * density), 0f)
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0x99000000.toInt()
    }
    private val cropDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
    }
    private val cropBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.WHITE
    }
    private val cropGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * density
        color = 0x88FFFFFF.toInt()
    }
    private val cropHandleRadius = 6f * density
    private val cropTouchRadius = 28f * density

    var activeTool = TOOL_NONE
        private set
    var onToolChanged: ((Int) -> Unit)? = null

    private var brushRadiusPx = 25f * density
    private var maskPointerId = MotionEvent.INVALID_POINTER_ID
    private var maskStrokeActive = false
    private var lastMaskX = 0f
    private var lastMaskY = 0f
    private var cropPointerId = MotionEvent.INVALID_POINTER_ID
    private var cropGesture = CROP_NONE
    private val cropDraft = RectF(0f, 0f, 1f, 1f)
    private val cropStartDraft = RectF()
    private val cropActiveRect = RectF()
    private var cropDownLocalX = 0f
    private var cropDownLocalY = 0f

    private var gestureMode = MODE_NONE
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var hasMoved = false

    private var startWidthFraction = 0f
    private var startRotation = 0f
    private var startCenterX = 0f
    private var startCenterY = 0f
    private var startDistance = 0f
    private var startAngle = 0f
    private var startMidX = 0f
    private var startMidY = 0f

    var onSelectionChanged: ((EditorLayer?) -> Unit)? = null
    var onLayersChanged: (() -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
    }

    fun setBaseBitmap(bitmap: Bitmap?) {
        baseBitmap = bitmap
        updateImageRect()
        invalidate()
    }

    fun hasBaseBitmap() = baseBitmap != null

    fun layerSnapshot(): List<EditorLayer> = synchronized(layerLock) { layers.toList() }

    fun layerCount(): Int = synchronized(layerLock) { layers.size }

    fun hasVisibleLayers(): Boolean = synchronized(layerLock) { layers.any { it.visible } }

    fun selectedLayer(): EditorLayer? {
        val id = selectedLayerId ?: return null
        return synchronized(layerLock) { layers.firstOrNull { it.id == id } }
    }

    fun setBrushSizeProgress(progress: Int) {
        val clamped = progress.coerceIn(0, 100)
        val radiusDp = 4f + clamped / 100f * 56f
        brushRadiusPx = radiusDp * density
    }

    fun startEraseTool(restore: Boolean): Boolean {
        val layer = selectedLayer() ?: return false
        if (!layer.visible) {
            setLayerVisible(layer.id, true)
        }
        activeTool = if (restore) TOOL_RESTORE else TOOL_ERASE
        maskPointerId = MotionEvent.INVALID_POINTER_ID
        maskStrokeActive = false
        invalidate()
        onToolChanged?.invoke(activeTool)
        return true
    }

    fun switchMaskTool(restore: Boolean) {
        if (activeTool != TOOL_ERASE && activeTool != TOOL_RESTORE) return
        val newTool = if (restore) TOOL_RESTORE else TOOL_ERASE
        if (activeTool == newTool) return
        activeTool = newTool
        maskPointerId = MotionEvent.INVALID_POINTER_ID
        maskStrokeActive = false
        invalidate()
        onToolChanged?.invoke(activeTool)
    }

    fun startCropTool(): Boolean {
        val layer = selectedLayer() ?: return false
        if (!layer.visible) {
            setLayerVisible(layer.id, true)
        }
        cropDraft.set(0f, 0f, 1f, 1f)
        cropGesture = CROP_NONE
        cropPointerId = MotionEvent.INVALID_POINTER_ID
        activeTool = TOOL_CROP
        maskStrokeActive = false
        invalidate()
        onToolChanged?.invoke(activeTool)
        return true
    }

    fun cancelTool() {
        if (activeTool == TOOL_NONE) return
        activeTool = TOOL_NONE
        cropGesture = CROP_NONE
        cropPointerId = MotionEvent.INVALID_POINTER_ID
        maskPointerId = MotionEvent.INVALID_POINTER_ID
        maskStrokeActive = false
        invalidate()
        onToolChanged?.invoke(TOOL_NONE)
    }

    /** Crops the selected layer to [cropDraft]. Returns true when pixels were cropped. */
    fun applyCrop(): Boolean {
        if (activeTool != TOOL_CROP) return false
        val layer = selectedLayer()
        if (layer == null || imageRect.width() <= 0f || imageRect.height() <= 0f) {
            cancelTool()
            return false
        }

        val bitmapWidth = layer.bitmap.width
        val bitmapHeight = layer.bitmap.height
        if (bitmapWidth <= 0 || bitmapHeight <= 0) {
            cancelTool()
            return false
        }

        val left = floor(cropDraft.left * bitmapWidth).toInt().coerceIn(0, bitmapWidth - 1)
        val top = floor(cropDraft.top * bitmapHeight).toInt().coerceIn(0, bitmapHeight - 1)
        val right = ceil(cropDraft.right * bitmapWidth).toInt().coerceIn(left + 1, bitmapWidth)
        val bottom = ceil(cropDraft.bottom * bitmapHeight).toInt().coerceIn(top + 1, bitmapHeight)
        if (left == 0 && top == 0 && right == bitmapWidth && bottom == bitmapHeight) {
            cancelTool()
            return false
        }

        val oldAspect = layer.aspectRatio
        val oldWidthFraction = layer.widthFraction
        val oldCenterX = layer.centerX
        val oldCenterY = layer.centerY
        val oldRotation = layer.rotation
        val oldDisplayWidth = imageRect.width() * oldWidthFraction
        val oldDisplayHeight = oldDisplayWidth / oldAspect
        val cropCenterU = (left + right) / 2f / bitmapWidth
        val cropCenterV = (top + bottom) / 2f / bitmapHeight
        val localDx = (cropCenterU - 0.5f) * oldDisplayWidth
        val localDy = (cropCenterV - 0.5f) * oldDisplayHeight
        val radians = Math.toRadians(oldRotation.toDouble())
        val cosValue = cos(radians).toFloat()
        val sinValue = sin(radians).toFloat()
        val rotatedDx = localDx * cosValue - localDy * sinValue
        val rotatedDy = localDx * sinValue + localDy * cosValue

        layer.cropPixels(left, top, right, bottom)
        layer.widthFraction = (oldWidthFraction * (right - left).toFloat() / bitmapWidth)
            .coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION)
        layer.centerX = oldCenterX + rotatedDx / imageRect.width()
        layer.centerY = oldCenterY + rotatedDy / imageRect.height()

        activeTool = TOOL_NONE
        cropGesture = CROP_NONE
        cropPointerId = MotionEvent.INVALID_POINTER_ID
        invalidate()
        onLayersChanged?.invoke()
        onToolChanged?.invoke(TOOL_NONE)
        return true
    }

    fun addLayer(bitmap: Bitmap, name: String): EditorLayer {
        val layer = EditorLayer(
            id = layerIdGenerator.getAndIncrement(),
            bitmap = bitmap,
            name = name,
        )

        layer.widthFraction = defaultWidthFraction(layer)
        val count = synchronized(layerLock) { layers.size }
        val offset = (count % 5) * 0.04f - 0.08f
        layer.centerX = (0.5f + offset).coerceIn(0.2f, 0.8f)
        layer.centerY = (0.5f + offset).coerceIn(0.2f, 0.8f)

        synchronized(layerLock) { layers.add(layer) }
        selectLayer(layer.id)
        invalidate()
        onLayersChanged?.invoke()
        return layer
    }

    fun removeLayer(id: Long) {
        val removed = synchronized(layerLock) { layers.removeAll { it.id == id } }
        if (!removed) return

        if (selectedLayerId == id) {
            selectedLayerId = synchronized(layerLock) { layers.lastOrNull()?.id }
            onSelectionChanged?.invoke(selectedLayer())
        }
        if (activeTool != TOOL_NONE) {
            activeTool = TOOL_NONE
            cropGesture = CROP_NONE
            cropPointerId = MotionEvent.INVALID_POINTER_ID
            maskPointerId = MotionEvent.INVALID_POINTER_ID
            maskStrokeActive = false
            onToolChanged?.invoke(TOOL_NONE)
        }
        invalidate()
        onLayersChanged?.invoke()
    }

    /** Moves the layer in z-order. A positive [offset] moves it towards the top. */
    fun moveLayer(id: Long, offset: Int) {
        if (offset == 0) return
        synchronized(layerLock) {
            val index = layers.indexOfFirst { it.id == id }
            if (index == -1) return
            val target = (index + offset).coerceIn(0, layers.lastIndex)
            if (target == index) return
            val layer = layers.removeAt(index)
            layers.add(target, layer)
        }
        invalidate()
        onLayersChanged?.invoke()
    }

    fun setLayerVisible(id: Long, visible: Boolean) {
        val layer = synchronized(layerLock) { layers.firstOrNull { it.id == id } } ?: return
        if (layer.visible == visible) return
        layer.visible = visible
        invalidate()
        onLayersChanged?.invoke()
    }

    fun setLayerAlpha(id: Long, alpha: Int) {
        val layer = synchronized(layerLock) { layers.firstOrNull { it.id == id } } ?: return
        val newAlpha = alpha.coerceIn(0, 255)
        if (layer.alpha == newAlpha) return
        layer.alpha = newAlpha
        invalidate()
    }

    fun resetLayer(id: Long) {
        val layer = synchronized(layerLock) { layers.firstOrNull { it.id == id } } ?: return
        layer.centerX = 0.5f
        layer.centerY = 0.5f
        layer.widthFraction = defaultWidthFraction(layer)
        layer.rotation = 0f
        invalidate()
        onLayersChanged?.invoke()
    }

    private fun defaultWidthFraction(layer: EditorLayer): Float {
        val base = baseBitmap ?: return 0.5f
        if (base.height <= 0) return 0.5f
        var fraction = 0.5f
        val canvasAspect = base.width.toFloat() / base.height
        val layerHeightFraction = fraction * canvasAspect / layer.aspectRatio
        if (layerHeightFraction > 0.6f) {
            fraction *= 0.6f / layerHeightFraction
        }
        return fraction
    }

    fun selectLayer(id: Long?) {
        if (selectedLayerId == id) return
        selectedLayerId = id
        invalidate()
        onSelectionChanged?.invoke(selectedLayer())
    }

    fun clear() {
        synchronized(layerLock) { layers.clear() }
        selectedLayerId = null
        baseBitmap = null
        activeTool = TOOL_NONE
        cropGesture = CROP_NONE
        cropPointerId = MotionEvent.INVALID_POINTER_ID
        maskPointerId = MotionEvent.INVALID_POINTER_ID
        maskStrokeActive = false
        invalidate()
        onSelectionChanged?.invoke(null)
        onLayersChanged?.invoke()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateImageRect()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        updateImageRect()

        baseBitmap?.let { base ->
            canvas.drawBitmap(base, null, imageRect, basePaint)
        }

        val snapshot = synchronized(layerLock) { layers.toList() }
        canvas.save()
        canvas.clipRect(imageRect)
        snapshot.forEach { layer ->
            if (!layer.visible || layer.alpha <= 0) return@forEach
            drawLayer(canvas, layer)
        }
        canvas.restore()

        val selected = selectedLayerId?.let { id -> snapshot.firstOrNull { it.id == id } }
        if (selected != null && selected.visible) {
            if (activeTool == TOOL_CROP) {
                drawCropOverlay(canvas, selected)
            } else {
                drawSelection(canvas, selected, showHandles = activeTool == TOOL_NONE)
            }
        }
    }

    private fun drawLayer(canvas: Canvas, layer: EditorLayer) {
        val destination = layerViewRect(layer)
        layerPaint.alpha = layer.alpha
        canvas.save()
        canvas.rotate(layer.rotation, destination.centerX(), destination.centerY())
        canvas.drawBitmap(layer.editedBitmap(), null, destination, layerPaint)
        canvas.restore()
    }

    private fun drawSelection(canvas: Canvas, layer: EditorLayer, showHandles: Boolean = true) {
        val rect = layerViewRect(layer)
        canvas.save()
        canvas.rotate(layer.rotation, rect.centerX(), rect.centerY())
        canvas.drawRect(rect, borderPaint)
        if (showHandles) {
            val corners = rectCorners(rect)
            for (i in corners.indices step 2) {
                canvas.drawCircle(corners[i], corners[i + 1], handleRadius, handleFillPaint)
                canvas.drawCircle(corners[i], corners[i + 1], handleRadius, handleStrokePaint)
            }
        }
        canvas.restore()
    }

    private fun drawCropOverlay(canvas: Canvas, layer: EditorLayer) {
        val layerRect = layerViewRect(layer)
        if (layerRect.width() <= 0f || layerRect.height() <= 0f) return
        val cropRect = RectF(
            layerRect.left + cropDraft.left * layerRect.width(),
            layerRect.top + cropDraft.top * layerRect.height(),
            layerRect.left + cropDraft.right * layerRect.width(),
            layerRect.top + cropDraft.bottom * layerRect.height(),
        )

        canvas.save()
        canvas.rotate(layer.rotation, layerRect.centerX(), layerRect.centerY())
        canvas.drawRect(layerRect.left, layerRect.top, layerRect.right, cropRect.top, cropDimPaint)
        canvas.drawRect(layerRect.left, cropRect.bottom, layerRect.right, layerRect.bottom, cropDimPaint)
        canvas.drawRect(layerRect.left, cropRect.top, cropRect.left, cropRect.bottom, cropDimPaint)
        canvas.drawRect(cropRect.right, cropRect.top, layerRect.right, cropRect.bottom, cropDimPaint)

        canvas.drawRect(cropRect, cropBorderPaint)
        val thirdWidth = cropRect.width() / 3f
        val thirdHeight = cropRect.height() / 3f
        for (i in 1..2) {
            val x = cropRect.left + thirdWidth * i
            val y = cropRect.top + thirdHeight * i
            canvas.drawLine(x, cropRect.top, x, cropRect.bottom, cropGridPaint)
            canvas.drawLine(cropRect.left, y, cropRect.right, y, cropGridPaint)
        }

        val centerX = cropRect.centerX()
        val centerY = cropRect.centerY()
        val points = floatArrayOf(
            cropRect.left, cropRect.top,
            cropRect.right, cropRect.top,
            cropRect.left, cropRect.bottom,
            cropRect.right, cropRect.bottom,
            centerX, cropRect.top,
            centerX, cropRect.bottom,
            cropRect.left, centerY,
            cropRect.right, centerY,
        )
        for (i in points.indices step 2) {
            val radius = if (i < 8) cropHandleRadius else cropHandleRadius * 0.72f
            canvas.drawCircle(points[i], points[i + 1], radius, handleFillPaint)
            canvas.drawCircle(points[i], points[i + 1], radius, handleStrokePaint)
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        updateImageRect()

        if (activeTool == TOOL_ERASE || activeTool == TOOL_RESTORE) {
            val layer = selectedLayer()
            if (layer == null || !layer.visible) {
                cancelTool()
            } else {
                handleMaskTouch(event, layer)
            }
            return true
        }

        if (activeTool == TOOL_CROP) {
            val layer = selectedLayer()
            if (layer == null || !layer.visible || imageRect.width() <= 0f) {
                cancelTool()
            } else {
                handleCropTouch(event, layer)
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleActionDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> handlePointerDown(event)
            MotionEvent.ACTION_MOVE -> handleActionMove(event)
            MotionEvent.ACTION_POINTER_UP -> {
                if (gestureMode == MODE_TRANSFORM) {
                    gestureMode = MODE_NONE
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!hasMoved) {
                    performClick()
                }
                gestureMode = MODE_NONE
            }

            MotionEvent.ACTION_CANCEL -> gestureMode = MODE_NONE
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleMaskTouch(event: MotionEvent, layer: EditorLayer) {
        val restore = activeTool == TOOL_RESTORE
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                maskPointerId = event.getPointerId(0)
                maskStrokeActive = true
                parent?.requestDisallowInterceptTouchEvent(true)
                val pixel = viewToLayerPixel(layer, event.x, event.y)
                lastMaskX = pixel.first
                lastMaskY = pixel.second
                layer.applyMaskStroke(
                    fromX = null,
                    fromY = null,
                    toX = pixel.first,
                    toY = pixel.second,
                    radius = brushRadiusInLayerPx(layer),
                    restore = restore,
                )
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!maskStrokeActive) return
                val pointerIndex = event.findPointerIndex(maskPointerId)
                if (pointerIndex < 0) return
                val pixel = viewToLayerPixel(layer, event.getX(pointerIndex), event.getY(pointerIndex))
                layer.applyMaskStroke(
                    fromX = lastMaskX,
                    fromY = lastMaskY,
                    toX = pixel.first,
                    toY = pixel.second,
                    radius = brushRadiusInLayerPx(layer),
                    restore = restore,
                )
                lastMaskX = pixel.first
                lastMaskY = pixel.second
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (maskStrokeActive) {
                    maskStrokeActive = false
                    maskPointerId = MotionEvent.INVALID_POINTER_ID
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onLayersChanged?.invoke()
                }
            }
        }
    }

    private fun handleCropTouch(event: MotionEvent, layer: EditorLayer) {
        val rect = layerViewRect(layer)
        if (rect.width() <= 0f || rect.height() <= 0f) return

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cropPointerId = event.getPointerId(0)
                val local = viewToLayerLocal(layer, event.x, event.y)
                cropDownLocalX = local.first
                cropDownLocalY = local.second
                cropStartDraft.set(cropDraft)
                cropActiveRect.set(rect)
                cropGesture = detectCropGesture(rect, local.first, local.second)
                if (cropGesture != CROP_NONE) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (cropGesture == CROP_NONE) return
                val pointerIndex = event.findPointerIndex(cropPointerId)
                if (pointerIndex < 0) return
                val local = viewToLayerLocal(layer, event.getX(pointerIndex), event.getY(pointerIndex))
                val dx = (local.first - cropDownLocalX) / cropActiveRect.width()
                val dy = (local.second - cropDownLocalY) / cropActiveRect.height()
                updateCropDraft(dx, dy)
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cropGesture = CROP_NONE
                cropPointerId = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
    }

    private fun detectCropGesture(layerRect: RectF, x: Float, y: Float): Int {
        val cropLeft = layerRect.left + cropDraft.left * layerRect.width()
        val cropTop = layerRect.top + cropDraft.top * layerRect.height()
        val cropRight = layerRect.left + cropDraft.right * layerRect.width()
        val cropBottom = layerRect.top + cropDraft.bottom * layerRect.height()
        val centerX = (cropLeft + cropRight) / 2f
        val centerY = (cropTop + cropBottom) / 2f
        val handles = listOf(
            CROP_TOP_LEFT to (cropLeft to cropTop),
            CROP_TOP_RIGHT to (cropRight to cropTop),
            CROP_BOTTOM_LEFT to (cropLeft to cropBottom),
            CROP_BOTTOM_RIGHT to (cropRight to cropBottom),
            CROP_LEFT to (cropLeft to centerY),
            CROP_TOP to (centerX to cropTop),
            CROP_RIGHT to (cropRight to centerY),
            CROP_BOTTOM to (centerX to cropBottom),
        )
        for ((gesture, point) in handles) {
            if (hypot(x - point.first, y - point.second) <= cropTouchRadius) {
                return gesture
            }
        }
        return if (x in cropLeft..cropRight && y in cropTop..cropBottom) CROP_MOVE else CROP_NONE
    }

    private fun updateCropDraft(dx: Float, dy: Float) {
        val minWidth = (cropTouchRadius / cropActiveRect.width()).coerceIn(0.04f, 0.45f)
        val minHeight = (cropTouchRadius / cropActiveRect.height()).coerceIn(0.04f, 0.45f)
        val start = cropStartDraft
        var left = start.left
        var top = start.top
        var right = start.right
        var bottom = start.bottom

        when (cropGesture) {
            CROP_MOVE -> {
                val width = start.width()
                val height = start.height()
                left = (start.left + dx).coerceIn(0f, 1f - width)
                top = (start.top + dy).coerceIn(0f, 1f - height)
                right = left + width
                bottom = top + height
            }

            CROP_TOP_LEFT -> {
                left = (start.left + dx).coerceIn(0f, right - minWidth)
                top = (start.top + dy).coerceIn(0f, bottom - minHeight)
            }

            CROP_TOP_RIGHT -> {
                right = (start.right + dx).coerceIn(left + minWidth, 1f)
                top = (start.top + dy).coerceIn(0f, bottom - minHeight)
            }

            CROP_BOTTOM_LEFT -> {
                left = (start.left + dx).coerceIn(0f, right - minWidth)
                bottom = (start.bottom + dy).coerceIn(top + minHeight, 1f)
            }

            CROP_BOTTOM_RIGHT -> {
                right = (start.right + dx).coerceIn(left + minWidth, 1f)
                bottom = (start.bottom + dy).coerceIn(top + minHeight, 1f)
            }

            CROP_LEFT -> left = (start.left + dx).coerceIn(0f, right - minWidth)
            CROP_RIGHT -> right = (start.right + dx).coerceIn(left + minWidth, 1f)
            CROP_TOP -> top = (start.top + dy).coerceIn(0f, bottom - minHeight)
            CROP_BOTTOM -> bottom = (start.bottom + dy).coerceIn(top + minHeight, 1f)
        }
        cropDraft.set(left, top, right, bottom)
    }

    private fun viewToLayerLocal(layer: EditorLayer, x: Float, y: Float): Pair<Float, Float> {
        val center = layerCenter(layer)
        val radians = Math.toRadians((-layer.rotation).toDouble())
        val dx = x - center.first
        val dy = y - center.second
        val cosValue = cos(radians).toFloat()
        val sinValue = sin(radians).toFloat()
        return Pair(
            center.first + dx * cosValue - dy * sinValue,
            center.second + dx * sinValue + dy * cosValue,
        )
    }

    private fun viewToLayerPixel(layer: EditorLayer, x: Float, y: Float): Pair<Float, Float> {
        val local = viewToLayerLocal(layer, x, y)
        val rect = layerViewRect(layer)
        val center = layerCenter(layer)
        val width = rect.width().coerceAtLeast(1f)
        val height = rect.height().coerceAtLeast(1f)
        return Pair(
            ((local.first - center.first) / width + 0.5f) * layer.bitmap.width,
            ((local.second - center.second) / height + 0.5f) * layer.bitmap.height,
        )
    }

    private fun brushRadiusInLayerPx(layer: EditorLayer): Float {
        val displayWidth = imageRect.width() * layer.widthFraction
        if (displayWidth <= 0.5f || layer.bitmap.width <= 0) return 1f
        return (brushRadiusPx / displayWidth * layer.bitmap.width).coerceAtLeast(0.75f)
    }

    private fun handleActionDown(event: MotionEvent) {
        hasMoved = false
        val x = event.x
        val y = event.y
        lastTouchX = x
        lastTouchY = y

        val selected = selectedLayer()
        if (selected != null && selected.visible && isNearCorner(selected, x, y)) {
            val center = layerCenter(selected)
            startDistance = hypot(x - center.first, y - center.second).coerceAtLeast(1f)
            startWidthFraction = selected.widthFraction
            gestureMode = MODE_SCALE
            return
        }

        val hit = findLayerAt(x, y)
        if (hit != null) {
            selectLayer(hit.id)
            gestureMode = MODE_DRAG
        } else {
            selectLayer(null)
            gestureMode = MODE_NONE
        }
    }

    private fun handlePointerDown(event: MotionEvent) {
        val layer = selectedLayer() ?: return
        if (event.pointerCount < 2) return

        val firstX = event.getX(0)
        val firstY = event.getY(0)
        val secondX = event.getX(1)
        val secondY = event.getY(1)

        startDistance = hypot(secondX - firstX, secondY - firstY).coerceAtLeast(1f)
        startAngle = Math.toDegrees(atan2(secondY - firstY, secondX - firstX).toDouble()).toFloat()
        startMidX = (firstX + secondX) / 2f
        startMidY = (firstY + secondY) / 2f
        startWidthFraction = layer.widthFraction
        startRotation = layer.rotation
        startCenterX = layer.centerX
        startCenterY = layer.centerY
        gestureMode = MODE_TRANSFORM
        hasMoved = true
    }

    private fun handleActionMove(event: MotionEvent) {
        val layer = selectedLayer() ?: return
        if (imageRect.width() <= 0f || imageRect.height() <= 0f) return

        when (gestureMode) {
            MODE_DRAG -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                if (dx != 0f || dy != 0f) {
                    hasMoved = true
                }
                layer.centerX = (layer.centerX + dx / imageRect.width()).coerceIn(-0.5f, 1.5f)
                layer.centerY = (layer.centerY + dy / imageRect.height()).coerceIn(-0.5f, 1.5f)
                lastTouchX = event.x
                lastTouchY = event.y
                invalidate()
            }

            MODE_SCALE -> {
                val center = layerCenter(layer)
                val distance = hypot(event.x - center.first, event.y - center.second)
                val factor = distance / startDistance
                layer.widthFraction = (startWidthFraction * factor).coerceIn(minWidthFraction(), MAX_WIDTH_FRACTION)
                hasMoved = true
                invalidate()
            }

            MODE_TRANSFORM -> {
                if (event.pointerCount < 2) return
                val firstX = event.getX(0)
                val firstY = event.getY(0)
                val secondX = event.getX(1)
                val secondY = event.getY(1)

                val distance = hypot(secondX - firstX, secondY - firstY).coerceAtLeast(1f)
                val angle = Math.toDegrees(atan2(secondY - firstY, secondX - firstX).toDouble()).toFloat()
                val midX = (firstX + secondX) / 2f
                val midY = (firstY + secondY) / 2f

                val scale = distance / startDistance
                layer.widthFraction = (startWidthFraction * scale).coerceIn(minWidthFraction(), MAX_WIDTH_FRACTION)
                layer.rotation = startRotation + normalizeAngle(angle - startAngle)
                layer.centerX = (startCenterX + (midX - startMidX) / imageRect.width()).coerceIn(-0.5f, 1.5f)
                layer.centerY = (startCenterY + (midY - startMidY) / imageRect.height()).coerceIn(-0.5f, 1.5f)
                hasMoved = true
                invalidate()
            }
        }
    }

    private fun minWidthFraction(): Float {
        if (imageRect.width() <= 0f) return MIN_WIDTH_FRACTION
        return max(MIN_WIDTH_FRACTION, minTouchSize / imageRect.width())
    }

    private fun findLayerAt(x: Float, y: Float): EditorLayer? {
        val snapshot = synchronized(layerLock) { layers.toList() }
        for (index in snapshot.indices.reversed()) {
            val layer = snapshot[index]
            if (!layer.visible) continue
            val local = toLayerLocal(layer, x, y)
            val halfWidth = imageRect.width() * layer.widthFraction / 2f
            val halfHeight = halfWidth / layer.aspectRatio
            if (local.first >= -halfWidth && local.first <= halfWidth &&
                local.second >= -halfHeight && local.second <= halfHeight
            ) {
                return layer
            }
        }
        return null
    }

    private fun isNearCorner(layer: EditorLayer, x: Float, y: Float): Boolean {
        val rect = layerViewRect(layer)
        val corners = rectCorners(rect, layer.rotation)
        val threshold = max(handleRadius * 2.2f, 24f * density)
        for (i in corners.indices step 2) {
            if (hypot(x - corners[i], y - corners[i + 1]) <= threshold) {
                return true
            }
        }
        return false
    }

    private fun toLayerLocal(layer: EditorLayer, x: Float, y: Float): Pair<Float, Float> {
        val center = layerCenter(layer)
        val radians = Math.toRadians((-layer.rotation).toDouble())
        val dx = x - center.first
        val dy = y - center.second
        return Pair(
            (dx * cos(radians) - dy * sin(radians)).toFloat(),
            (dx * sin(radians) + dy * cos(radians)).toFloat()
        )
    }

    private fun layerCenter(layer: EditorLayer): Pair<Float, Float> {
        return Pair(
            imageRect.left + layer.centerX * imageRect.width(),
            imageRect.top + layer.centerY * imageRect.height()
        )
    }

    private fun layerViewRect(layer: EditorLayer): RectF {
        val width = imageRect.width() * layer.widthFraction
        val height = width / layer.aspectRatio
        val center = layerCenter(layer)
        return RectF(
            center.first - width / 2f,
            center.second - height / 2f,
            center.first + width / 2f,
            center.second + height / 2f
        )
    }

    private fun rectCorners(rect: RectF, rotation: Float = 0f): FloatArray {
        val radians = Math.toRadians(rotation.toDouble())
        val cosValue = cos(radians).toFloat()
        val sinValue = sin(radians).toFloat()
        val centerX = rect.centerX()
        val centerY = rect.centerY()
        val halfWidth = rect.width() / 2f
        val halfHeight = rect.height() / 2f
        val offsets = floatArrayOf(
            -halfWidth, -halfHeight,
            halfWidth, -halfHeight,
            halfWidth, halfHeight,
            -halfWidth, halfHeight,
        )
        val result = FloatArray(8)
        for (i in offsets.indices step 2) {
            val dx = offsets[i]
            val dy = offsets[i + 1]
            result[i] = centerX + dx * cosValue - dy * sinValue
            result[i + 1] = centerY + dx * sinValue + dy * cosValue
        }
        return result
    }

    private fun normalizeAngle(angle: Float): Float {
        var result = angle
        while (result > 180f) result -= 360f
        while (result < -180f) result += 360f
        return result
    }

    private fun updateImageRect() {
        val availableWidth = width - paddingLeft - paddingRight
        val availableHeight = height - paddingTop - paddingBottom
        if (availableWidth <= 0 || availableHeight <= 0) {
            imageRect.setEmpty()
            return
        }

        val base = baseBitmap
        if (base == null) {
            imageRect.set(
                paddingLeft.toFloat(),
                paddingTop.toFloat(),
                (paddingLeft + availableWidth).toFloat(),
                (paddingTop + availableHeight).toFloat()
            )
            return
        }

        val scale = min(availableWidth.toFloat() / base.width, availableHeight.toFloat() / base.height)
        val imageWidth = base.width * scale
        val imageHeight = base.height * scale
        val left = paddingLeft + (availableWidth - imageWidth) / 2f
        val top = paddingTop + (availableHeight - imageHeight) / 2f
        imageRect.set(left, top, left + imageWidth, top + imageHeight)
    }
}
