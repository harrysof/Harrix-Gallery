package org.fossify.gallery.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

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

    var onValueChanged: ((value: Float, finished: Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD400.toInt()
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFFFFF.toInt()
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD400.toInt()
        style = Paint.Style.FILL
    }
    private val trianglePath = Path()
    private var padding = 14f * density

    init {
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0) return
        val centerY = height * 0.58f
        val maxTickHeight = 15f * density

        var angle = -MAX_ANGLE
        while (angle <= MAX_ANGLE) {
            val x = xForAngle(angle)
            val isMajor = (angle.roundToInt() % 15) == 0
            val isMedium = (angle.roundToInt() % 5) == 0
            val tickHeight = when {
                isMajor -> maxTickHeight
                isMedium -> maxTickHeight * 0.7f
                else -> maxTickHeight * 0.4f
            }
            tickPaint.color = if (isMajor) 0xCCFFFFFF.toInt() else 0x55FFFFFF.toInt()
            canvas.drawLine(x, centerY - tickHeight / 2f, x, centerY + tickHeight / 2f, tickPaint)
            if (isMajor) {
                val label = "${angle.toInt()}°"
                canvas.drawText(label, x, height - 2f * density, labelPaint)
            }
            angle += 1f
        }

        val activeX = xForAngle(valueDegrees)
        canvas.drawLine(activeX, height * 0.18f, activeX, height * 0.82f, activePaint)
        trianglePath.reset()
        trianglePath.moveTo(activeX - 4f * density, height * 0.08f)
        trianglePath.lineTo(activeX + 4f * density, height * 0.08f)
        trianglePath.lineTo(activeX, height * 0.18f)
        trianglePath.close()
        canvas.drawPath(trianglePath, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateValue(event.x, finished = false)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                updateValue(event.x, finished = true)
                performClick()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateValue(x: Float, finished: Boolean) {
        val trackWidth = (width - padding * 2).coerceAtLeast(1f)
        val fraction = ((x - padding) / trackWidth).coerceIn(0f, 1f)
        val value = (-MAX_ANGLE + fraction * MAX_ANGLE * 2f).roundToInt().toFloat()
        if (value != valueDegrees) {
            valueDegrees = value
            onValueChanged?.invoke(value, finished)
        } else if (finished) {
            onValueChanged?.invoke(value, true)
        }
    }

    private fun xForAngle(angle: Float): Float {
        val trackWidth = (width - padding * 2).coerceAtLeast(1f)
        return padding + ((angle + MAX_ANGLE) / (MAX_ANGLE * 2f)) * trackWidth
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val MAX_ANGLE = 45f
    }
}
