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
    private var mLastRawY = 0f
    private var mLastMoveTime = 0L
    private var mSmoothedVelocityY = 0f
    private var mIgnoreCloseDown = false
    private var mDragActive = false
    private var mSheetWasVisible = false
    private var mContentSheetDragging = false
    private var mExternalSwipeDragging = false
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

        fun onSwipeDown(): Boolean

        fun isDetailsSheetVisible(): Boolean = false

        /** A vertical drag on the viewer content while the info sheet is visible. */
        fun onDetailsSheetContentDragStart(): Boolean = false

        fun onDetailsSheetContentDrag(deltaY: Float) {}

        fun onDetailsSheetContentDragEnd(deltaY: Float, velocityY: Float, canceled: Boolean) {}

        /** An upward drag beginning on the viewer content while the info sheet is closed. */
        fun onDetailsSheetSwipeUpStart(): Boolean = false

        fun onDetailsSheetSwipeUpDrag(distanceUp: Float, velocityUp: Float) {}

        fun onDetailsSheetSwipeUpEnd(distanceUp: Float, velocityUp: Float, canceled: Boolean) {}

        fun rotateCurrentMediaOrientation() {}

        fun shareCurrentMedia() {}

        fun editCurrentMedia() {}

        fun deleteCurrentMedia() {}

        fun moveCurrentMedia() {}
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
        if (mContentSheetDragging) {
            listener?.onDetailsSheetContentDragEnd(0f, 0f, true)
        }
        if (mExternalSwipeDragging) {
            listener?.onDetailsSheetSwipeUpEnd(0f, 0f, true)
        }
        mSnapSpring?.cancel()
        mSnapSpring = null
        view?.animate()?.cancel()
        mDragActive = false
        mSheetWasVisible = false
        mContentSheetDragging = false
        mExternalSwipeDragging = false
        super.onDestroyView()
    }

    protected fun handleEvent(event: MotionEvent) {
        val ctx = context ?: return
        if (!isAdded || view == null) return
        val allowDownGesture = ctx.config.allowDownGesture
        val density = resources.displayMetrics.density
        val now = event.eventTime
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mTouchDownTime = System.currentTimeMillis()
                mTouchDownX = event.rawX
                mTouchDownY = event.rawY
                mLastRawY = event.rawY
                mLastMoveTime = now
                mSmoothedVelocityY = 0f
                mIgnoreCloseDown = false
                mDragActive = false
                mSheetWasVisible = listener?.isDetailsSheetVisible() == true
                mContentSheetDragging = false
                mExternalSwipeDragging = false
                mSnapSpring?.cancel()
                view?.animate()?.cancel()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mIgnoreCloseDown = true
                mDragActive = false
                if (mContentSheetDragging) {
                    mContentSheetDragging = false
                    listener?.onDetailsSheetContentDragEnd(
                        event.rawY - mTouchDownY,
                        currentVelocityY(now),
                        true
                    )
                }
                if (mExternalSwipeDragging) {
                    mExternalSwipeDragging = false
                    listener?.onDetailsSheetSwipeUpEnd(
                        mTouchDownY - event.rawY,
                        -currentVelocityY(now),
                        true
                    )
                }
                if (allowDownGesture) view?.let { snapBack(it, density, false) }
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - mTouchDownY
                val dx = event.rawX - mTouchDownX
                trackVelocity(event.rawY, now)

                if (mSheetWasVisible) {
                    if (mIgnoreCloseDown) return
                    if (!mContentSheetDragging) {
                        if (abs(dy) > 2f * density && abs(dy) > abs(dx) * 1.05f) {
                            if (listener?.onDetailsSheetContentDragStart() == true) {
                                mContentSheetDragging = true
                                mSnapSpring?.cancel()
                                view?.animate()?.cancel()
                            }
                        }
                    }
                    if (mContentSheetDragging) {
                        listener?.onDetailsSheetContentDrag(dy)
                    }
                    return
                }

                if (mExternalSwipeDragging) {
                    val distanceUp = (mTouchDownY - event.rawY).coerceAtLeast(0f)
                    listener?.onDetailsSheetSwipeUpDrag(distanceUp, -currentVelocityY(now))
                    return
                }

                // While closed, an upward drag that is predominantly vertical belongs to the
                // info sheet. It starts moving on the first few pixels instead of waiting for
                // an up-swipe to finish.
                if (!mIgnoreCloseDown &&
                    dy < -2f * density &&
                    abs(dy) > abs(dx) * 1.08f &&
                    listener?.onDetailsSheetSwipeUpStart() == true
                ) {
                    mExternalSwipeDragging = true
                    mDragActive = false
                    listener?.onDetailsSheetSwipeUpDrag(-dy, -currentVelocityY(now))
                    return
                }

                if (!allowDownGesture || mIgnoreCloseDown) return
                val target = view ?: return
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
                val canceled = event.actionMasked == MotionEvent.ACTION_CANCEL
                val target = view
                val dy = event.rawY - mTouchDownY
                val dx = event.rawX - mTouchDownX
                val velocityY = currentVelocityY(now)

                if (mContentSheetDragging) {
                    mContentSheetDragging = false
                    mSheetWasVisible = false
                    mIgnoreCloseDown = false
                    mDragActive = false
                    listener?.onDetailsSheetContentDragEnd(dy, velocityY, canceled)
                    return
                }

                if (mExternalSwipeDragging) {
                    mExternalSwipeDragging = false
                    mIgnoreCloseDown = false
                    mDragActive = false
                    listener?.onDetailsSheetSwipeUpEnd((mTouchDownY - event.rawY).coerceAtLeast(0f), -velocityY, canceled)
                    return
                }

                if (mSheetWasVisible) {
                    mSheetWasVisible = false
                    mIgnoreCloseDown = false
                    mDragActive = false
                    return
                }

                val wasDrag = mDragActive
                mDragActive = false
                val threshold = 72f * density

                val shouldClose = target != null &&
                        !canceled &&
                        allowDownGesture &&
                        !mIgnoreCloseDown &&
                        abs(dy) > abs(dx) &&
                        (if (wasDrag) dy > threshold else dy > threshold && System.currentTimeMillis() - mTouchDownTime < 320)
                if (target != null) {
                    if (shouldClose) {
                        closeWithDrag(target, density)
                    } else if (wasDrag || target.translationY != 0f || target.alpha != 1f || target.scaleX != 1f) {
                        snapBack(target, density, true)
                    }
                }
                mIgnoreCloseDown = false
            }
        }
    }

    private fun trackVelocity(rawY: Float, eventTime: Long) {
        val dt = eventTime - mLastMoveTime
        if (dt > 0L) {
            val instant = (rawY - mLastRawY) * 1000f / dt.toFloat()
            mSmoothedVelocityY = if (mSmoothedVelocityY == 0f) instant else {
                mSmoothedVelocityY * 0.65f + instant * 0.35f
            }
            mLastRawY = rawY
            mLastMoveTime = eventTime
        }
    }

    private fun currentVelocityY(now: Long): Float {
        if (now - mLastMoveTime > 120L) return 0f
        return mSmoothedVelocityY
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
