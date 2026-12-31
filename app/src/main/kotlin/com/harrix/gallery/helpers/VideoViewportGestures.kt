package com.harrix.gallery.helpers

import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Routes pinch-to-zoom and single-finger panning (only while zoomed past crop-fill)
 * to a [VideoViewport]. Returns true when the event was consumed by a viewport gesture.
 */
class VideoViewportGestures(
    context: Context,
    private val viewport: VideoViewport,
) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var lastX = 0f
    private var lastY = 0f
    private var panning = false
    private var hadMultiTouch = false
    private var scaleInProgress = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scaleInProgress = true
                panning = false
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                viewport.zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                scaleInProgress = false
                viewport.settleAfterPinch()
            }
        }
    )

    fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                hadMultiTouch = false
                panning = false
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                hadMultiTouch = true
                panning = false
            }
        }

        if (event.pointerCount > 1 || scaleDetector.isInProgress || scaleInProgress) {
            hadMultiTouch = true
            return true
        }

        if (hadMultiTouch) {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> hadMultiTouch = false
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (viewport.isZoomedIn() && event.pointerCount == 1) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (!panning && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        panning = true
                    }
                    if (panning) {
                        viewport.panBy(dx, dy)
                        lastX = event.x
                        lastY = event.y
                        return true
                    }
                }
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasPanning = panning
                panning = false
                return wasPanning
            }
        }
        return panning
    }

    fun cancel() {
        panning = false
        hadMultiTouch = false
        scaleInProgress = false
    }
}
