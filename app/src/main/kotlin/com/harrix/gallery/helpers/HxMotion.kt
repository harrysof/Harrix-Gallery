package com.harrix.gallery.helpers

import android.content.Context
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce

/**
 * Shared motion system for Atelier Noir.
 *
 * Only translation, scale, rotation and alpha are animated. Everything is gated on the
 * system animator / transition scales so "Remove animations" and reduced-motion users get
 * instant state changes.
 */
object HxMotion {
    const val FAST = 150L
    const val STANDARD = 200L
    const val SLOW = 240L

    const val SPRING_STIFFNESS = 480f
    const val SPRING_DAMPING = 0.82f

    const val PRESS_SCALE = 0.96f

    private fun animatorScale(context: Context): Float =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

    private fun transitionScale(context: Context): Float =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)

    /** Property animations (press, checkmarks, bars) should only run when enabled. */
    fun animationsEnabled(context: Context): Boolean =
        animatorScale(context) > 0f && android.animation.ValueAnimator.areAnimatorsEnabled()

    /** Activity and shared-element transitions additionally respect the transition scale. */
    fun transitionsEnabled(context: Context): Boolean =
        animationsEnabled(context) && transitionScale(context) > 0f

    fun spring(finalPosition: Float): SpringForce = SpringForce(finalPosition)
        .setStiffness(SPRING_STIFFNESS)
        .setDampingRatio(SPRING_DAMPING)

    /** A small, soft press-in / press-out scale for tappable surfaces. */
    fun press(view: View, pressed: Boolean) {
        val target = if (pressed) PRESS_SCALE else 1f
        if (!animationsEnabled(view.context)) {
            view.animate().cancel()
            view.scaleX = target
            view.scaleY = target
            return
        }
        view.animate()
            .scaleX(target)
            .scaleY(target)
            .setDuration(if (pressed) FAST else STANDARD)
            .setInterpolator(if (pressed) DecelerateInterpolator() else OvershootInterpolator(0.9f))
            .start()
    }

    /** Springy pop used for checkmarks and small status badges. */
    fun popIn(view: View) {
        if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
        if (!animationsEnabled(view.context)) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.animate().cancel()
        view.alpha = 0f
        view.scaleX = 0.6f
        view.scaleY = 0.6f
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(STANDARD)
            .setInterpolator(OvershootInterpolator(1.4f))
            .start()
    }

    /** Fade a view in/out together with a small translation, returning immediately if disabled. */
    fun reveal(view: View, visible: Boolean, translationY: Float = 0f, duration: Long = STANDARD) {
        view.animate().cancel()
        val animate = animationsEnabled(view.context) && view.isAttachedToWindow
        if (visible) {
            if (!animate) {
                view.visibility = View.VISIBLE
                view.alpha = 1f
                view.translationY = 0f
                return
            }
            if (view.visibility != View.VISIBLE) {
                view.visibility = View.VISIBLE
                view.alpha = 0f
                view.translationY = translationY
            }
            view.animate().alpha(1f).translationY(0f).setDuration(duration)
                .setInterpolator(DecelerateInterpolator()).start()
        } else {
            if (view.visibility != View.VISIBLE) return
            if (!animate) {
                view.visibility = View.GONE
                view.alpha = 1f
                view.translationY = 0f
                return
            }
            view.animate().alpha(0f).translationY(translationY).setDuration(duration)
                .withEndAction {
                    if (view.visibility == View.VISIBLE && view.alpha == 0f) {
                        view.visibility = View.GONE
                        view.alpha = 1f
                        view.translationY = 0f
                    }
                }
                .start()
        }
    }

    fun springAnimateTo(view: View, property: DynamicAnimation.ViewProperty, target: Float): SpringAnimation {
        if (!animationsEnabled(view.context)) {
            when (property) {
                DynamicAnimation.TRANSLATION_X -> view.translationX = target
                DynamicAnimation.TRANSLATION_Y -> view.translationY = target
                DynamicAnimation.SCALE_X -> view.scaleX = target
                DynamicAnimation.SCALE_Y -> view.scaleY = target
                DynamicAnimation.ALPHA -> view.alpha = target
                else -> property.setValue(view, target)
            }
        }
        return SpringAnimation(view, property, target).apply {
            spring = spring(target)
            if (animationsEnabled(view.context)) {
                start()
            }
        }
    }
}
