package com.harrix.gallery.fragments

import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.fragment.app.Fragment
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.extensions.isPathOnOTG
import com.harrix.gallery.extensions.config
import com.harrix.gallery.helpers.HxMotion
import com.harrix.gallery.models.Medium
import kotlin.math.abs

abstract class ViewPagerFragment : Fragment() {
    var listener: FragmentListener? = null

    private var mTouchDownTime = 0L
    private var mTouchDownX = 0f
    private var mTouchDownY = 0f
    private var mIgnoreCloseDown = false
    private var mDragActive = false
    private var mSheetWasVisible = false
    private var mSheetDragActive = false
    private var mSnapSpring: SpringAnimation? = null

    abstract fun fullscreenToggled(isFullscreen: Boolean)

    interface FragmentListener {
        fun fragmentClicked()

        fun videoEnded(): Boolean

        fun goToPrevItem()

        fun goToNextItem()

        fun launchViewVideoIntent(path: String)

        fun isSlideShowActive(): Boolean

        fun isFullScreen(): Boolean

        fun onSwipeUp()

        fun onSwipeDown(): Boolean

        fun isDetailsSheetVisible(): Boolean = false

        fun onDetailsSheetDrag(dy: Float) {}

        fun onDetailsSheetCancel() {}
    }

    fun getPathToLoad(medium: Medium): String {
        val context = context ?: return medium.path
        return if (context.isPathOnOTG(medium.path)) {
            medium.path.getOTGPublicPath(context)
        } else {
            medium.path
        }
    }

    override fun onDestroyView() {
        mSnapSpring?.cancel()
        mSnapSpring = null
        view?.animate()?.cancel()
        mDragActive = false
        mSheetDragActive = false
        mSheetWasVisible = false
        super.onDestroyView()
    }

    protected fun handleEvent(event: MotionEvent) {
        val ctx = context ?: return
        if (!isAdded || view == null) return
        val allowDownGesture = ctx.config.allowDownGesture
        val density = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mTouchDownTime = System.currentTimeMillis()
                mTouchDownX = event.rawX
                mTouchDownY = event.rawY
                mIgnoreCloseDown = false
                mDragActive = false
                mSheetWasVisible = listener?.isDetailsSheetVisible() == true
                mSheetDragActive = false
                mSnapSpring?.cancel()
                view?.animate()?.cancel()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mIgnoreCloseDown = true
                mDragActive = false
                if (mSheetDragActive) {
                    mSheetDragActive = false
                    listener?.onDetailsSheetCancel()
                }
                if (allowDownGesture) view?.let { snapBack(it, density, false) }
            }

            MotionEvent.ACTION_MOVE -> {
                if (mSheetWasVisible) {
                    val target = view
                    val dy = event.rawY - mTouchDownY
                    val dx = event.rawX - mTouchDownX
                    if (!mSheetDragActive && !mIgnoreCloseDown) {
                        val slop = 6f * density
                        if (dy > slop && abs(dy) > abs(dx)) {
                            mSheetDragActive = true
                            target?.animate()?.cancel()
                        }
                    }
                    if (mSheetDragActive) {
                        listener?.onDetailsSheetDrag(dy.coerceAtLeast(0f))
                    }
                    return
                }

                if (!allowDownGesture || mIgnoreCloseDown) return
                val target = view ?: return
                val dy = event.rawY - mTouchDownY
                val dx = event.rawX - mTouchDownX
                if (!mDragActive) {
                    val slop = 9f * density
                    if (dy > slop && abs(dy) > abs(dx) * 1.25f) {
                        mDragActive = true
                        target.animate().cancel()
                    }
                }
                if (mDragActive) {
                    val progress = (dy / target.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    target.translationY = dy.coerceAtLeast(0f)
                    val scale = 1f - 0.07f * progress
                    target.scaleX = scale
                    target.scaleY = scale
                    target.alpha = 1f - 0.4f * progress
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val target = view
                val dy = event.rawY - mTouchDownY
                val dx = event.rawX - mTouchDownX
                val duration = System.currentTimeMillis() - mTouchDownTime

                if (mSheetWasVisible) {
                    val verticalDown = abs(dy) > abs(dx) && dy > 0f
                    val shouldDismissSheet = event.actionMasked == MotionEvent.ACTION_UP &&
                            verticalDown &&
                            (mSheetDragActive || dy > 56f * density)
                    if (shouldDismissSheet) {
                        val handled = listener?.onSwipeDown() == true
                        if (!handled && mSheetDragActive) {
                            listener?.onDetailsSheetCancel()
                        }
                    } else if (mSheetDragActive) {
                        listener?.onDetailsSheetCancel()
                    }
                    mSheetWasVisible = false
                    mSheetDragActive = false
                    mIgnoreCloseDown = false
                    mDragActive = false
                    return
                }

                val wasDrag = mDragActive
                mDragActive = false
                val threshold = 72f * density

                val isUpSwipe = event.actionMasked == MotionEvent.ACTION_UP &&
                        !mIgnoreCloseDown &&
                        abs(dy) > abs(dx) * 1.25f &&
                        dy < -threshold
                if (isUpSwipe) {
                    if (target != null) snapBack(target, density, false)
                    mIgnoreCloseDown = false
                    listener?.onSwipeUp()
                    return
                }

                val shouldClose = target != null &&
                        event.actionMasked == MotionEvent.ACTION_UP &&
                        allowDownGesture &&
                        !mIgnoreCloseDown &&
                        abs(dy) > abs(dx) &&
                        (if (wasDrag) dy > threshold else dy > threshold && duration < 320)
                if (target != null) {
                    if (shouldClose) {
                        val handledBySheet = listener?.onSwipeDown() == true
                        if (handledBySheet) {
                            snapBack(target, density, true)
                        } else {
                            closeWithDrag(target, density)
                        }
                    } else if (allowDownGesture && abs(dy) > abs(dx) && dy > threshold && listener?.onSwipeDown() == true) {
                        snapBack(target, density, true)
                    } else if (wasDrag || target.translationY != 0f || target.alpha != 1f || target.scaleX != 1f) {
                        snapBack(target, density, true)
                    }
                }
                mIgnoreCloseDown = false
            }
        }
    }

    private fun snapBack(target: View, density: Float, animate: Boolean) {
        mSnapSpring?.cancel()
        if (!animate || !HxMotion.animationsEnabled(target.context)) {
            target.animate().cancel()
            target.translationY = 0f
            target.scaleX = 1f
            target.scaleY = 1f
            target.alpha = 1f
            return
        }
        val spring = HxMotion.springAnimateTo(target, DynamicAnimation.TRANSLATION_Y, 0f)
        mSnapSpring = spring
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(HxMotion.STANDARD)
            .setInterpolator(android.view.animation.OvershootInterpolator(0.6f))
            .start()
    }

    private fun closeWithDrag(target: View, density: Float) {
        val activity = activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        if (!HxMotion.animationsEnabled(target.context)) {
            activity.finish()
            return
        }
        target.animate()
            .translationY(target.height + 96f * density)
            .alpha(0f)
            .scaleX(target.scaleX * 0.94f)
            .scaleY(target.scaleY * 0.94f)
            .setDuration(HxMotion.SLOW)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .withEndAction {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    activity.finish()
                }
            }
            .start()
    }
}
