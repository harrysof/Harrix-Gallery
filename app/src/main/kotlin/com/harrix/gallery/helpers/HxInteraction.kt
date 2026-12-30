package com.harrix.gallery.helpers

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.applyColorFilter
import com.harrix.gallery.R

/**
 * A single lightweight item-touch listener that gives grid cells a subtle press-in scale.
 * It never consumes events and never touches binding code, so scrolling stays untouched.
 */
fun RecyclerView.installPressFeedback(useSpring: Boolean = false) {
    val pressedScale = 0.97f
    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    var pressedChild: View? = null
    var downX = 0f
    var downY = 0f
    var springX: SpringAnimation? = null
    var springY: SpringAnimation? = null

    fun cancelSprings() {
        springX?.cancel()
        springY?.cancel()
        springX = null
        springY = null
    }

    fun springScaleTo(child: View, target: Float) {
        if (!HxMotion.animationsEnabled(child.context)) {
            cancelSprings()
            child.scaleX = target
            child.scaleY = target
            return
        }
        cancelSprings()
        springX = SpringAnimation(child, DynamicAnimation.SCALE_X, target).apply {
            spring = HxMotion.spring(target)
            start()
        }
        springY = SpringAnimation(child, DynamicAnimation.SCALE_Y, target).apply {
            spring = HxMotion.spring(target)
            start()
        }
    }

    // Pinch gestures take over cell transforms; drop any pressed-cell spring immediately so
    // one cell cannot keep a different scale while the grid is scaling.
    setTag(R.id.press_feedback_cancel_tag, Runnable {
        pressedChild?.let { child ->
            child.animate().cancel()
            cancelSprings()
            child.scaleX = 1f
            child.scaleY = 1f
        }
        pressedChild = null
    })

    fun release(animate: Boolean = true) {
        val child = pressedChild ?: return
        pressedChild = null
        if (!animate || !HxMotion.animationsEnabled(child.context)) {
            child.animate().cancel()
            cancelSprings()
            child.scaleX = 1f
            child.scaleY = 1f
            return
        }
        if (useSpring) {
            springScaleTo(child, 1f)
        } else {
            child.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(HxMotion.STANDARD)
                .setInterpolator(OvershootInterpolator(0.9f))
                .start()
        }
    }

    addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
        override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val child = rv.findChildViewUnder(e.x, e.y)
                    pressedChild?.takeIf { it !== child }?.let { previous ->
                        previous.animate().cancel()
                        previous.scaleX = 1f
                        previous.scaleY = 1f
                    }
                    cancelSprings()
                    pressedChild = child
                    downX = e.x
                    downY = e.y
                    if (child != null && HxMotion.animationsEnabled(rv.context)) {
                        if (useSpring) {
                            springScaleTo(child, pressedScale)
                        } else {
                            child.animate().cancel()
                            child.animate()
                                .scaleX(pressedScale)
                                .scaleY(pressedScale)
                                .setDuration(HxMotion.FAST)
                                .start()
                        }
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        release()
                    }
                }

                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
            }
            return false
        }

        override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                release()
            }
        }

        override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            if (disallowIntercept) release()
        }
    })
}

fun RecyclerView.cancelPressFeedback() {
    (getTag(R.id.press_feedback_cancel_tag) as? Runnable)?.run()
}

/**
 * Shows/hides a selection check with a one-shot pop. Only runs when visibility actually
 * flips, never on plain re-binds or recycling, and is skipped when animations are off.
 */
fun View.setSelectionCheckVisible(visible: Boolean) {
    val currentlyVisible = this.visibility == View.VISIBLE
    if (visible == currentlyVisible) return
    animate().cancel()
    if (!visible) {
        this.visibility = View.GONE
        alpha = 1f
        scaleX = 1f
        scaleY = 1f
        return
    }

    this.visibility = View.VISIBLE
    if (HxMotion.animationsEnabled(context) && isAttachedToWindow) {
        alpha = 0f
        scaleX = 0.6f
        scaleY = 0.6f
        post {
            if (this.visibility == View.VISIBLE) {
                animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(HxMotion.STANDARD)
                    .setInterpolator(OvershootInterpolator(1.5f))
                    .start()
            }
        }
    } else {
        alpha = 1f
        scaleX = 1f
        scaleY = 1f
    }
}

@SuppressLint("ClickableViewAccessibility")
fun View.applyPressScale() {
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> HxMotion.press(view, true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> HxMotion.press(view, false)
        }
        false
    }
}

/**
 * Swaps an outline icon for its filled counterpart with a compact scale/alpha crossfade.
 * Used on selection/favorite/visibility toggles outside the grid's bind path.
 */
fun ImageView.swapIcon(resId: Int, tintColor: Int? = null) {
    val tag = getTag(R.id.hx_icon_res_tag)
    if (tag == resId) {
        if (tintColor != null) applyColorFilter(tintColor)
        return
    }
    setTag(R.id.hx_icon_res_tag, resId)
    if (tag == null) {
        setImageResource(resId)
        tintColor?.let { applyColorFilter(it) }
        return
    }
    animate().cancel()
    setImageResource(resId)
    tintColor?.let { applyColorFilter(it) }
    if (!HxMotion.animationsEnabled(context)) {
        alpha = 1f
        scaleX = 1f
        scaleY = 1f
        return
    }
    alpha = 0f
    scaleX = 0.82f
    scaleY = 0.82f
    animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(180)
        .setInterpolator(OvershootInterpolator(1.1f))
        .start()
}
