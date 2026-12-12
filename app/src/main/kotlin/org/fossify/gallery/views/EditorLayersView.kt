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
import kotlin.math.cos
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

        const val MIN_WIDTH_FRACTION = 0.04f
        const val MAX_WIDTH_FRACTION = 4f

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
                canvas.drawBitmap(layer.bitmap, null, destination, paint)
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
            drawSelection(canvas, selected)
        }
    }

    private fun drawLayer(canvas: Canvas, layer: EditorLayer) {
        val destination = layerViewRect(layer)
        layerPaint.alpha = layer.alpha
        canvas.save()
        canvas.rotate(layer.rotation, destination.centerX(), destination.centerY())
        canvas.drawBitmap(layer.bitmap, null, destination, layerPaint)
        canvas.restore()
    }

    private fun drawSelection(canvas: Canvas, layer: EditorLayer) {
        val rect = layerViewRect(layer)
        canvas.save()
        canvas.rotate(layer.rotation, rect.centerX(), rect.centerY())
        canvas.drawRect(rect, borderPaint)
        val corners = rectCorners(rect)
        for (i in corners.indices step 2) {
            canvas.drawCircle(corners[i], corners[i + 1], handleRadius, handleFillPaint)
            canvas.drawCircle(corners[i], corners[i + 1], handleRadius, handleStrokePaint)
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        updateImageRect()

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
