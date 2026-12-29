package com.harrix.gallery.views

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import kotlin.math.abs
import kotlin.math.min

/**
 * SubsamplingScaleImageView with an immediate, highly responsive double-tap zoom.
 *
 * The upstream view starts its 200 ms double-tap animation only after the second finger
 * is lifted and locks touches while that non-interruptible animation runs. This subclass
 * recognizes the double tap on the second ACTION_DOWN, completes the internal gesture
 * bookkeeping immediately, and starts a shorter interruptible ease-out zoom.
 */
@SuppressLint("ClickableViewAccessibility")
class HarrixSubsamplingScaleImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SubsamplingScaleImageView(context, attrs) {

    /**
     * Fit scale of the currently loaded image. Updated by the viewer whenever dimensions,
     * rotation or the user's zoom power change.
     */
    var baseScale: Float = 1f

    var interactionEnabled: Boolean = true

    fun isAtBaseScale(): Boolean {
        val base = baseScale.takeIf { it > 0f } ?: return true
        return abs(scale - base) <= maxOf(0.001f, base * 0.01f)
    }

    private var immediateDoubleTapAtDown = false
    private var swallowUntilUp = false

    private val doubleTapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                immediateDoubleTapAtDown = true
                return true
            }
        }
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactionEnabled) {
            return false
        }

        val action = event.actionMasked
        doubleTapDetector.onTouchEvent(event)

        if (swallowUntilUp) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                swallowUntilUp = false
            }
            return true
        }

        if (action == MotionEvent.ACTION_DOWN && immediateDoubleTapAtDown) {
            immediateDoubleTapAtDown = false
            val tapX = event.x
            val tapY = event.y

            // Let the built-in detector see the second tap so its single-tap timeout is
            // cancelled, then finish that tap with a synthetic UP so the state is clean.
            super.onTouchEvent(event)
            val syntheticUp = MotionEvent.obtain(event)
            syntheticUp.action = MotionEvent.ACTION_UP
            super.onTouchEvent(syntheticUp)
            syntheticUp.recycle()

            swallowUntilUp = true
            startFastDoubleTapZoom(tapX, tapY)
            return true
        }

        return super.onTouchEvent(event)
    }

    private fun startFastDoubleTapZoom(tapX: Float, tapY: Float) {
        if (width <= 0 || height <= 0) {
            return
        }
        val maxZoom = min(maxScale, doubleTapZoomScale)
        val zoomIn = scale <= maxZoom * 0.9f || isZoomedOut()
        val targetScale = if (zoomIn) maxZoom else baseScale
        val center = viewToSourceCoord(PointF(tapX, tapY)) ?: return

        // Overwrites the library's default 200 ms non-interruptible animation.
        AnimationBuilder(center, targetScale).apply {
            duration = 170L
            easing = 1 // EASE_OUT_QUAD
            interruptible = true
            start()
        }
    }
}
