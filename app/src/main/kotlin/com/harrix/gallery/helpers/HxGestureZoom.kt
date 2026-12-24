package com.harrix.gallery.helpers

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.PathInterpolator
import com.alexvasilkov.gestures.GestureController
import com.alexvasilkov.gestures.MathUtils
import java.util.WeakHashMap

/**
 * Drives double-tap zoom for the gesture-view based previews (and video frames) with a
 * frame-synced ValueAnimator. The bundled gesture library uses a 300 ms, 10 ms-stepped
 * scroller with a slow accelerate-decelerate curve and only reacts on the second finger
 * up, which makes double-tap zoom feel sluggish compared to modern gallery apps.
 */
object HxGestureZoom {
    private const val DURATION = 170L
    private val interpolator = PathInterpolator(0.18f, 1f, 0.32f, 1f)
    private val running = WeakHashMap<GestureController, ValueAnimator>()

    fun cancel(controller: GestureController) {
        running.remove(controller)?.cancel()
    }

    fun animateDoubleTap(
        controller: GestureController,
        focusX: Float,
        focusY: Float,
        onEnd: (() -> Unit)? = null
    ) {
        running.remove(controller)?.cancel()

        val start = controller.state.copy()
        val end = controller.stateController.toggleMinMaxZoom(start, focusX, focusY)
        if (start == end) {
            onEnd?.invoke()
            return
        }

        // Cancel any fling/bounds animation without losing the current visual state.
        controller.resetState()
        controller.state.set(start)
        controller.updateState()

        // Keep the tapped point anchored while interpolating towards the target state.
        val pivot = floatArrayOf(focusX, focusY)
        MathUtils.computeNewPosition(pivot, start, end)
        val endPivotX = pivot[0]
        val endPivotY = pivot[1]

        var canceled = false
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION
            interpolator = HxGestureZoom.interpolator
            addUpdateListener { animation ->
                val factor = animation.animatedValue as Float
                MathUtils.interpolate(
                    controller.state,
                    start,
                    focusX,
                    focusY,
                    end,
                    endPivotX,
                    endPivotY,
                    factor
                )
                controller.updateState()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (running[controller] === animation) {
                        running.remove(controller)
                    }
                    if (!canceled) {
                        controller.state.set(end)
                        controller.updateState()
                        onEnd?.invoke()
                    }
                }
            })
        }
        running[controller] = animator
        animator.start()
    }
}
