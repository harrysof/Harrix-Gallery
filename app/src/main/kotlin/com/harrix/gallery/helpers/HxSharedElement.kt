package com.harrix.gallery.helpers

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.Rotate
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.signature.ObjectKey

/**
 * Carries the tapped grid thumbnail across the activity boundary so the viewer can open
 * with the cached image already on screen while Glide decodes the full-resolution bitmap.
 * Only an in-memory reference is kept (no bitmap copies), and only for the viewer launch
 * that immediately follows the tap.
 */
object HxSharedElement {
    data class Snapshot(
        val drawable: Drawable,
        val bounds: Rect,
        val cornerRadius: Float,
        val path: String,
        val capturedAt: Long,
    )

    private var pending: Snapshot? = null

    /** Shared Glide options so the preload and the viewer hit the same cache entry. */
    fun viewerRequestOptions(key: ObjectKey, rotationDegrees: Int = 0): RequestOptions {
        val options = RequestOptions()
            .signature(key)
            .format(DecodeFormat.PREFER_ARGB_8888)
            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
            .fitCenter()
        return if (rotationDegrees != 0) {
            options.transform(Rotate(rotationDegrees)).diskCacheStrategy(DiskCacheStrategy.NONE)
        } else {
            options
        }
    }

    fun capture(imageView: ImageView, path: String, cornerRadiusPx: Float) {
        if (imageView.width <= 0 || imageView.height <= 0) return
        val drawable = imageView.drawable ?: return
        val copy = try {
            drawable.constantState?.newDrawable(imageView.resources)?.mutate() ?: drawable
        } catch (_: Exception) {
            drawable
        }
        val location = IntArray(2)
        imageView.getLocationOnScreen(location)
        val bounds = Rect(location[0], location[1], location[0] + imageView.width, location[1] + imageView.height)
        pending = Snapshot(copy, bounds, cornerRadiusPx, path, SystemClock.uptimeMillis())
    }

    fun takeFor(path: String, maxAgeMs: Long = 6000L): Snapshot? {
        val snapshot = pending ?: return null
        pending = null
        if (snapshot.path != path) return null
        if (SystemClock.uptimeMillis() - snapshot.capturedAt > maxAgeMs) return null
        return snapshot
    }

    fun clear() {
        pending = null
    }

    /** Warms the exact cache entry PhotoFragment will request while the shared element animates. */
    fun preload(context: Context, path: String, key: ObjectKey, targetWidth: Int, targetHeight: Int) {
        try {
            Glide.with(context.applicationContext)
                .asDrawable()
                .load(path)
                .apply(viewerRequestOptions(key, 0).priority(Priority.IMMEDIATE))
                .preload(targetWidth.coerceAtLeast(1), targetHeight.coerceAtLeast(1))
        } catch (_: Exception) {
        }
    }
}
