package com.harrix.gallery.views

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Bottom details panel container that allows dragging the panel down from anywhere on
 * the panel (including clickable children), without stealing normal taps or clicks.
 */
@SuppressLint("ClickableViewAccessibility")
class SwipeDismissSheetLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onDrag: ((Float) -> Unit)? = null
    var onRestore: (() -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val dismissThreshold = 56f * resources.displayMetrics.density

    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var intercepting = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTouch(ev)
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && isDownwardDrag(ev)) {
                    dragging = true
                    intercepting = true
                    if (isAttachedToWindow) {
                        onDrag?.invoke((ev.rawY - downY).coerceAtLeast(0f))
                    }
                    return true
                }
                if (dragging) {
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (intercepting || dragging) {
                    finishDrag(ev)
                    return true
                }
                clearTrackedState()
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTouch(event)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && isDownwardDrag(event)) {
                    dragging = true
                }
                if (dragging && isAttachedToWindow) {
                    onDrag?.invoke((event.rawY - downY).coerceAtLeast(0f))
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                finishDrag(event)
                return true
            }
        }
        return dragging
    }

    override fun onDetachedFromWindow() {
        clearTrackedState()
        super.onDetachedFromWindow()
    }

    private fun resetTouch(event: MotionEvent) {
        downX = event.rawX
        downY = event.rawY
        dragging = false
        intercepting = false
    }

    private fun clearTrackedState() {
        dragging = false
        intercepting = false
    }

    private fun isDownwardDrag(event: MotionEvent): Boolean {
        val dy = event.rawY - downY
        val dx = event.rawX - downX
        return dy > touchSlop && dy > abs(dx)
    }

    private fun finishDrag(event: MotionEvent) {
        val wasDragging = dragging || intercepting
        val dy = event.rawY - downY
        clearTrackedState()
        if (!wasDragging || !isAttachedToWindow) {
            return
        }
        if (event.actionMasked == MotionEvent.ACTION_UP && dy > dismissThreshold) {
            onDismiss?.invoke()
        } else {
            onRestore?.invoke()
        }
    }
}
