package com.harrix.gallery.views

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.views.MyRecyclerView

/**
 * RecyclerView host for the custom grid pinch controller.
 *
 * Between column changes the whole grid is scaled/translated on the canvas, so even a dense
 * 20-column grid needs no child property writes or layout passes per frame. During the short
 * column-morph transitions the controller applies per-child transforms instead.
 */
open class HxRecyclerView : MyRecyclerView {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs)

    private var pinchController: HxGridPinchController? = null

    init {
        // The parent still clips to the viewport; keeping RecyclerView from applying a
        // second padding clip means the draw-time pinch matrix can expand or compress the
        // content without clipping at a transformed padding rectangle.
        clipToPadding = false
    }

    fun setupGridPinch(host: HxGridPinchController.Host): HxGridPinchController {
        pinchController?.detach()
        return HxGridPinchController(this, host).also {
            pinchController = it
            addOnItemTouchListener(it)
        }
    }

    internal fun getPinchController(): HxGridPinchController? = pinchController

    override fun dispatchDraw(canvas: Canvas) {
        val transform = pinchController?.drawTransform()
        if (transform != null) {
            val save = canvas.save()
            canvas.translate(transform.translateX, transform.translateY)
            canvas.scale(transform.scale, transform.scale)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(save)
        } else {
            super.dispatchDraw(canvas)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        pinchController?.onRecyclerLayoutCompleted()
    }

    override fun setAdapter(adapter: RecyclerView.Adapter<*>?) {
        pinchController?.onAdapterChanging()
        super.setAdapter(adapter)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pinchController?.onAttached()
    }

    override fun onDetachedFromWindow() {
        pinchController?.onDetached()
        super.onDetachedFromWindow()
    }
}
