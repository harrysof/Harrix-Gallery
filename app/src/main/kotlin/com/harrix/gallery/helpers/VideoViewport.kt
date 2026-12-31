package com.harrix.gallery.helpers

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.view.TextureView
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Handles aspect-fit layout and the crop-to-fill / pinch-to-fit viewport for a TextureView.
 *
 * The transform is applied through the TextureView's regular View scale/translation
 * properties. Drawing a TextureView through a parent canvas matrix (as GestureFrameLayout
 * does) prevents its SurfaceTexture from rendering on some devices.
 */
class VideoViewport(
    private val container: FrameLayout,
    private val texture: TextureView,
) {
    var baseFillZoom = 1f
        private set
    var zoom = 1f
        private set
    var maxZoom = 3f
        private set
    var isReady = false
        private set

    private var videoWidth = 0
    private var videoHeight = 0
    private var fitWidth = 0
    private var fitHeight = 0
    private var tx = 0f
    private var ty = 0f
    private var animator: ValueAnimator? = null

    private val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
            relayout()
        }
    }

    init {
        container.addOnLayoutChangeListener(layoutListener)
    }

    fun release() {
        container.removeOnLayoutChangeListener(layoutListener)
        animator?.cancel()
        animator = null
    }

    fun setVideoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (width == videoWidth && height == videoHeight) return
        videoWidth = width
        videoHeight = height
        relayout()
    }

    private fun relayout() {
        val cw = container.width
        val ch = container.height
        if (cw <= 0 || ch <= 0 || videoWidth <= 0 || videoHeight <= 0) return

        val wasReady = isReady
        val wasAtFit = wasReady && zoom <= minZoom() + 0.01f

        val fit = min(cw.toFloat() / videoWidth, ch.toFloat() / videoHeight)
        val newWidth = max(1, (videoWidth * fit).roundToInt())
        val newHeight = max(1, (videoHeight * fit).roundToInt())
        if (newWidth != fitWidth || newHeight != fitHeight) {
            fitWidth = newWidth
            fitHeight = newHeight
            val lp = texture.layoutParams as? FrameLayout.LayoutParams
                ?: FrameLayout.LayoutParams(newWidth, newHeight, Gravity.CENTER)
            lp.width = newWidth
            lp.height = newHeight
            lp.gravity = Gravity.CENTER
            texture.layoutParams = lp
        }

        baseFillZoom = max(cw.toFloat() / fitWidth, ch.toFloat() / fitHeight).coerceAtLeast(1f)
        maxZoom = max(3f, baseFillZoom * 2.5f)

        animator?.cancel()
        animator = null
        zoom = when {
            !wasReady -> baseFillZoom
            wasAtFit -> minZoom()
            else -> baseFillZoom
        }
        tx = 0f
        ty = 0f
        applyTransform()
        isReady = true
    }

    fun minZoom(): Float = 1f

    fun isAtBaseZoom(): Boolean = zoom <= baseFillZoom + 0.01f

    fun isZoomedIn(): Boolean = zoom > baseFillZoom + 0.01f

    fun isAtFit(): Boolean = zoom <= 1.01f

    fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        if (!isReady) return
        animator?.cancel()
        animator = null
        val oldZoom = zoom
        val newZoom = (oldZoom * factor).coerceIn(minZoom(), maxZoom)
        if (abs(newZoom - oldZoom) < 0.0001f) return

        val cx = container.width / 2f
        val cy = container.height / 2f
        val dx = focusX - cx
        val dy = focusY - cy
        val ratio = newZoom / oldZoom
        tx = dx - (dx - tx) * ratio
        ty = dy - (dy - ty) * ratio
        zoom = newZoom
        clampTranslation()
        applyTransform()
    }

    fun panBy(dx: Float, dy: Float) {
        if (!isReady) return
        animator?.cancel()
        animator = null
        tx += dx
        ty += dy
        clampTranslation()
        applyTransform()
    }

    /** Snaps to fit or crop-fill when the pinch ends close to either anchor. */
    fun settleAfterPinch() {
        if (!isReady) return
        when {
            zoom < 1.08f -> animateTo(1f)
            abs(zoom - baseFillZoom) < max(0.1f, baseFillZoom * 0.05f) -> animateTo(baseFillZoom)
            else -> {
                clampTranslation()
                applyTransform()
            }
        }
    }

    fun toggleFitFill() {
        if (!isReady) return
        if (isAtFit()) animateTo(baseFillZoom) else animateTo(1f)
    }

    fun resetToBase() {
        if (!isReady) return
        animateTo(baseFillZoom)
    }

    private fun animateTo(targetZoom: Float) {
        animator?.cancel()
        val startZoom = zoom
        val startX = tx
        val startY = ty
        if (abs(startZoom - targetZoom) < 0.001f && abs(startX) < 0.5f && abs(startY) < 0.5f) {
            zoom = targetZoom
            tx = 0f
            ty = 0f
            applyTransform()
            return
        }
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180L
            interpolator = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
            addUpdateListener { animation ->
                val f = animation.animatedValue as Float
                zoom = startZoom + (targetZoom - startZoom) * f
                tx = startX * (1f - f)
                ty = startY * (1f - f)
                applyTransform()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator === animation) {
                        animator = null
                        zoom = targetZoom
                        tx = 0f
                        ty = 0f
                        applyTransform()
                    }
                }
            })
        }
        animator = anim
        anim.start()
    }

    private fun clampTranslation() {
        val cw = container.width.toFloat()
        val ch = container.height.toFloat()
        val maxX = max(0f, (fitWidth * zoom - cw) / 2f)
        val maxY = max(0f, (fitHeight * zoom - ch) / 2f)
        tx = tx.coerceIn(-maxX, maxX)
        ty = ty.coerceIn(-maxY, maxY)
    }

    private fun applyTransform() {
        texture.scaleX = zoom
        texture.scaleY = zoom
        texture.translationX = tx
        texture.translationY = ty
    }
}
