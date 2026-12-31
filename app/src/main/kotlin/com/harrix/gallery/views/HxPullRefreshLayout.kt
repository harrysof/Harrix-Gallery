package com.harrix.gallery.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.RecyclerView
import com.harrix.gallery.helpers.HxMotion
import com.harrix.gallery.helpers.hxPalette
import kotlin.math.abs
import kotlin.math.exp

/**
 * iOS-style pull-to-refresh container for the folder grid.
 *
 * The whole content follows the finger with an asymptotic rubber-band curve. A refresh
 * indicator is drawn in the gap that opens above the grid, the title bar stays untouched and
 * ordinary scrolling is never intercepted unless the grid is already at the very top.
 */
class HxPullRefreshLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val threshold = 64f * density
    private val holdDistance = 56f * density
    private val maxPull = 156f * density
    private val indicatorRadius = 10f * density
    private val indicatorStroke = 2.4f * density

    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = indicatorStroke
        strokeCap = Paint.Cap.ROUND
    }
    private val indicatorOval = RectF()

    private var onRefreshListener: (() -> Unit)? = null
    private var refreshing = false
    private var currentPull = 0f
    private var rawPull = 0f
    private var spinAngle = 0f

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var canPullFromDown = false
    private var pullAnimation: SpringAnimation? = null

    private val spinRunnable = object : Runnable {
        override fun run() {
            if (!refreshing || !isAttachedToWindow) return
            spinAngle = (spinAngle + 9f) % 360f
            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        setWillNotDraw(false)
    }

    var isRefreshing: Boolean
        get() = refreshing
        set(value) {
            if (refreshing == value) return
            refreshing = value
            if (value) {
                beginRefreshing()
            } else {
                finishRefreshing()
            }
        }

    fun setOnRefreshListener(listener: () -> Unit) {
        onRefreshListener = listener
    }

    override fun onDetachedFromWindow() {
        cancelPullAnimation()
        removeCallbacks(spinRunnable)
        dragging = false
        super.onDetachedFromWindow()
    }

    private fun content(): android.view.View? = if (childCount > 0) getChildAt(0) else null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val child = content()
        if (child != null) {
            var needsUnspecifiedMeasure = false
            val childWidth = if (widthMode == MeasureSpec.UNSPECIFIED) {
                needsUnspecifiedMeasure = true
                0
            } else {
                (widthSize - paddingLeft - paddingRight).coerceAtLeast(0)
            }
            val childHeight = if (heightMode == MeasureSpec.UNSPECIFIED) {
                needsUnspecifiedMeasure = true
                0
            } else {
                (heightSize - paddingTop - paddingBottom).coerceAtLeast(0)
            }
            if (needsUnspecifiedMeasure) {
                child.measure(
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
            }
            val finalChildWidth = if (widthMode == MeasureSpec.UNSPECIFIED) child.measuredWidth else childWidth
            val finalChildHeight = if (heightMode == MeasureSpec.UNSPECIFIED) child.measuredHeight else childHeight
            child.measure(
                MeasureSpec.makeMeasureSpec(finalChildWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(finalChildHeight, MeasureSpec.EXACTLY),
            )
        }
        val measuredWidth = if (widthMode == MeasureSpec.UNSPECIFIED) child?.measuredWidth ?: 0 else widthSize
        val measuredHeight = if (heightMode == MeasureSpec.UNSPECIFIED) child?.measuredHeight ?: 0 else heightSize
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    private fun findRecycler(view: android.view.View?): RecyclerView? {
        if (view == null) return null
        if (view is RecyclerView) return view
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                findRecycler(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun canPull(): Boolean {
        val recycler = findRecycler(content()) ?: return false
        return !recycler.canScrollVertically(-1)
    }

    private fun resistance(raw: Float): Float {
        if (raw <= 0f) return 0f
        return maxPull * (1f - exp(-raw * 1.25f / maxPull))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isEnabled) return false
        val child = content() ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = ev.getPointerId(0)
                downX = ev.x
                downY = ev.y
                rawPull = 0f
                dragging = false
                canPullFromDown = !refreshing && canPull()
                if (currentPull > 0f && !refreshing && !dragging) {
                    // Touching while the grid is springing back lets the user grab it.
                    cancelPullAnimation()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragging) return true
                if (!canPullFromDown || refreshing) return false
                if (ev.pointerCount > 1) {
                    canPullFromDown = false
                    return false
                }
                val pointerIndex = ev.findPointerIndex(activePointerId)
                if (pointerIndex < 0) return false
                val x = ev.getX(pointerIndex)
                val y = ev.getY(pointerIndex)
                val dx = x - downX
                val dy = y - downY
                if (dy > touchSlop && dy > abs(dx) * 1.15f && canPull()) {
                    dragging = true
                    rawPull = (dy - touchSlop).coerceAtLeast(0f)
                    cancelPullAnimation()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    updatePull(resistance(rawPull))
                    return true
                }
                if (dy < -touchSlop || (abs(dx) > touchSlop && abs(dx) > abs(dy))) {
                    canPullFromDown = false
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                canPullFromDown = false
                dragging = false
            }
        }
        if (dragging && child.translationY > 0f) return true
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex < 0) {
                    finishDrag(canceled = true)
                    return true
                }
                val y = event.getY(pointerIndex)
                rawPull = (y - downY - touchSlop).coerceAtLeast(0f)
                updatePull(resistance(rawPull))
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upIndex = event.actionIndex
                if (event.getPointerId(upIndex) == activePointerId) {
                    val newIndex = if (upIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        downY = event.getY(newIndex) - rawPull - touchSlop
                        downX = event.getX(newIndex)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    finishDrag(event.actionMasked == MotionEvent.ACTION_CANCEL)
                }
                return true
            }
        }
        return dragging
    }

    private fun finishDrag(canceled: Boolean) {
        if (!dragging) return
        dragging = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        if (!canceled && currentPull >= threshold) {
            refreshing = true
            animatePullTo(holdDistance, stiffness = 300f, damping = 0.86f)
            startSpinner()
            onRefreshListener?.invoke()
        } else {
            animatePullTo(0f, stiffness = HxMotion.SPRING_STIFFNESS, damping = 0.82f)
        }
    }

    private fun beginRefreshing() {
        if (content() == null) return
        startSpinner()
        animatePullTo(holdDistance, stiffness = 300f, damping = 0.86f)
    }

    private fun finishRefreshing() {
        removeCallbacks(spinRunnable)
        if (dragging) return
        animatePullTo(0f, stiffness = 380f, damping = 0.95f)
    }

    private fun animatePullTo(target: Float, stiffness: Float, damping: Float) {
        val child = content() ?: return
        cancelPullAnimation()
        if (!HxMotion.animationsEnabled(context)) {
            updatePull(target)
            return
        }
        val animation = SpringAnimation(child, DynamicAnimation.TRANSLATION_Y, target).apply {
            spring = SpringForce(target)
                .setStiffness(stiffness)
                .setDampingRatio(damping)
            addUpdateListener { _, value, _ ->
                currentPull = value.coerceAtLeast(0f)
                invalidate()
            }
            addEndListener { _, canceled, _, _ ->
                if (!canceled && pullAnimation === this@apply) {
                    pullAnimation = null
                    currentPull = target
                    child.translationY = target
                    invalidate()
                }
            }
            start()
        }
        pullAnimation = animation
    }

    private fun cancelPullAnimation() {
        pullAnimation?.cancel()
        pullAnimation = null
    }

    private fun updatePull(pull: Float) {
        currentPull = pull.coerceAtLeast(0f)
        content()?.translationY = currentPull
        invalidate()
    }

    private fun startSpinner() {
        removeCallbacks(spinRunnable)
        spinAngle = 0f
        postOnAnimation(spinRunnable)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (currentPull > 0.5f) {
            drawIndicator(canvas, currentPull)
        }
        super.dispatchDraw(canvas)
    }

    private fun drawIndicator(canvas: Canvas, gap: Float) {
        val fraction = (gap / threshold).coerceIn(0f, 1f)
        val alpha = if (refreshing) 1f else fraction
        if (alpha <= 0.01f) return
        val cx = width / 2f
        val cy = (gap * 0.5f).coerceAtLeast(indicatorRadius + 2f * density)
        val accent = context.hxPalette().accent

        indicatorOval.set(cx - indicatorRadius, cy - indicatorRadius, cx + indicatorRadius, cy + indicatorRadius)

        indicatorPaint.color = accent
        indicatorPaint.alpha = (alpha * 48f).toInt().coerceIn(0, 255)
        canvas.drawArc(indicatorOval, 0f, 360f, false, indicatorPaint)

        indicatorPaint.color = accent
        indicatorPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        if (refreshing) {
            canvas.drawArc(indicatorOval, spinAngle, 280f, false, indicatorPaint)
        } else {
            val sweep = 34f + 246f * fraction
            canvas.drawArc(indicatorOval, -90f, sweep, false, indicatorPaint)
        }
    }
}
