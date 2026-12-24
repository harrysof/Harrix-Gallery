package com.harrix.gallery.views

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.viewpager.widget.ViewPager
import org.fossify.commons.views.MyViewPager

/**
 * A ViewPager that snaps to its target page as soon as a new touch begins while the
 * previous page settle animation is still running. This lets the new page receive taps
 * (and double taps) immediately instead of being blocked until the settle completes.
 */
class HarrixViewPager : MyViewPager {

    private var scrollState = SCROLL_STATE_IDLE

    private val scrollToItemMethod by lazy {
        try {
            ViewPager::class.java.getDeclaredMethod(
                "scrollToItem",
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }
        } catch (ignored: Exception) {
            null
        }
    }

    init {
        addOnPageChangeListener(object : SimpleOnPageChangeListener() {
            override fun onPageScrollStateChanged(state: Int) {
                scrollState = state
            }
        })
    }

    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet) : super(context, attrs)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN &&
            scrollState == SCROLL_STATE_SETTLING &&
            !isFakeDragging
        ) {
            // Finish the pending settle immediately at the already-selected target
            // page so this touch is not swallowed by the pager's drag interception.
            try {
                scrollToItemMethod?.invoke(this, currentItem, false, 0, false)
                scrollState = SCROLL_STATE_IDLE
            } catch (ignored: Exception) {
            }
        }
        return super.onInterceptTouchEvent(ev)
    }
}
