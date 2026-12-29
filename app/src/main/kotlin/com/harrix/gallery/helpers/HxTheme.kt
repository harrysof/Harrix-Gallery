package com.harrix.gallery.helpers

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import androidx.core.graphics.ColorUtils
import com.google.android.material.appbar.MaterialToolbar
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import kotlin.math.roundToInt

/**
 * XML-view companion to Compose's HarrixColors. Every screen derives its surfaces, hairlines
 * and accents from the user's active theme so custom colors, dynamic color and light themes
 * stay consistent across the app.
 */
data class HxPalette(
    val background: Int,
    val surface: Int,
    val surfaceHigh: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val onAccent: Int,
    val border: Int,
    val isDark: Boolean,
) {
    fun fill(color: Int, alpha: Float): Int =
        ColorUtils.setAlphaComponent(color, (alpha.coerceIn(0f, 1f) * 255f).roundToInt())

    fun surfaceFill(alpha: Float = 0.92f): Int = fill(surface, alpha)

    fun surfaceHighFill(alpha: Float = 0.92f): Int = fill(surfaceHigh, alpha)
}

fun Context.hxPalette(): HxPalette {
    val background = getProperBackgroundColor()
    val text = getProperTextColor()
    val accent = getProperPrimaryColor()
    val isDark = ColorUtils.calculateLuminance(background) < 0.5
    val surface = ColorUtils.blendARGB(background, text, if (isDark) 0.06f else 0.05f)
    val surfaceHigh = ColorUtils.blendARGB(background, text, if (isDark) 0.11f else 0.09f)
    val border = ColorUtils.blendARGB(background, text, if (isDark) 0.14f else 0.18f)
    return HxPalette(
        background = background,
        surface = surface,
        surfaceHigh = surfaceHigh,
        text = text,
        muted = ColorUtils.setAlphaComponent(text, 0xB3),
        accent = accent,
        onAccent = accent.getContrastColor(),
        border = border,
        isDark = isDark,
    )
}

fun Context.hxDp(value: Float): Float = value * resources.displayMetrics.density

fun Context.hxDpInt(value: Float): Int = hxDp(value).roundToInt().coerceAtLeast(1)

fun HxPalette.roundedDrawable(
    fillColor: Int,
    cornerRadiusPx: Float,
    strokeColor: Int? = null,
    strokeWidthPx: Float = 0f,
    topOnly: Boolean = false,
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    if (topOnly) {
        cornerRadii = floatArrayOf(
            cornerRadiusPx, cornerRadiusPx,
            cornerRadiusPx, cornerRadiusPx,
            0f, 0f,
            0f, 0f,
        )
    } else {
        cornerRadius = cornerRadiusPx
    }
    setColor(fillColor)
    if (strokeColor != null && strokeWidthPx > 0f) {
        setStroke(strokeWidthPx.roundToInt().coerceAtLeast(1), strokeColor)
    }
}

fun Context.hxPanelDrawable(
    fillAlpha: Float = 0.92f,
    radiusDp: Float = 24f,
    border: Boolean = true,
    topOnly: Boolean = false,
): GradientDrawable {
    val palette = hxPalette()
    return palette.roundedDrawable(
        fillColor = palette.surfaceFill(fillAlpha),
        cornerRadiusPx = hxDp(radiusDp),
        strokeColor = if (border) palette.border else null,
        strokeWidthPx = if (border) hxDp(1f) else 0f,
        topOnly = topOnly,
    )
}

fun View.applyHxSurface(
    fillAlpha: Float = 0.92f,
    radiusDp: Float = 24f,
    border: Boolean = true,
    topOnly: Boolean = false,
) {
    background = context.hxPanelDrawable(fillAlpha, radiusDp, border, topOnly)
    clipToOutline = true
}

fun View.applyHxPill(fillAlpha: Float = 0.92f, border: Boolean = true) {
    applyHxSurface(fillAlpha = fillAlpha, radiusDp = 999f, border = border)
}

/** Editor panels stay dark studio surfaces while the accent follows the user's theme. */
fun HxPalette.editorChipDrawable(
    selected: Boolean,
    density: Float,
    radiusDp: Float = 999f,
): GradientDrawable {
    val radiusPx = radiusDp * density
    return if (selected) {
        roundedDrawable(fillColor = accent, cornerRadiusPx = radiusPx)
    } else {
        roundedDrawable(
            fillColor = 0xEB1F1F24.toInt(),
            cornerRadiusPx = radiusPx,
            strokeColor = 0x33FFFFFF,
            strokeWidthPx = density,
        )
    }
}

fun HxPalette.rippleDrawable(
    fillAlpha: Float = 0.88f,
    radiusDp: Float = 999f,
    oval: Boolean = false,
    bordered: Boolean = true,
    density: Float = 1f,
): RippleDrawable {
    val radiusPx = radiusDp * density
    val content = roundedDrawable(
        fillColor = surfaceFill(fillAlpha),
        cornerRadiusPx = radiusPx,
        strokeColor = if (bordered) border else null,
        strokeWidthPx = if (bordered) density else 0f,
    ).apply {
        if (oval) shape = GradientDrawable.OVAL
    }
    val mask = GradientDrawable().apply {
        shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
        if (!oval) cornerRadius = radiusPx
        setColor(Color.WHITE)
    }
    return RippleDrawable(ColorStateList.valueOf(fill(text, 0.14f)), content, mask)
}

fun Context.applyHxScreenChrome(root: View, appBar: View?, toolbar: MaterialToolbar) {
    val palette = hxPalette()
    root.setBackgroundColor(palette.background)
    appBar?.setBackgroundColor(palette.background)
    toolbar.setBackgroundColor(palette.background)
    toolbar.setTitleTextColor(palette.text)
    toolbar.setSubtitleTextColor(palette.text)
    toolbar.setNavigationIconTint(palette.text)
    toolbar.navigationIcon?.mutate()?.setTint(palette.text)
    toolbar.overflowIcon?.mutate()?.setTint(palette.text)
}
