package com.harrix.gallery.views

import android.graphics.RectF
import android.os.SystemClock
import android.util.SparseArray
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.harrix.gallery.helpers.HxGridPinchMath
import com.harrix.gallery.helpers.MAX_COLUMN_COUNT
import com.harrix.gallery.helpers.cancelPressFeedback
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared pinch-to-resize controller for the home folder grid and the folder media grid.
 *
 * The finger scale maps directly to a continuous column value. Between whole column changes
 * the grid is transformed on the canvas (one cheap draw-time matrix); at each column boundary
 * the layout is switched once and visible cells morph to the new grid over a short transition.
 * Thumbnails are never rebound inside MOVE events; the host reloads only visible thumbnails
 * after the release spring finishes.
 */
class HxGridPinchController(
    private val recyclerView: HxRecyclerView,
    private val host: Host,
) : RecyclerView.OnItemTouchListener, RecyclerView.OnChildAttachStateChangeListener {

    interface Host {
        fun canPinch(): Boolean
        fun isAnchorablePosition(position: Int): Boolean = true
        fun maxColumns(): Int = MAX_COLUMN_COUNT
        fun onSettleComplete(columnCount: Int, firstVisible: Int, lastVisible: Int, layoutChanged: Boolean)
    }

    data class DrawTransform(val scale: Float, val translateX: Float, val translateY: Float)

    private enum class MorphMode { NONE, REFLOW, SETTLE }
    private enum class PendingAction { NONE, REFLOW, SETTLE }

    private val density = recyclerView.resources.displayMetrics.density
    private val minStartDistance = 24f * density
    private val reflowDurationMs = 138f

    private val gridManager: GridLayoutManager?
        get() = recyclerView.layoutManager as? GridLayoutManager

    // Continuous gesture state.
    private var pinching = false
    private var consumingRemainder = false
    private var startSpan = 1
    private var gestureStartSpan = 1
    private var gestureHadReflow = false
    private var baseSpan = 1
    private var currentC = 1f
    private var adjustedStartDistance = 1f
    private var distanceBias = 0f
    private var focalX = 0f
    private var focalY = 0f
    private var anchorPosition = RecyclerView.NO_POSITION
    private var anchorU = 0f
    private var anchorV = 0f
    private var anchorBaseLeft = 0f
    private var anchorBaseTop = 0f
    private var anchorBaseWidth = 1f
    private var anchorBaseHeight = 1f
    private var lastTickColumn = 1

    private data class Sample(val time: Long, val c: Float)
    private val samples = ArrayDeque<Sample>()
    private var lastEventTime = 0L

    // Canvas transform used between column boundaries.
    private var globalTransformActive = false
    private var globalScale = 1f
    private var globalTx = 0f
    private var globalTy = 0f

    // Morph transition (column reflow or release settle).
    private var morphActive = false
    private var morphMode = MorphMode.NONE
    private var morphProgress = 0f
    private var morphStartRects: SparseArray<RectF>? = null
    private var reflowStartNanos = 0L
    private var settleSpring: SpringAnimation? = null
    private var globalSettleActive = false
    private var globalSettleStartScale = 1f
    private var globalSettleStartTx = 0f
    private var globalSettleStartTy = 0f

    // Pending layout action / release deferred while a column layout is in flight.
    private var pendingAction = PendingAction.NONE
    private var pendingSnapshot: SparseArray<RectF>? = null
    private var pendingSpan = 1
    private var deferredRelease: Boolean? = null
    private var settleTargetSpan = 1
    private var settleLayoutChanged = false
    private var settleRefreshNeeded = false
    private var settleResetToTop = false
    private var settleInitialVelocity = 0f
    private var settleStiffness = 620f
    private var settleDamping = 0.86f

    private val maxColumns: Int
        get() = host.maxColumns().coerceIn(1, MAX_COLUMN_COUNT)

    private val morphProgressProperty = object : FloatPropertyCompat<HxGridPinchController>("gridMorphProgress") {
        override fun getValue(obj: HxGridPinchController): Float = obj.morphProgress
        override fun setValue(obj: HxGridPinchController, value: Float) {
            if (obj.globalSettleActive) {
                obj.applyGlobalSettleFrame(value)
            } else {
                obj.applyMorphFrame(value)
            }
        }
    }

    private val reflowCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!morphActive || morphMode != MorphMode.REFLOW) return
            val elapsedMs = (System.nanoTime() - reflowStartNanos) / 1_000_000f
            val raw = (elapsedMs / reflowDurationMs).coerceIn(0f, 1f)
            val eased = 1f - (1f - raw) * (1f - raw) * (1f - raw)
            applyMorphFrame(eased)
            if (raw >= 1f) {
                finishReflowMorph()
            } else {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    init {
        recyclerView.addOnChildAttachStateChangeListener(this)
    }

    fun detach() {
        cancelActiveImmediately(notifyHost = false)
        cancelAnimations()
        recyclerView.removeOnChildAttachStateChangeListener(this)
        recyclerView.removeOnItemTouchListener(this)
    }

    fun onAttached() = Unit

    fun onDetached() {
        cancelActiveImmediately(notifyHost = true)
        cancelAnimations()
    }

    fun onAdapterChanging() {
        cancelActiveImmediately(notifyHost = true)
        cancelAnimations()
    }

    // --- Drawing -------------------------------------------------------------------------

    fun drawTransform(): DrawTransform? {
        if (!globalTransformActive || morphActive) return null
        if (abs(globalScale - 1f) < 0.00001f && abs(globalTx) < 0.01f && abs(globalTy) < 0.01f) return null
        return DrawTransform(globalScale, globalTx, globalTy)
    }

    // --- Touch interception --------------------------------------------------------------

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (settleSpring != null || pendingAction != PendingAction.NONE || (morphActive && !pinching)) {
                    finishTransientBeforeNewTouch()
                }
                consumingRemainder = false
                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount >= 2 && host.canPinch()) {
                    if (!pinching) {
                        if (startPinch(e)) {
                            consumingRemainder = true
                            return true
                        }
                    } else {
                        return true
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!pinching) consumingRemainder = false
            }
        }
        return pinching || consumingRemainder
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (pinching) updatePinch(e)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (pinching) {
                    addSample(e.eventTime, currentC)
                    lastEventTime = e.eventTime
                    finishPinch(e, canceled = false)
                }
            }

            MotionEvent.ACTION_UP -> {
                if (pinching) {
                    updatePinch(e)
                    finishPinch(e, canceled = false)
                }
                consumingRemainder = false
            }

            MotionEvent.ACTION_CANCEL -> {
                if (pinching) finishPinch(e, canceled = true)
                consumingRemainder = false
            }
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit

    override fun onChildViewAttachedToWindow(view: View) {
        // A newly attached view must start from an untransformed state; the active morph
        // frame will apply its entry transform immediately after layout.
        if (morphActive || globalTransformActive) {
            view.scaleX = 1f
            view.scaleY = 1f
            view.translationX = 0f
            view.translationY = 0f
            view.alpha = 1f
        }
    }

    override fun onChildViewDetachedFromWindow(view: View) {
        resetChildTransform(view)
    }

    // --- Pinch lifecycle -----------------------------------------------------------------

    private fun startPinch(e: MotionEvent): Boolean {
        val lm = gridManager ?: return false
        if (lm.spanCount <= 0) return false
        if (settleSpring != null || morphActive || pendingAction != PendingAction.NONE) {
            finishTransientBeforeNewTouch()
        }
        if (e.pointerCount < 2) return false

        val x0 = e.getX(0)
        val y0 = e.getY(0)
        val x1 = e.getX(1)
        val y1 = e.getY(1)
        recyclerView.cancelPressFeedback()
        focalX = (x0 + x1) * 0.5f
        focalY = (y0 + y1) * 0.5f
        val rawStartDistance = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat().coerceAtLeast(1f)
        adjustedStartDistance = max(rawStartDistance, minStartDistance)
        distanceBias = adjustedStartDistance - rawStartDistance

        val anchorChild = findAnchorChild(focalX, focalY) ?: return false
        val anchorPos = recyclerView.getChildAdapterPosition(anchorChild)
        if (anchorPos == RecyclerView.NO_POSITION) return false
        val w = anchorChild.width.coerceAtLeast(1).toFloat()
        val h = anchorChild.height.coerceAtLeast(1).toFloat()
        anchorPosition = anchorPos
        anchorU = (focalX - anchorChild.left) / w
        anchorV = (focalY - anchorChild.top) / h
        anchorBaseLeft = anchorChild.left.toFloat()
        anchorBaseTop = anchorChild.top.toFloat()
        anchorBaseWidth = w
        anchorBaseHeight = h

        val cap = maxColumns
        startSpan = lm.spanCount.coerceIn(1, cap)
        gestureStartSpan = startSpan
        baseSpan = startSpan
        gestureHadReflow = false
        settleRefreshNeeded = false
        settleResetToTop = false
        currentC = startSpan.toFloat()
        lastTickColumn = startSpan
        samples.clear()
        addSample(e.eventTime, currentC)
        lastEventTime = e.eventTime

        globalScale = 1f
        globalTx = 0f
        globalTy = 0f
        globalTransformActive = false
        resetAllChildTransforms()

        pinching = true
        recyclerView.stopScroll()
        recyclerView.parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    private fun updatePinch(e: MotionEvent) {
        if (!pinching || e.pointerCount < 2) return
        val dx = e.getX(0) - e.getX(1)
        val dy = e.getY(0) - e.getY(1)
        val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
        currentC = HxGridPinchMath.columns(
            startColumns = startSpan,
            adjustedStartDistance = adjustedStartDistance,
            distanceBias = distanceBias,
            fingerDistance = distance,
            maxColumns = maxColumns,
        )
        lastEventTime = e.eventTime
        addSample(e.eventTime, currentC)
        updateVisualForCurrentC()
    }

    private fun finishPinch(e: MotionEvent, canceled: Boolean) {
        if (!pinching) return
        pinching = false
        addSample(lastEventTime, currentC)
        if (pendingAction == PendingAction.REFLOW) {
            // Wait for the layout pass that commits the new column count, then settle from
            // the still-visible morph start state.
            deferredRelease = canceled
            return
        }
        startSettle(canceled)
    }

    private fun addSample(time: Long, c: Float) {
        if (samples.isNotEmpty() && samples.last().time == time) {
            samples.removeLast()
        }
        samples.addLast(Sample(time, c))
        while (samples.size > 2 && time - samples.first().time > 140L) {
            samples.removeFirst()
        }
    }

    private fun releaseVelocityColumnsPerSecond(): Float {
        if (samples.size < 2) return 0f
        val first = samples.first()
        val last = samples.last()
        val dt = (last.time - first.time) / 1000f
        if (dt <= 0.001f) return 0f
        return ((last.c - first.c) / dt).coerceIn(-80f, 80f)
    }

    // --- Continuous visual update --------------------------------------------------------

    private fun desiredBaseSpan(c: Float): Int {
        // The epsilon prevents sensor jitter at the start of a pinch from immediately
        // reflowing the grid while still keeping the mapping deterministic and reversible.
        return HxGridPinchMath.baseSpan(c, maxColumns)
    }

    private fun updateVisualForCurrentC() {
        if (pendingAction == PendingAction.REFLOW) return
        val wantedBase = desiredBaseSpan(currentC)
        if (wantedBase != baseSpan && pendingAction == PendingAction.NONE) {
            beginReflow(wantedBase)
            tickIfNeeded()
            return
        }
        if (morphActive && morphMode == MorphMode.REFLOW) {
            computeGlobalTransform()
            applyMorphFrame(morphProgress)
        } else if (!morphActive) {
            updateAnchorBaseRectFromAttached()
            computeGlobalTransform()
            globalTransformActive = true
            recyclerView.invalidate()
        }
        tickIfNeeded()
    }

    private fun tickIfNeeded() {
        val nearest = HxGridPinchMath.nearestSpan(currentC, maxColumns)
        if (nearest != lastTickColumn) {
            lastTickColumn = nearest
            recyclerView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun computeGlobalTransform() {
        if (anchorBaseWidth <= 0f || anchorBaseHeight <= 0f || currentC <= 0f) return
        globalScale = HxGridPinchMath.visualScale(baseSpan, currentC)
        globalTx = focalX - globalScale * (anchorBaseLeft + anchorU * anchorBaseWidth)
        globalTy = focalY - globalScale * (anchorBaseTop + anchorV * anchorBaseHeight)

        // The scroll axis can compensate freely, but the cross axis has no scroll offset.
        // Keep the scaled grid covering the viewport there so a left/right column anchor
        // can never expose blank space (especially when settling down to one column).
        val lm = gridManager
        if (lm != null) {
            val g = globalScale
            if (lm.orientation == RecyclerView.VERTICAL) {
                val start = recyclerView.paddingLeft.toFloat()
                val end = (recyclerView.width - recyclerView.paddingRight).toFloat()
                val boundA = start * (1f - g)
                val boundB = end * (1f - g)
                globalTx = globalTx.coerceIn(minOf(boundA, boundB), maxOf(boundA, boundB))
            } else {
                val start = recyclerView.paddingTop.toFloat()
                val end = (recyclerView.height - recyclerView.paddingBottom).toFloat()
                val boundA = start * (1f - g)
                val boundB = end * (1f - g)
                globalTy = globalTy.coerceIn(minOf(boundA, boundB), maxOf(boundA, boundB))
            }
        }
    }

    private fun updateAnchorBaseRectFromAttached() {
        if (anchorPosition == RecyclerView.NO_POSITION) return
        val vh = recyclerView.findViewHolderForAdapterPosition(anchorPosition)
        var child = vh?.itemView?.takeIf {
            it.parent === recyclerView && it.width > 0 && it.height > 0
        }
        if (child == null) {
            // The requested anchor can be scrolled out of the visible window near an edge.
            // Re-anchor to the nearest visible cell so the grid never jumps on stale bounds.
            val fallback = findAnchorChild(focalX, focalY) ?: return
            val fallbackPos = recyclerView.getChildAdapterPosition(fallback)
            if (fallbackPos == RecyclerView.NO_POSITION) return
            anchorPosition = fallbackPos
            val w = fallback.width.coerceAtLeast(1).toFloat()
            val h = fallback.height.coerceAtLeast(1).toFloat()
            anchorU = (focalX - fallback.left) / w
            anchorV = (focalY - fallback.top) / h
            child = fallback
        }
        anchorBaseLeft = child.left.toFloat()
        anchorBaseTop = child.top.toFloat()
        anchorBaseWidth = child.width.toFloat()
        anchorBaseHeight = child.height.toFloat()
    }

    private fun findAnchorChild(fx: Float, fy: Float): View? {
        val under = recyclerView.findChildViewUnder(fx, fy)
        if (under != null) {
            val pos = recyclerView.getChildAdapterPosition(under)
            if (pos != RecyclerView.NO_POSITION && host.isAnchorablePosition(pos)) return under
        }
        var best: View? = null
        var bestDistance = Float.MAX_VALUE
        for (i in 0 until recyclerView.childCount) {
            val child = recyclerView.getChildAt(i)
            val pos = recyclerView.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION || !host.isAnchorablePosition(pos)) continue
            val cx = (child.left + child.right) * 0.5f
            val cy = (child.top + child.bottom) * 0.5f
            val dx = cx - fx
            val dy = cy - fy
            val d = dx * dx + dy * dy
            if (d < bestDistance) {
                bestDistance = d
                best = child
            }
        }
        return best
    }

    // --- Column reflow -------------------------------------------------------------------

    private fun beginReflow(newBase: Int) {
        if (pendingAction != PendingAction.NONE) return
        val lm = gridManager ?: return
        val target = newBase.coerceIn(1, maxColumns)
        val snapshot = captureDisplayedRects()
        cancelAnimations()
        pendingAction = PendingAction.REFLOW
        pendingSnapshot = snapshot
        pendingSpan = target
        gestureHadReflow = true

        lm.spanCount = target
        scrollAnchorIntoBaseLayout(lm, target, forSettle = false)
        recyclerView.requestLayout()
    }

    private fun scrollAnchorIntoBaseLayout(lm: GridLayoutManager, targetSpan: Int, forSettle: Boolean) {
        if (forSettle && settleResetToTop) {
            lm.scrollToPositionWithOffset(0, 0)
            return
        }
        if (anchorPosition == RecyclerView.NO_POSITION) return
        val offset = anchorScrollOffset(lm, targetSpan, forSettle)
        lm.scrollToPositionWithOffset(anchorPosition, offset)
    }

    private fun anchorScrollOffset(lm: GridLayoutManager, targetSpan: Int, forSettle: Boolean): Int {
        val spans = targetSpan.coerceIn(1, maxColumns)
        val vertical = lm.orientation == RecyclerView.VERTICAL
        if (vertical) {
            val available = (recyclerView.width - recyclerView.paddingLeft - recyclerView.paddingRight)
                .coerceAtLeast(1).toFloat()
            val cell = available / spans
            val desiredTop = if (forSettle) {
                focalY - anchorV * cell
            } else {
                focalY - anchorV * cell
            }
            return (desiredTop - recyclerView.paddingTop).roundToInt()
        } else {
            val available = (recyclerView.height - recyclerView.paddingTop - recyclerView.paddingBottom)
                .coerceAtLeast(1).toFloat()
            val cell = available / spans
            val desiredLeft = focalX - anchorU * cell
            return (desiredLeft - recyclerView.paddingLeft).roundToInt()
        }
    }

    fun onRecyclerLayoutCompleted() {
        when (pendingAction) {
            PendingAction.REFLOW -> onReflowLayoutCompleted()
            PendingAction.SETTLE -> onSettleLayoutCompleted()
            PendingAction.NONE -> {
                if (pinching && !morphActive) {
                    updateAnchorBaseRectFromAttached()
                    computeGlobalTransform()
                    globalTransformActive = true
                }
            }
        }
    }

    private fun onReflowLayoutCompleted() {
        val snapshot = pendingSnapshot ?: captureDisplayedRects()
        val newSpan = pendingSpan
        pendingSnapshot = null
        pendingAction = PendingAction.NONE
        baseSpan = newSpan
        globalTransformActive = false

        updateAnchorBaseRectFromAttached()
        computeGlobalTransform()

        morphStartRects = snapshot
        morphMode = MorphMode.REFLOW
        morphActive = true
        morphProgress = 0f
        reflowStartNanos = System.nanoTime()
        applyMorphFrame(0f)
        Choreographer.getInstance().postFrameCallback(reflowCallback)

        val deferred = deferredRelease
        if (deferred != null) {
            deferredRelease = null
            startSettle(deferred)
            return
        }
        if (pinching) {
            val wanted = desiredBaseSpan(currentC)
            if (wanted != baseSpan && pendingAction == PendingAction.NONE) {
                beginReflow(wanted)
            }
        }
    }

    private fun finishReflowMorph() {
        if (!morphActive || morphMode != MorphMode.REFLOW) return
        morphActive = false
        morphMode = MorphMode.NONE
        morphStartRects = null
        morphProgress = 0f
        resetAllChildTransforms()
        updateAnchorBaseRectFromAttached()
        computeGlobalTransform()
        globalTransformActive = true
        recyclerView.invalidate()
    }

    // --- Release settle ------------------------------------------------------------------

    private fun startSettle(canceled: Boolean) {
        if (anchorPosition == RecyclerView.NO_POSITION) {
            resetToIdle()
            return
        }
        val lm = gridManager
        if (lm == null) {
            resetToIdle()
            return
        }
        val velocityC = if (canceled) 0f else releaseVelocityColumnsPerSecond()
        val cap = maxColumns
        val targetSpan = HxGridPinchMath.targetSpan(currentC, velocityC, cap)
        val sourceSpan = baseSpan
        settleTargetSpan = targetSpan
        settleLayoutChanged = targetSpan != sourceSpan
        settleResetToTop = targetSpan < gestureStartSpan
        settleRefreshNeeded = gestureHadReflow || targetSpan != gestureStartSpan || settleResetToTop
        val speed = abs(velocityC)
        val fast = speed > 1.6f
        settleStiffness = if (fast) 860f else 620f
        settleDamping = if (fast) 0.72f else 0.88f
        val direction = if ((targetSpan - currentC) * velocityC >= 0f) 1f else -1f
        settleInitialVelocity = (direction * speed * 0.42f).coerceIn(-5.5f, 5.5f)

        // Same column count: settle the canvas scale/translation directly. This avoids a
        // relayout and per-child loop entirely, which matters most at dense grids.
        if (targetSpan == baseSpan && globalTransformActive && !morphActive && !settleResetToTop) {
            cancelAnimations()
            pendingAction = PendingAction.NONE
            pendingSnapshot = null
            globalSettleActive = true
            globalSettleStartScale = globalScale
            globalSettleStartTx = globalTx
            globalSettleStartTy = globalTy
            morphProgress = 0f
            if (!com.harrix.gallery.helpers.HxMotion.animationsEnabled(recyclerView.context)) {
                finishSettle()
                return
            }
            startSettleSpring()
            return
        }

        val snapshot = captureDisplayedRects()
        cancelAnimations()
        pendingAction = PendingAction.SETTLE
        pendingSnapshot = snapshot
        pendingSpan = targetSpan

        lm.spanCount = targetSpan
        scrollAnchorIntoBaseLayout(lm, targetSpan, forSettle = true)
        recyclerView.requestLayout()
    }

    private fun onSettleLayoutCompleted() {
        val snapshot = pendingSnapshot ?: captureDisplayedRects()
        val target = pendingSpan
        pendingSnapshot = null
        pendingAction = PendingAction.NONE
        baseSpan = target
        globalScale = 1f
        globalTx = 0f
        globalTy = 0f
        globalTransformActive = false

        morphStartRects = snapshot
        morphMode = MorphMode.SETTLE
        morphActive = true
        morphProgress = 0f
        applyMorphFrame(0f)

        if (!com.harrix.gallery.helpers.HxMotion.animationsEnabled(recyclerView.context)) {
            finishSettle()
            return
        }
        startSettleSpring()
    }

    private fun startSettleSpring() {
        val spring = SpringAnimation(this, morphProgressProperty, 1f).apply {
            spring = SpringForce(1f)
                .setStiffness(settleStiffness)
                .setDampingRatio(settleDamping)
            if (settleInitialVelocity != 0f) {
                setStartVelocity(settleInitialVelocity)
            }
            addEndListener { _, canceled, _, _ ->
                if (!canceled) finishSettle()
            }
        }
        settleSpring = spring
        spring.start()
    }

    private fun applyGlobalSettleFrame(progress: Float) {
        if (!globalSettleActive) return
        morphProgress = progress
        globalScale = globalSettleStartScale + (1f - globalSettleStartScale) * progress
        globalTx = globalSettleStartTx * (1f - progress)
        globalTy = globalSettleStartTy * (1f - progress)
        recyclerView.invalidate()
    }

    private fun finishSettle() {
        if (globalSettleActive) {
            settleSpring = null
            globalSettleActive = false
            globalTransformActive = false
            globalScale = 1f
            globalTx = 0f
            globalTy = 0f
            morphProgress = 0f
            currentC = settleTargetSpan.toFloat()
            baseSpan = settleTargetSpan
            recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
            recyclerView.invalidate()
            notifySettleComplete(settleTargetSpan, settleRefreshNeeded)
            resetGestureFlags()
            clearGestureReferences()
            return
        }
        if (!morphActive || morphMode != MorphMode.SETTLE) return
        settleSpring = null
        globalSettleActive = false
        morphActive = false
        morphMode = MorphMode.NONE
        morphStartRects = null
        morphProgress = 0f
        resetAllChildTransforms()
        globalTransformActive = false
        globalScale = 1f
        globalTx = 0f
        globalTy = 0f
        baseSpan = settleTargetSpan
        currentC = settleTargetSpan.toFloat()
        recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
        recyclerView.invalidate()
        notifySettleComplete(settleTargetSpan, settleLayoutChanged || settleRefreshNeeded)
        resetGestureFlags()
        clearGestureReferences()
    }

    private fun resetGestureFlags() {
        gestureHadReflow = false
        settleRefreshNeeded = false
        settleResetToTop = false
        settleLayoutChanged = false
    }

    private fun finishTransientBeforeNewTouch() {
        if (pendingAction == PendingAction.REFLOW) {
            cancelAnimations()
            val target = pendingSpan.coerceIn(1, maxColumns)
            pendingAction = PendingAction.NONE
            pendingSnapshot = null
            deferredRelease = null
            morphActive = false
            morphMode = MorphMode.NONE
            morphStartRects = null
            resetAllChildTransforms()
            globalTransformActive = false
            globalScale = 1f
            globalTx = 0f
            globalTy = 0f
            baseSpan = target
            currentC = target.toFloat()
            settleTargetSpan = target
            globalManagerSpan(target)
            recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
            recyclerView.invalidate()
            notifySettleComplete(target, true)
            resetGestureFlags()
            clearGestureReferences()
            return
        }
        finishSettleImmediately()
    }

    private fun finishSettleImmediately() {
        val hasPendingSettle = pendingAction == PendingAction.SETTLE
        val hasSettleMorph = (morphActive && morphMode == MorphMode.SETTLE) || globalSettleActive
        if (settleSpring == null && !hasPendingSettle && !hasSettleMorph) return
        cancelAnimations()
        val target = when {
            hasPendingSettle -> pendingSpan
            settleTargetSpan != 0 -> settleTargetSpan
            else -> baseSpan
        }.coerceIn(1, maxColumns)
        val changed = settleLayoutChanged || settleRefreshNeeded || target != baseSpan
        pendingAction = PendingAction.NONE
        pendingSnapshot = null
        globalSettleActive = false
        morphActive = false
        morphMode = MorphMode.NONE
        morphStartRects = null
        morphProgress = 0f
        resetAllChildTransforms()
        globalTransformActive = false
        globalScale = 1f
        globalTx = 0f
        globalTy = 0f
        baseSpan = target
        currentC = target.toFloat()
        settleTargetSpan = target
        recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
        recyclerView.invalidate()
        notifySettleComplete(target, changed)
        resetGestureFlags()
        clearGestureReferences()
    }

    private fun notifySettleComplete(columnCount: Int, layoutChanged: Boolean) {
        if (recyclerView.isComputingLayout) {
            recyclerView.post { deliverSettleComplete(columnCount, layoutChanged) }
            return
        }
        deliverSettleComplete(columnCount, layoutChanged)
    }

    private fun deliverSettleComplete(columnCount: Int, layoutChanged: Boolean) {
        if (recyclerView.isComputingLayout) {
            recyclerView.post { deliverSettleComplete(columnCount, layoutChanged) }
            return
        }
        val lm = gridManager
        val first = lm?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val last = lm?.findLastVisibleItemPosition() ?: RecyclerView.NO_POSITION
        host.onSettleComplete(columnCount, first, last, layoutChanged)
    }

    private fun resetToIdle() {
        cancelAnimations()
        pendingAction = PendingAction.NONE
        pendingSnapshot = null
        globalSettleActive = false
        morphActive = false
        morphMode = MorphMode.NONE
        morphStartRects = null
        resetAllChildTransforms()
        globalTransformActive = false
        globalScale = 1f
        globalTx = 0f
        globalTy = 0f
        recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
        recyclerView.invalidate()
        resetGestureFlags()
        clearGestureReferences()
    }

    private fun cancelActiveImmediately(notifyHost: Boolean) {
        val wasActive = pinching || morphActive || globalSettleActive || globalTransformActive ||
            pendingAction != PendingAction.NONE || settleSpring != null
        if (!wasActive) return
        cancelAnimations()
        globalSettleActive = false
        val target = when {
            pendingAction != PendingAction.NONE -> pendingSpan
            settleTargetSpan != 0 -> settleTargetSpan
            else -> currentC.roundToInt()
        }.coerceIn(1, maxColumns)
        val changed = target != baseSpan || settleLayoutChanged || settleRefreshNeeded
        pendingAction = PendingAction.NONE
        pendingSnapshot = null
        morphActive = false
        morphMode = MorphMode.NONE
        morphStartRects = null
        deferredRelease = null
        resetAllChildTransforms()
        globalTransformActive = false
        globalScale = 1f
        globalTx = 0f
        globalTy = 0f
        baseSpan = target
        currentC = target.toFloat()
        globalManagerSpan(target)
        recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
        recyclerView.invalidate()
        resetGestureFlags()
        clearGestureReferences()
        if (notifyHost) notifySettleComplete(target, changed)
    }

    private fun globalManagerSpan(target: Int) {
        gridManager?.let { if (it.spanCount != target) it.spanCount = target }
    }

    private fun clearGestureReferences() {
        pinching = false
        deferredRelease = null
        samples.clear()
        anchorPosition = RecyclerView.NO_POSITION
    }

    // --- Morph transforms ----------------------------------------------------------------

    private fun captureDisplayedRects(): SparseArray<RectF> {
        val result = SparseArray<RectF>()
        for (i in 0 until recyclerView.childCount) {
            val child = recyclerView.getChildAt(i)
            val pos = recyclerView.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION) continue
            val rect = RectF()
            if (morphActive) {
                val centerX = (child.left + child.right) * 0.5f + child.translationX
                val centerY = (child.top + child.bottom) * 0.5f + child.translationY
                val halfW = child.width * child.scaleX * 0.5f
                val halfH = child.height * child.scaleY * 0.5f
                rect.set(centerX - halfW, centerY - halfH, centerX + halfW, centerY + halfH)
            } else if (globalTransformActive) {
                rect.left = child.left * globalScale + globalTx
                rect.top = child.top * globalScale + globalTy
                rect.right = child.right * globalScale + globalTx
                rect.bottom = child.bottom * globalScale + globalTy
            } else {
                rect.left = child.left.toFloat()
                rect.top = child.top.toFloat()
                rect.right = child.right.toFloat()
                rect.bottom = child.bottom.toFloat()
            }
            result.put(pos, rect)
        }
        return result
    }

    private fun applyMorphFrame(progress: Float) {
        if (!morphActive) return
        morphProgress = progress
        val starts = morphStartRects
        val clampedProgress = progress.coerceIn(0f, 1f)
        for (i in 0 until recyclerView.childCount) {
            val child = recyclerView.getChildAt(i)
            if (child.width <= 0 || child.height <= 0) continue
            val pos = recyclerView.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION) continue

            val baseLeft = child.left.toFloat()
            val baseTop = child.top.toFloat()
            val baseRight = child.right.toFloat()
            val baseBottom = child.bottom.toFloat()
            val targetLeft: Float
            val targetTop: Float
            val targetRight: Float
            val targetBottom: Float
            if (morphMode == MorphMode.REFLOW) {
                targetLeft = baseLeft * globalScale + globalTx
                targetTop = baseTop * globalScale + globalTy
                targetRight = baseRight * globalScale + globalTx
                targetBottom = baseBottom * globalScale + globalTy
            } else {
                targetLeft = baseLeft
                targetTop = baseTop
                targetRight = baseRight
                targetBottom = baseBottom
            }

            val start = starts?.get(pos)
            val visualLeft: Float
            val visualTop: Float
            val visualRight: Float
            val visualBottom: Float
            val alpha: Float
            if (start != null) {
                visualLeft = start.left + (targetLeft - start.left) * progress
                visualTop = start.top + (targetTop - start.top) * progress
                visualRight = start.right + (targetRight - start.right) * progress
                visualBottom = start.bottom + (targetBottom - start.bottom) * progress
                alpha = 1f
            } else {
                // Newly-visible cells ease in without a layout jump.
                val centerX = (targetLeft + targetRight) * 0.5f
                val centerY = (targetTop + targetBottom) * 0.5f
                val grow = 0.90f + 0.10f * clampedProgress
                val halfW = (targetRight - targetLeft) * 0.5f * grow
                val halfH = (targetBottom - targetTop) * 0.5f * grow
                visualLeft = centerX - halfW
                visualTop = centerY - halfH
                visualRight = centerX + halfW
                visualBottom = centerY + halfH
                alpha = clampedProgress
            }

            // Use the view's default center pivot so press-feedback scale animations keep
            // their normal origin after the pinch ends.
            child.scaleX = (visualRight - visualLeft) / child.width
            child.scaleY = (visualBottom - visualTop) / child.height
            child.translationX = (visualLeft + visualRight) * 0.5f - (baseLeft + baseRight) * 0.5f
            child.translationY = (visualTop + visualBottom) * 0.5f - (baseTop + baseBottom) * 0.5f
            child.alpha = alpha
        }
        recyclerView.invalidate()
    }

    private fun resetChildTransform(view: View) {
        view.scaleX = 1f
        view.scaleY = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.alpha = 1f
    }

    private fun resetAllChildTransforms() {
        for (i in 0 until recyclerView.childCount) {
            resetChildTransform(recyclerView.getChildAt(i))
        }
    }

    private fun cancelAnimations() {
        Choreographer.getInstance().removeFrameCallback(reflowCallback)
        settleSpring?.cancel()
        settleSpring = null
    }
}
