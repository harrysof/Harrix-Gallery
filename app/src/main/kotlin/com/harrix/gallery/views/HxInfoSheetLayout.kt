package com.harrix.gallery.views

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.harrix.gallery.R
import com.harrix.gallery.helpers.HxMotion
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Single-card, two-level info sheet.
 *
 * A continuous [position] in [0, 2] drives every visual property: 0 is closed, 1 is the
 * compact summary, 2 is the full property list. Dragging moves this value directly so the
 * card follows the finger pixel-for-pixel, while settle springs only run after release.
 */
@SuppressLint("ClickableViewAccessibility")
class HxInfoSheetLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Level(val position: Float) {
        CLOSED(0f),
        LEVEL_ONE(1f),
        LEVEL_TWO(2f),
    }

    companion object {
        /** Finger travel from closed that opens level 2 directly, as a fraction of screen height. */
        const val LONG_SWIPE_OPEN_LEVEL_TWO_FRACTION = 0.40f
        private const val SETTLE_SLOP_DP = 8f
    }

    var onVisualPositionChanged: ((Float) -> Unit)? = null
    var onLevelSettled: ((Level) -> Unit)? = null

    /** Extra clearance above the sheet (status bar/cutout plus breathing room). */
    var topClearancePx: Int = 0
        set(value) {
            if (field != value) {
                field = value
                metricsDirty = true
            }
        }

    private lateinit var scrollView: NestedScrollView
    private lateinit var quickBlock: View

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val settleSlop = SETTLE_SLOP_DP * density
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()

    private var levelOneHeight = 0
    private var fullHeight = 0
    private var levelTwoHeight = 0
    private var metricsDirty = true

    private var position = 0f
    private var targetLevel = Level.CLOSED
    private var animator: SpringAnimation? = null

    private var velocityTracker: VelocityTracker? = null

    // Drag originating on the sheet itself.
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var gestureStartLevel = Level.CLOSED
    private var draggingSheet = false
    private var intercepting = false

    // Drag originating on the viewer content while the sheet is visible.
    private var contentDragging = false
    private var contentStartLevel = Level.LEVEL_ONE

    // Upward drag starting from closed while the finger is on the viewer content.
    private var externalSwipeActive = false
    private var wasBeyondLongSwipe = false

    private val positionProperty = object : FloatPropertyCompat<HxInfoSheetLayout>("infoSheetPosition") {
        override fun getValue(obj: HxInfoSheetLayout): Float = obj.position
        override fun setValue(obj: HxInfoSheetLayout, value: Float) = obj.setVisualPosition(value)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        scrollView = findViewById(R.id.details_scroll)
        quickBlock = findViewById(R.id.details_quick_block)
    }

    val currentLevel: Level
        get() = targetLevel

    val isOpenOrAnimating: Boolean
        get() = targetLevel != Level.CLOSED || position > 0.0001f || animator?.isRunning == true

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) metricsDirty = true
    }

    override fun onDetachedFromWindow() {
        cancelAnimator()
        recycleVelocityTracker()
        super.onDetachedFromWindow()
    }

    /** Call after binding new details text or rows. */
    fun onContentChanged() {
        metricsDirty = true
        if (draggingSheet || contentDragging || externalSwipeActive) return
        if (animator?.isRunning == true) return
        if (targetLevel == Level.CLOSED && position <= 0.0001f) return
        ensureMetrics()
        setVisualPosition(targetLevel.position)
    }

    fun setLevelImmediate(level: Level) {
        cancelAnimator()
        targetLevel = level
        ensureMetrics()
        setVisualPosition(level.position)
    }

    fun animateToLevel(level: Level, initialPositionVelocity: Float = 0f) {
        cancelAnimator()
        ensureMetrics()
        targetLevel = level
        val target = level.position
        if (!HxMotion.animationsEnabled(context) || abs(position - target) < 0.0005f) {
            setVisualPosition(target)
            onLevelSettled?.invoke(level)
            return
        }
        val spring = SpringAnimation(this, positionProperty, target).apply {
            spring = SpringForce(target)
                .setStiffness(620f)
                .setDampingRatio(0.86f)
            if (initialPositionVelocity != 0f) {
                setStartVelocity(initialPositionVelocity.coerceIn(-26f, 26f))
            }
            addUpdateListener { _, value, _ -> setVisualPosition(value) }
            addEndListener { _, canceled, _, _ ->
                if (animator === this) animator = null
                if (!canceled) {
                    setVisualPosition(target)
                    onLevelSettled?.invoke(level)
                }
            }
        }
        animator = spring
        spring.start()
    }

    /** Returns true when Back consumed a sheet level. */
    fun handleBack(): Boolean {
        return when {
            targetLevel == Level.LEVEL_TWO || position > 1.5f -> {
                animateToLevel(Level.LEVEL_ONE)
                true
            }
            targetLevel == Level.LEVEL_ONE || position > 0.0001f -> {
                animateToLevel(Level.CLOSED)
                true
            }
            else -> false
        }
    }

    fun longSwipeDistancePx(): Float {
        val parentHeight = (parent as? View)?.height?.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        return parentHeight * LONG_SWIPE_OPEN_LEVEL_TWO_FRACTION
    }

    // --- External upward swipe from closed (started on viewer content) -------------------

    fun beginExternalSwipeUp() {
        cancelAnimator()
        externalSwipeActive = true
        contentDragging = false
        wasBeyondLongSwipe = false
        targetLevel = Level.CLOSED
        if (position != 0f) setVisualPosition(0f)
        ensureMetrics()
    }

    fun updateExternalSwipeUp(distanceUp: Float) {
        if (!externalSwipeActive) return
        val positive = distanceUp.coerceAtLeast(0f)
        val longDistance = longSwipeDistancePx().coerceAtLeast(1f)
        val h1 = levelOneHeight.coerceAtLeast(1).toFloat()
        val newPosition = when {
            positive <= 0f -> 0f
            longDistance > h1 -> {
                if (positive <= h1) {
                    positive / h1
                } else {
                    1f + (positive - h1) / (longDistance - h1)
                }
            }
            else -> (positive / longDistance) * 2f
        }.coerceIn(0f, 2f)
        setVisualPosition(newPosition)

        val beyond = positive >= longDistance
        if (beyond != wasBeyondLongSwipe) {
            wasBeyondLongSwipe = beyond
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun endExternalSwipeUp(distanceUp: Float, velocityUp: Float, canceled: Boolean) {
        if (!externalSwipeActive) return
        externalSwipeActive = false
        val target = when {
            canceled -> Level.CLOSED
            distanceUp < touchSlop -> Level.CLOSED
            distanceUp >= longSwipeDistancePx() -> Level.LEVEL_TWO
            else -> Level.LEVEL_ONE
        }
        val scale = max(levelOneHeight, max(1, levelTwoHeight - levelOneHeight)).toFloat()
        animateToLevel(target, velocityUp / scale)
    }

    // --- Drags started on viewer content while the sheet is already visible -------------

    fun beginContentSheetDrag(): Boolean {
        if (targetLevel == Level.CLOSED && position <= 0.0001f) return false
        cancelAnimator()
        contentDragging = true
        contentStartLevel = if (targetLevel == Level.CLOSED) nearestLevel(position) else targetLevel
        targetLevel = contentStartLevel
        ensureMetrics()
        return true
    }

    fun dragContentSheetBy(deltaY: Float) {
        if (!contentDragging) return
        val h1 = levelOneHeight.coerceAtLeast(1).toFloat()
        val expandRange = (levelTwoHeight - levelOneHeight).coerceAtLeast(1).toFloat()
        val newPosition = when (contentStartLevel) {
            Level.LEVEL_ONE -> if (deltaY < 0f) {
                1f + (-deltaY / expandRange)
            } else {
                1f - (deltaY / h1)
            }
            Level.LEVEL_TWO -> if (deltaY > 0f) 2f - (deltaY / expandRange) else 2f
            Level.CLOSED -> 0f
        }
        setVisualPosition(newPosition.coerceIn(0f, 2f))
    }

    fun endContentSheetDrag(deltaY: Float, velocityY: Float, canceled: Boolean) {
        if (!contentDragging) return
        contentDragging = false
        val target = when (contentStartLevel) {
            Level.LEVEL_ONE -> when {
                canceled -> Level.LEVEL_ONE
                deltaY < -settleSlop || velocityY < -touchSlop * 10f -> Level.LEVEL_TWO
                deltaY > settleSlop || velocityY > touchSlop * 10f -> Level.CLOSED
                else -> Level.LEVEL_ONE
            }
            Level.LEVEL_TWO -> {
                if (!canceled && (deltaY > settleSlop || velocityY > touchSlop * 10f)) {
                    Level.LEVEL_ONE
                } else {
                    Level.LEVEL_TWO
                }
            }
            Level.CLOSED -> Level.CLOSED
        }
        val scale = max(levelOneHeight, max(1, levelTwoHeight - levelOneHeight)).toFloat()
        animateToLevel(target, -velocityY / scale)
    }

    // --- Sheet-originated touch handling -------------------------------------------------

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!::scrollView.isInitialized || (targetLevel == Level.CLOSED && position <= 0.0001f)) {
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawY = ev.rawY
                draggingSheet = false
                intercepting = false
                gestureStartLevel = nearestLevel(position)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                lastRawY = ev.rawY
                if (draggingSheet) return true
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.08f && canStartSheetDrag(gestureStartLevel, dy)) {
                    cancelAnimator()
                    targetLevel = gestureStartLevel
                    draggingSheet = true
                    intercepting = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    ensureMetrics()
                    dragSheetFromGesture(dy)
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                resetOwnGesture()
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                lastRawY = event.rawY
                if (draggingSheet) {
                    dragSheetFromGesture(event.rawY - downRawY)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (draggingSheet) {
                    finishOwnDrag(event.actionMasked == MotionEvent.ACTION_CANCEL)
                }
                resetOwnGesture()
                return true
            }
        }
        return draggingSheet
    }

    private fun canStartSheetDrag(startLevel: Level, dy: Float): Boolean {
        return when (startLevel) {
            Level.LEVEL_ONE -> true
            Level.LEVEL_TWO -> dy > 0f && !scrollView.canScrollVertically(-1) && scrollView.scrollY <= 0
            Level.CLOSED -> false
        }
    }

    private fun dragSheetFromGesture(dy: Float) {
        val h1 = levelOneHeight.coerceAtLeast(1).toFloat()
        val expandRange = (levelTwoHeight - levelOneHeight).coerceAtLeast(1).toFloat()
        val newPosition = when (gestureStartLevel) {
            Level.LEVEL_ONE -> if (dy < 0f) {
                1f + (-dy / expandRange)
            } else {
                1f - (dy / h1)
            }
            Level.LEVEL_TWO -> 2f - (dy / expandRange).coerceAtLeast(0f)
            Level.CLOSED -> 0f
        }
        setVisualPosition(newPosition.coerceIn(0f, 2f))
    }

    private fun finishOwnDrag(canceled: Boolean) {
        val dy = lastRawY - downRawY
        val velocityY = currentYVelocity()
        val target = when (gestureStartLevel) {
            Level.LEVEL_ONE -> when {
                canceled -> Level.LEVEL_ONE
                dy < -settleSlop || velocityY < -touchSlop * 10f -> Level.LEVEL_TWO
                dy > settleSlop || velocityY > touchSlop * 10f -> Level.CLOSED
                else -> Level.LEVEL_ONE
            }
            Level.LEVEL_TWO -> {
                if (!canceled && (dy > settleSlop || velocityY > touchSlop * 10f)) {
                    Level.LEVEL_ONE
                } else {
                    Level.LEVEL_TWO
                }
            }
            Level.CLOSED -> Level.CLOSED
        }
        val scale = max(levelOneHeight, max(1, levelTwoHeight - levelOneHeight)).toFloat()
        animateToLevel(target, -velocityY / scale)
    }

    private fun currentYVelocity(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(1000, maxFlingVelocity * 2f)
        return tracker.yVelocity
    }

    private fun resetOwnGesture() {
        draggingSheet = false
        intercepting = false
        recycleVelocityTracker()
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    // --- Rendering / measurement ---------------------------------------------------------

    private fun nearestLevel(pos: Float): Level = when {
        pos < 0.5f -> Level.CLOSED
        pos < 1.5f -> Level.LEVEL_ONE
        else -> Level.LEVEL_TWO
    }

    private fun cancelAnimator() {
        animator?.cancel()
        animator = null
    }

    private fun ensureMetrics() {
        if (!::scrollView.isInitialized) return
        if (!metricsDirty && levelOneHeight > 0 && levelTwoHeight >= levelOneHeight) return

        val parentView = parent as? View
        val fullWidth = parentView?.width?.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        val ownMargins = (layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.leftMargin + it.rightMargin
        } ?: 0
        val widthSpec = MeasureSpec.makeMeasureSpec(max(1, fullWidth - ownMargins), MeasureSpec.EXACTLY)

        // Measure the compact card.
        scrollView.visibility = GONE
        val lp = layoutParams
        val oldHeight = lp?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        lp?.height = ViewGroup.LayoutParams.WRAP_CONTENT
        measure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val compactHeight = measuredHeight.coerceAtLeast(1)

        // Measure the full card including every property row.
        scrollView.visibility = VISIBLE
        scrollView.layoutParams = scrollView.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        measure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val naturalFullHeight = measuredHeight.coerceAtLeast(compactHeight)

        val parentHeight = parentView?.height?.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        val maxHeight = (parentHeight - topClearancePx).coerceAtLeast(compactHeight)
        levelOneHeight = compactHeight
        fullHeight = naturalFullHeight
        levelTwoHeight = naturalFullHeight.coerceAtMost(maxHeight).coerceAtLeast(compactHeight)
        lp?.height = oldHeight
        metricsDirty = false
    }

    private fun setVisualPosition(rawPosition: Float) {
        val clamped = rawPosition.coerceIn(0f, 2f)
        position = clamped
        renderPosition(clamped)
    }

    private fun renderPosition(pos: Float) {
        if (!::scrollView.isInitialized) return
        ensureMetrics()
        val h1 = levelOneHeight.coerceAtLeast(1)
        val lp = layoutParams ?: return

        when {
            pos <= 0.0001f -> {
                visibility = INVISIBLE
                translationY = 0f
                alpha = 1f
                scrollView.visibility = GONE
                if (lp.height != h1) {
                    lp.height = h1
                    requestLayout()
                }
            }

            pos <= 1f -> {
                if (visibility != VISIBLE) visibility = VISIBLE
                alpha = 1f
                translationY = (1f - pos) * h1
                scrollView.visibility = GONE
                if (scrollView.scrollY != 0) scrollView.scrollTo(0, 0)
                if (lp.height != h1) {
                    lp.height = h1
                    requestLayout()
                }
            }

            else -> {
                if (visibility != VISIBLE) visibility = VISIBLE
                alpha = 1f
                translationY = 0f
                val fraction = (pos - 1f).coerceIn(0f, 1f)
                val currentHeight = (h1 + (levelTwoHeight - h1) * fraction).roundToInt()
                    .coerceIn(h1, max(h1, levelTwoHeight))
                val scrollHeight = (currentHeight - h1).coerceAtLeast(0)
                if (lp.height != currentHeight) {
                    lp.height = currentHeight
                    requestLayout()
                }
                val scrollLp = scrollView.layoutParams
                if (scrollHeight > 0) {
                    if (scrollView.visibility != VISIBLE) scrollView.visibility = VISIBLE
                    if (scrollLp.height != scrollHeight) {
                        scrollLp.height = scrollHeight
                        scrollView.layoutParams = scrollLp
                    }
                } else {
                    scrollView.visibility = GONE
                }
            }
        }
        onVisualPositionChanged?.invoke(pos)
    }
}
