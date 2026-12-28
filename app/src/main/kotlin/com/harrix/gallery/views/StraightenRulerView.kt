package com.harrix.gallery.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Straighten ruler with a centered tick track, degree labels and an accent indicator.
 * Dragging is relative (one full-width swipe sweeps a controlled 45°) so the image never
 * jumps to an absolute touch position, and values are reported in 0.1° steps between -45° and +45°.
 * Double-tapping the ruler resets it to 0°.
 */
class StraightenRulerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var valueDegrees: Float = 0f
        set(value) {
            field = value.coerceIn(-MAX_ANGLE, MAX_ANGLE)
            invalidate()
        }

    var accentColor: Int = 0xFFFFD166.toInt()
        set(value) {
            field = value
            activePaint.color = value
            thumbPaint.color = value
            invalidate()
        }

    var onValueChanged: ((value: Float, finished: Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFFFFF.toInt()
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        style = Paint.Style.FILL
    }
    private val trianglePath = Path()
    private var padding = 18f * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false
    private var dragStartX = 0f
    private var dragStartValue = 0f
    private var lastTapUpTime = 0L

    init {
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val trackWidth = (width - padding * 2).coerceAtLeast(1f)
        val pixelsPerDegree = trackWidth / (MAX_ANGLE * 2f)
        val centerY = height * 0.50f
        val maxTickHeight = 13f * density

        // Draw ticks only inside the visible range so zooms stay cheap.
        val drawPaddingDegrees = (padding / pixelsPerDegree).toInt() + 1
        val startAngle = (-MAX_ANGLE).toInt() - drawPaddingDegrees
        val endAngle = MAX_ANGLE.toInt() + drawPaddingDegrees
        for (angle in startAngle..endAngle) {
            if (angle < -MAX_ANGLE.toInt() || angle > MAX_ANGLE.toInt()) continue
            val x = padding + (angle + MAX_ANGLE) * pixelsPerDegree
            if (x < -4f * density || x > width + 4f * density) continue
            val isMajor = angle % 15 == 0
            val isMedium = angle % 5 == 0
            val tickHeight = when {
                isMajor -> maxTickHeight
                isMedium -> maxTickHeight * 0.68f
                else -> maxTickHeight * 0.36f
            }
            tickPaint.color = when {
                isMajor -> 0xCCFFFFFF.toInt()
                isMedium -> 0x88FFFFFF.toInt()
                else -> 0x4DFFFFFF
            }
            canvas.drawLine(x, centerY - tickHeight / 2f, x, centerY + tickHeight / 2f, tickPaint)
            if (isMajor) {
                labelPaint.color = 0x99FFFFFF.toInt()
                canvas.drawText("$angle°", x, height - 3f * density, labelPaint)
            }
        }

        // Zero marker is slightly stronger than ordinary ticks.
        val zeroX = padding + MAX_ANGLE * pixelsPerDegree
        zeroPaint.color = 0xCCFFFFFF.toInt()
        canvas.drawLine(zeroX, centerY - maxTickHeight * 0.8f, zeroX, centerY + maxTickHeight * 0.8f, zeroPaint)

        val activeX = padding + (valueDegrees + MAX_ANGLE) * pixelsPerDegree
        canvas.drawLine(activeX, height * 0.14f, activeX, height * 0.82f, activePaint)
        trianglePath.reset()
        trianglePath.moveTo(activeX - 4.5f * density, height * 0.06f)
        trianglePath.lineTo(activeX + 4.5f * density, height * 0.06f)
        trianglePath.lineTo(activeX, height * 0.17f)
        trianglePath.close()
        canvas.drawPath(trianglePath, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                dragStartX = event.x
                dragStartValue = valueDegrees
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return true
                val trackWidth = (width - padding * 2).coerceAtLeast(1f)
                // Relative drag instead of jumping to the absolute touch position; a full-width
                // swipe sweeps DRAG_DEGREES_PER_WIDTH degrees, which keeps fine adjustments easy.
                val degreesPerPixel = DRAG_DEGREES_PER_WIDTH / trackWidth
                val delta = (event.x - dragStartX) * degreesPerPixel
                val target = (dragStartValue + delta).coerceIn(-MAX_ANGLE, MAX_ANGLE)
                val value = (target * 10f).roundToInt() / 10f
                if (value != valueDegrees) {
                    valueDegrees = value
                    onValueChanged?.invoke(value, false)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return true
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                val isTap = event.actionMasked == MotionEvent.ACTION_UP &&
                    abs(event.x - dragStartX) <= touchSlop
                val now = SystemClock.uptimeMillis()
                if (isTap && now - lastTapUpTime <= DOUBLE_TAP_TIMEOUT_MS) {
                    lastTapUpTime = 0L
                    if (valueDegrees != 0f) {
                        valueDegrees = 0f
                    }
                } else {
                    lastTapUpTime = if (isTap) now else 0L
                }
                performClick()
                onValueChanged?.invoke(valueDegrees, true)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object {
        const val MAX_ANGLE = 45f

        /** Degrees swept by dragging across the full ruler width. */
        private const val DRAG_DEGREES_PER_WIDTH = 45f
        private const val DOUBLE_TAP_TIMEOUT_MS = 320L
    }
}
