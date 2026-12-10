package org.fossify.gallery.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.fossify.gallery.helpers.VideoEditSegment
import kotlin.math.abs
import kotlin.math.min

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

    private val density = resources.displayMetrics.density
    private val timelinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
    private val playheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        strokeWidth = 1.5f * density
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
    private var mode = MODE_NONE
    private var downX = 0f
    private var lastScrubUs = 0L
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    init {
        isClickable = true
        isFocusable = true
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
        if (thumbnails.isEmpty()) {
            return
        }
        val cellWidth = width.toFloat() / thumbnails.size
        thumbnails.forEachIndexed { index, bitmap ->
            val left = index * cellWidth
            if (bitmap == null || bitmap.isRecycled) {
                canvas.drawRect(left, 0f, left + cellWidth, height.toFloat(), backgroundPaint)
                return@forEachIndexed
            }
            val scale = maxOf(cellWidth / bitmap.width, height.toFloat() / bitmap.height)
            val sourceWidth = (cellWidth / scale).toInt().coerceAtMost(bitmap.width)
            val sourceHeight = (height / scale).toInt().coerceAtMost(bitmap.height)
            val sourceLeft = ((bitmap.width - sourceWidth) / 2).coerceAtLeast(0)
            val sourceTop = ((bitmap.height - sourceHeight) / 2).coerceAtLeast(0)
            sourceRect.set(sourceLeft, sourceTop, sourceLeft + sourceWidth, sourceTop + sourceHeight)
            destinationRect.set(left, 0f, left + cellWidth + 1f, height.toFloat())
            canvas.drawBitmap(bitmap, sourceRect, destinationRect, timelinePaint)
        }
    }

    private fun drawDimming(canvas: Canvas) {
        if (segments.isEmpty()) return
        val active = segments.getOrNull(activeSegmentIndex)
        val activeStart = active?.trimStartUs ?: 0L
        val activeEnd = active?.trimEndUs ?: durationUs
        val startX = timeToX(activeStart)
        val endX = timeToX(activeEnd)
        canvas.drawRect(0f, 0f, startX, height.toFloat(), dimPaint)
        canvas.drawRect(endX, 0f, width.toFloat(), height.toFloat(), dimPaint)

        segments.forEach { segment ->
            if (segment.isDeleted) {
                canvas.drawRect(
                    timeToX(segment.trimStartUs),
                    0f,
                    timeToX(segment.trimEndUs),
                    height.toFloat(),
                    deletedPaint,
                )
            } else if (segment !== active) {
                canvas.drawRect(
                    timeToX(segment.trimStartUs),
                    0f,
                    timeToX(segment.trimEndUs),
                    height.toFloat(),
                    inactiveDimPaint,
                )
            }
        }
    }

    private fun drawSplitMarkers(canvas: Canvas) {
        segments.drop(1).forEach { segment ->
            val x = timeToX(segment.splitStartUs)
            val path = Path().apply {
                moveTo(x, 0f)
                lineTo(x, height.toFloat())
            }
            val dash = 4f * density
            val gap = 4f * density
            val dashed = android.graphics.DashPathEffect(floatArrayOf(dash, gap), 0f)
            splitPaint.pathEffect = dashed
            canvas.drawPath(path, splitPaint)
        }
        splitPaint.pathEffect = null
    }

    private fun drawHandles(canvas: Canvas) {
        val active = segments.getOrNull(activeSegmentIndex) ?: return
        if (active.isDeleted) return
        val startX = (timeToX(active.trimStartUs) + handleWidth / 2f)
            .coerceAtMost(width - handleWidth / 2f)
        val endX = (timeToX(active.trimEndUs) - handleWidth / 2f)
            .coerceAtLeast(handleWidth / 2f)
        drawHandle(canvas, startX, isStart = true)
        drawHandle(canvas, endX, isStart = false)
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
        val x = timeToX(playheadUs)
        canvas.drawLine(x, 0f, x, height.toFloat(), playheadPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (durationUs <= 0L) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downX = event.x
                lastScrubUs = timeAtX(event.x)
                mode = detectMode(event.x)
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
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.findPointerIndex(activePointerId) < 0) return false
                val x = event.getX(event.findPointerIndex(activePointerId))
                when (mode) {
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
                val x = if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    val index = event.findPointerIndex(activePointerId)
                    if (index >= 0) event.getX(index) else event.x
                } else {
                    event.x
                }
                when (mode) {
                    MODE_START -> updateTrim(start = true, x = x, finished = true)
                    MODE_END -> updateTrim(start = false, x = x, finished = true)
                    MODE_SCRUB -> {
                        lastScrubUs = timeAtX(x)
                        if (abs(x - downX) < touchSlop) {
                            lastScrubUs = timeAtX(x)
                        }
                        onScrubFinished?.invoke(lastScrubUs)
                    }
                }
                mode = MODE_NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun detectMode(x: Float): Int {
        val active = segments.getOrNull(activeSegmentIndex) ?: return MODE_SCRUB
        if (active.isDeleted) return MODE_SCRUB
        val startDistance = abs(x - timeToX(active.trimStartUs))
        val endDistance = abs(x - timeToX(active.trimEndUs))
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

    private fun timeToX(timeUs: Long): Float {
        if (durationUs <= 0L) return 0f
        return (timeUs.toDouble() / durationUs * width).toFloat().coerceIn(0f, width.toFloat())
    }

    private fun timeAtX(x: Float): Long {
        if (width <= 0) return 0L
        return (x / width * durationUs).toLong().coerceIn(0L, durationUs)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val MODE_NONE = 0
        const val MODE_START = 1
        const val MODE_END = 2
        const val MODE_SCRUB = 3
    }
}
