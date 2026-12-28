package com.harrix.gallery.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import com.harrix.gallery.helpers.VideoEditSegment
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Trim filmstrip with press-and-hold precision zoom.
 *
 * Tapping/dragging works like a normal timeline. Pressing and holding still for about 1 second
 * stretches the filmstrip horizontally around the pressed point (the point stays under the
 * finger while the visible time window shrinks), so small finger movements scrub or place a
 * trim edge with much more accuracy. Releasing animates back to the full overview while keeping
 * the chosen position/cut point. Existing coarse thumbnails act as instant placeholders while
 * sharper in-between frames are loaded in the background.
 */
class TrimTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var durationUs: Long = 0L
        set(value) {
            field = value.coerceAtLeast(1L)
            invalidate()
        }

    var segments: List<VideoEditSegment> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var activeSegmentIndex: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    var playheadUs: Long = 0L
        set(value) {
            field = value
            invalidate()
        }

    var thumbnails: List<Bitmap?> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var onScrub: ((timeUs: Long, isDragging: Boolean) -> Unit)? = null
    var onScrubFinished: ((timeUs: Long) -> Unit)? = null
    var onTrimChanged: ((segmentIndex: Int, startUs: Long, endUs: Long, finished: Boolean) -> Unit)? = null
    var onSegmentSelected: ((segmentIndex: Int) -> Unit)? = null

    /** Called when a precision zoom starts; the window is the fine-grained visible time range. */
    var onZoomWindowChanged: ((startUs: Long, endUs: Long) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val timelinePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val inactiveDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val deletedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0xFFFFFFFF.toInt()
    }
    private val splitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x88FFFFFF.toInt()
    }
    private val splitDash = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
    private val playheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        strokeWidth = 1.5f * density
    }
    private val zoomPlayheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        strokeWidth = 2f * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val handleNotchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000.toInt() }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A1A1A.toInt() }

    private val timelineRect = RectF()
    private val sourceRect = Rect()
    private val destinationRect = RectF()
    private val clipPath = Path()
    private val cornerRadius = 8f * density
    private val handleWidth = 12f * density
    private val handleTouchWidth = 30f * density
    private val minDurationUs = 200_000L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())
    private var mode = MODE_NONE
    private var downX = 0f
    private var downY = 0f
    private var lastScrubUs = 0L
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var longPressTriggered = false
    private var isZoomSession = false
    private var zoomMode = MODE_NONE

    // Zoom transform: x(time) = zoomAnchorX + (time - zoomFocusUs) / durationUs * width * zoomFactor
    private var zoomFactor = 1f
    private var zoomFocusUs = 0L
    private var zoomAnchorX = 0f
    private var zoomAnimator: ValueAnimator? = null

    // Precision (in-between) thumbnails for the currently requested zoom window.
    private var precisionStartUs = 0L
    private var precisionEndUs = -1L
    private var precisionThumbnails: Array<Bitmap?>? = null

    private val longPressRunnable = Runnable {
        if (mode == MODE_NONE || activePointerId == MotionEvent.INVALID_POINTER_ID) return@Runnable
        if (!isZoomSession) activatePrecisionZoom()
    }

    init {
        isClickable = true
        isFocusable = true
        isHapticFeedbackEnabled = true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(longPressRunnable)
        zoomAnimator?.cancel()
        zoomAnimator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        timelineRect.set(0f, 0f, width.toFloat(), height.toFloat())
        clipPath.reset()
        clipPath.addRoundRect(timelineRect, cornerRadius, cornerRadius, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawRect(timelineRect, backgroundPaint)
        drawFilmstrip(canvas)
        drawDimming(canvas)
        drawSplitMarkers(canvas)
        drawHandles(canvas)
        drawPlayhead(canvas)
        canvas.restore()

        canvas.drawRoundRect(timelineRect, cornerRadius, cornerRadius, borderPaint)
    }

    private fun drawFilmstrip(canvas: Canvas) {
        // Coarse full-video thumbnails: placeholders stretched across the zoomed timeline.
        if (thumbnails.isNotEmpty()) {
            val count = thumbnails.size
            for (index in 0 until count) {
                val startUs = durationUs * index / count
                val endUs = durationUs * (index + 1) / count
                val left = timeToXUnclamped(startUs)
                val right = timeToXUnclamped(endUs)
                if (right <= 0f || left >= width) continue
                drawCell(canvas, thumbnails[index], left, right)
            }
        }

        // Sharper frames for the zoomed window, drawn on top as they arrive.
        val precision = precisionThumbnails ?: return
        if (zoomFactor <= 1.02f || precisionEndUs <= precisionStartUs) return
        val count = precision.size
        val spanUs = precisionEndUs - precisionStartUs
        for (index in 0 until count) {
            val bitmap = precision[index] ?: continue
            val startUs = precisionStartUs + spanUs * index / count
            val endUs = precisionStartUs + spanUs * (index + 1) / count
            val left = timeToXUnclamped(startUs)
            val right = timeToXUnclamped(endUs)
            if (right <= 0f || left >= width) continue
            drawCell(canvas, bitmap, left, right)
        }
    }

    private fun drawCell(canvas: Canvas, bitmap: Bitmap?, left: Float, right: Float) {
        if (bitmap == null || bitmap.isRecycled) return
        val cellWidth = right - left
        if (cellWidth <= 0f) return
        val scale = max(cellWidth / bitmap.width, height.toFloat() / bitmap.height)
        val sourceWidth = (cellWidth / scale).toInt().coerceIn(1, bitmap.width)
        val sourceHeight = (height / scale).toInt().coerceIn(1, bitmap.height)
        val sourceLeft = ((bitmap.width - sourceWidth) / 2).coerceAtLeast(0)
        val sourceTop = ((bitmap.height - sourceHeight) / 2).coerceAtLeast(0)
        sourceRect.set(sourceLeft, sourceTop, sourceLeft + sourceWidth, sourceTop + sourceHeight)
        destinationRect.set(left, 0f, right + 1f, height.toFloat())
        canvas.drawBitmap(bitmap, sourceRect, destinationRect, timelinePaint)
    }

    private fun drawDimming(canvas: Canvas) {
        if (segments.isEmpty()) return
        val active = segments.getOrNull(activeSegmentIndex)
        val activeStart = active?.trimStartUs ?: 0L
        val activeEnd = active?.trimEndUs ?: durationUs
        val startX = timeToXUnclamped(activeStart)
        val endX = timeToXUnclamped(activeEnd)
        if (startX > 0f) {
            canvas.drawRect(0f, 0f, startX.coerceAtMost(width.toFloat()), height.toFloat(), dimPaint)
        }
        if (endX < width) {
            canvas.drawRect(endX.coerceAtLeast(0f), 0f, width.toFloat(), height.toFloat(), dimPaint)
        }

        segments.forEach { segment ->
            if (segment.isDeleted) {
                clipAndDrawRect(
                    canvas,
                    timeToXUnclamped(segment.trimStartUs),
                    timeToXUnclamped(segment.trimEndUs),
                    deletedPaint,
                )
            } else if (segment !== active) {
                clipAndDrawRect(
                    canvas,
                    timeToXUnclamped(segment.trimStartUs),
                    timeToXUnclamped(segment.trimEndUs),
                    inactiveDimPaint,
                )
            }
        }
    }

    private fun clipAndDrawRect(canvas: Canvas, left: Float, right: Float, paint: Paint) {
        val clampedLeft = left.coerceIn(0f, width.toFloat())
        val clampedRight = right.coerceIn(0f, width.toFloat())
        if (clampedRight > clampedLeft) {
            canvas.drawRect(clampedLeft, 0f, clampedRight, height.toFloat(), paint)
        }
    }

    private fun drawSplitMarkers(canvas: Canvas) {
        if (segments.size <= 1) return
        splitPaint.pathEffect = splitDash
        segments.drop(1).forEach { segment ->
            val x = timeToXUnclamped(segment.splitStartUs)
            if (x in 0f..width.toFloat()) {
                canvas.drawLine(x, 0f, x, height.toFloat(), splitPaint)
            }
        }
        splitPaint.pathEffect = null
    }

    private fun drawHandles(canvas: Canvas) {
        val active = segments.getOrNull(activeSegmentIndex) ?: return
        if (active.isDeleted) return
        val half = handleWidth / 2f
        val startX = timeToXUnclamped(active.trimStartUs)
        val endX = timeToXUnclamped(active.trimEndUs)
        if (startX >= -handleWidth && startX <= width + handleWidth) {
            drawHandle(canvas, startX.coerceIn(half, width - half), isStart = true)
        }
        if (endX >= -handleWidth && endX <= width + handleWidth) {
            drawHandle(canvas, endX.coerceIn(half, width - half), isStart = false)
        }
    }

    private fun drawHandle(canvas: Canvas, centerX: Float, isStart: Boolean) {
        val half = handleWidth / 2f
        val rect = RectF(centerX - half, 0f, centerX + half, height.toFloat())
        canvas.drawRoundRect(rect, 3f * density, 3f * density, handlePaint)
        val notchX = if (isStart) centerX + 2f * density else centerX - 2f * density
        canvas.drawRect(
            notchX - 1f * density,
            height * 0.33f,
            notchX + 1f * density,
            height * 0.67f,
            handleNotchPaint,
        )
    }

    private fun drawPlayhead(canvas: Canvas) {
        val x = timeToXUnclamped(playheadUs).coerceIn(0f, width.toFloat())
        val zoomed = isZoomActiveForDrawing()
        canvas.drawLine(x, 0f, x, height.toFloat(), if (zoomed) zoomPlayheadPaint else playheadPaint)
        if (zoomed) {
            // Small precision marker above the playhead.
            val radius = 3.5f * density
            canvas.drawCircle(x, radius + 2f * density, radius, zoomPlayheadPaint)
        }
    }

    private fun isZoomActiveForDrawing() = isZoomSession || zoomFactor > 1.02f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (durationUs <= 0L) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isZoomSession && zoomFactor != 1f) {
                    finishZoomImmediately()
                }
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastScrubUs = timeAtX(event.x)
                mode = detectMode(event.x)
                longPressTriggered = false
                zoomMode = MODE_NONE
                parent?.requestDisallowInterceptTouchEvent(true)
                if (mode == MODE_SCRUB) {
                    val segmentIndex = segmentAtTime(lastScrubUs)
                    if (segmentIndex >= 0 && segmentIndex != activeSegmentIndex) {
                        onSegmentSelected?.invoke(segmentIndex)
                    }
                }
                if (mode == MODE_START || mode == MODE_END) {
                    lastScrubUs = if (mode == MODE_START) {
                        segments.getOrNull(activeSegmentIndex)?.trimStartUs ?: 0L
                    } else {
                        segments.getOrNull(activeSegmentIndex)?.trimEndUs ?: durationUs
                    }
                }
                onScrub?.invoke(lastScrubUs, true)
                handler.removeCallbacks(longPressRunnable)
                handler.postDelayed(longPressRunnable, LONG_PRESS_ZOOM_MS)
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelLongPressTimer()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return false
                val x = event.getX(index)
                val y = event.getY(index)
                if (!isZoomSession) {
                    if (hypot((x - downX).toDouble(), (y - downY).toDouble()) > touchSlop) {
                        cancelLongPressTimer()
                    }
                }
                val activeMode = if (isZoomSession) zoomMode else mode
                when (activeMode) {
                    MODE_START -> updateTrim(start = true, x = x, finished = false)
                    MODE_END -> updateTrim(start = false, x = x, finished = false)
                    MODE_SCRUB -> {
                        val time = timeAtX(x)
                        lastScrubUs = time
                        onScrub?.invoke(time, true)
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelLongPressTimer()
                val pointerIndex = event.findPointerIndex(activePointerId)
                val x = if (pointerIndex >= 0) event.getX(pointerIndex) else event.x
                val activeMode = if (isZoomSession) zoomMode else mode
                when (activeMode) {
                    MODE_START -> updateTrim(start = true, x = x, finished = true)
                    MODE_END -> updateTrim(start = false, x = x, finished = true)
                    MODE_SCRUB -> {
                        val time = timeAtX(x)
                        lastScrubUs = time
                        onScrubFinished?.invoke(time)
                    }
                }
                if (isZoomSession) {
                    isZoomSession = false
                    zoomMode = MODE_NONE
                    startZoomOutAnimation()
                }
                mode = MODE_NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
                longPressTriggered = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun cancelLongPressTimer() {
        handler.removeCallbacks(longPressRunnable)
    }

    private fun activatePrecisionZoom() {
        if (isZoomSession || width <= 0) return
        val activeMode = mode
        if (activeMode == MODE_NONE) return

        // Compute the focus while the timeline is still in its normal, unzoomed mapping.
        val focusUs: Long
        val anchorX: Float
        if (activeMode == MODE_START || activeMode == MODE_END) {
            val segment = segments.getOrNull(activeSegmentIndex) ?: return
            focusUs = if (activeMode == MODE_START) segment.trimStartUs else segment.trimEndUs
            anchorX = normalTimeToX(focusUs)
        } else {
            // For scrubbing, the point under the finger is the position captured on touch down.
            focusUs = timeAtX(downX)
            anchorX = downX.coerceIn(0f, width.toFloat())
        }

        longPressTriggered = true
        isZoomSession = true
        zoomMode = activeMode
        zoomFocusUs = focusUs
        zoomAnchorX = anchorX

        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        val targetZoom = zoomFactorForDuration(durationUs)
        val startUs = timeAtXForZoom(0f, targetZoom).coerceIn(0L, durationUs)
        val endUs = timeAtXForZoom(width.toFloat(), targetZoom).coerceIn(0L, durationUs)
        if (precisionStartUs != startUs || precisionEndUs != endUs) {
            precisionStartUs = startUs
            precisionEndUs = endUs
            precisionThumbnails = arrayOfNulls(ZOOM_FRAME_COUNT)
        } else if (precisionThumbnails == null) {
            precisionThumbnails = arrayOfNulls(ZOOM_FRAME_COUNT)
        }
        onZoomWindowChanged?.invoke(startUs, endUs)

        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(zoomFactor, targetZoom).apply {
            duration = ZOOM_IN_DURATION_MS
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener {
                zoomFactor = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun startZoomOutAnimation() {
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(zoomFactor, 1f).apply {
            duration = ZOOM_OUT_DURATION_MS
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                zoomFactor = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!isZoomSession) {
                        zoomFactor = 1f
                        zoomFocusUs = 0L
                        zoomAnchorX = 0f
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private fun finishZoomImmediately() {
        zoomAnimator?.cancel()
        zoomAnimator = null
        zoomFactor = 1f
        isZoomSession = false
        zoomFocusUs = 0L
        zoomAnchorX = 0f
        zoomMode = MODE_NONE
        invalidate()
    }

    /**
     * Supplies one of the precision frames for the zoom window requested via
     * [onZoomWindowChanged]. Outdated windows are ignored.
     */
    fun setPrecisionThumbnail(startUs: Long, endUs: Long, index: Int, bitmap: Bitmap) {
        if (startUs != precisionStartUs || endUs != precisionEndUs) return
        val thumbs = precisionThumbnails ?: return
        if (index !in thumbs.indices) return
        thumbs[index] = bitmap
        if (zoomFactor > 1.02f) {
            invalidate()
        }
    }

    private fun detectMode(x: Float): Int {
        val active = segments.getOrNull(activeSegmentIndex) ?: return MODE_SCRUB
        if (active.isDeleted) return MODE_SCRUB
        val startDistance = abs(x - timeToXUnclamped(active.trimStartUs))
        val endDistance = abs(x - timeToXUnclamped(active.trimEndUs))
        return when {
            startDistance <= handleTouchWidth && startDistance <= endDistance -> MODE_START
            endDistance <= handleTouchWidth -> MODE_END
            else -> MODE_SCRUB
        }
    }

    private fun updateTrim(start: Boolean, x: Float, finished: Boolean) {
        val index = activeSegmentIndex
        val segment = segments.getOrNull(index) ?: return
        val time = timeAtX(x)
        if (start) {
            segment.trimStartUs = time.coerceIn(
                segment.splitStartUs,
                (segment.trimEndUs - minDurationUs).coerceAtLeast(segment.splitStartUs),
            )
            lastScrubUs = segment.trimStartUs
        } else {
            segment.trimEndUs = time.coerceIn(
                (segment.trimStartUs + minDurationUs).coerceAtMost(segment.splitEndUs),
                segment.splitEndUs,
            )
            lastScrubUs = segment.trimEndUs
        }
        onTrimChanged?.invoke(index, segment.trimStartUs, segment.trimEndUs, finished)
        invalidate()
    }

    private fun segmentAtTime(timeUs: Long): Int {
        var nearest = -1
        var nearestDistance = Long.MAX_VALUE
        segments.forEachIndexed { index, segment ->
            if (timeUs in segment.trimStartUs..segment.trimEndUs) return index
            val distance = min(abs(timeUs - segment.trimStartUs), abs(timeUs - segment.trimEndUs))
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = index
            }
        }
        return nearest
    }

    private fun hasZoomTransform() = isZoomSession || zoomFactor != 1f

    /**
     * Precision zoom scales with the length of the video so long recordings still get a useful
     * window without stretching short clips into an unreadable filmstrip:
     * 30+ minutes -> 6x, 15+ minutes -> 4x, anything shorter -> 2x.
     */
    private fun zoomFactorForDuration(durationUs: Long): Float {
        val minutes = durationUs / 60_000_000.0
        return when {
            minutes >= 30.0 -> 6f
            minutes >= 15.0 -> 4f
            else -> 2f
        }
    }

    private fun normalTimeToX(timeUs: Long): Float {
        if (durationUs <= 0L) return 0f
        return (timeUs.toDouble() / durationUs * width).toFloat().coerceIn(0f, width.toFloat())
    }

    private fun timeToXUnclamped(timeUs: Long): Float {
        if (durationUs <= 0L) return 0f
        if (!hasZoomTransform()) return normalTimeToX(timeUs)
        return zoomAnchorX + ((timeUs - zoomFocusUs).toDouble() / durationUs * width * zoomFactor).toFloat()
    }

    private fun timeAtXForZoom(x: Float, zoom: Float): Long {
        if (width <= 0 || durationUs <= 0L) return 0L
        val raw = zoomFocusUs + (x - zoomAnchorX).toDouble() * durationUs / (width * zoom)
        return raw.roundToLong().coerceIn(0L, durationUs)
    }

    private fun timeAtX(x: Float): Long {
        if (width <= 0) return 0L
        val raw = if (!hasZoomTransform()) {
            x.toDouble() / width * durationUs
        } else {
            zoomFocusUs + (x - zoomAnchorX).toDouble() * durationUs / (width * zoomFactor)
        }
        return raw.roundToLong().coerceIn(0L, durationUs)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object {
        /** Fine frames requested for a zoomed window. */
        const val ZOOM_FRAME_COUNT = 24

        private const val LONG_PRESS_ZOOM_MS = 1000L
        private const val ZOOM_IN_DURATION_MS = 260L
        private const val ZOOM_OUT_DURATION_MS = 240L
        private const val MODE_NONE = 0
        private const val MODE_START = 1
        private const val MODE_END = 2
        private const val MODE_SCRUB = 3
    }
}
