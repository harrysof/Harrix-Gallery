package com.harrix.gallery.helpers

import android.content.Context
import android.content.res.ColorStateList
import com.harrix.gallery.databinding.BottomVideoTimeHolderBinding

/**
 * Applies the shared floating-pill treatment to the video control dock. Used by both the
 * gesture player activity and the in-viewer video fragment so controls never drift apart.
 */
fun BottomVideoTimeHolderBinding.applyHxVideoChrome(context: Context) {
    val palette = context.hxPalette()
    val density = context.resources.displayMetrics.density

    videoTimeDock.background = palette.roundedDrawable(
        fillColor = palette.surfaceFill(0.92f),
        cornerRadiusPx = 28f * density,
        strokeColor = palette.border,
        strokeWidthPx = density,
    )
    videoTimeDock.clipToOutline = true

    videoTogglePlayPause.background = palette.rippleDrawable(
        fillAlpha = 0.88f,
        oval = true,
        density = density,
    )
    videoPrevFile.background = palette.rippleDrawable(
        fillAlpha = 0.70f,
        oval = true,
        bordered = false,
        density = density,
    )
    videoNextFile.background = palette.rippleDrawable(
        fillAlpha = 0.70f,
        oval = true,
        bordered = false,
        density = density,
    )
    videoPlaybackSpeed.background = palette.rippleDrawable(
        fillAlpha = 0.88f,
        density = density,
    )
    videoToggleMute.background = palette.rippleDrawable(
        fillAlpha = 0.88f,
        density = density,
    )

    val tint = ColorStateList.valueOf(palette.text)
    listOf(
        videoTogglePlayPause,
        videoPrevFile,
        videoNextFile,
        videoToggleMute,
    ).forEach { image ->
        image.imageTintList = tint
        image.background?.let { /* keep the themed ripple background */ }
    }
    videoPlaybackSpeed.setTextColor(palette.text)
    videoPlaybackSpeed.compoundDrawableTintList = tint
    videoCurrTime.setTextColor(palette.text)
    videoDuration.setTextColor(palette.text)

    val accent = ColorStateList.valueOf(palette.accent)
    val track = ColorStateList.valueOf(palette.fill(palette.text, 0.22f))
    videoSeekbar.progressTintList = accent
    videoSeekbar.thumbTintList = accent
    videoSeekbar.progressBackgroundTintList = track
}
