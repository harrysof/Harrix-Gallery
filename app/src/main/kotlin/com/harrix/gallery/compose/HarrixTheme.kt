package com.harrix.gallery.compose

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.harrix.gallery.R
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

val ManropeFamily = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

@Immutable
data class HarrixColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val border: Color,
    val isDark: Boolean,
) {
    val searchFill: Color get() = surface.copy(alpha = 0.85f)
    val selectionFill: Color get() = surface.copy(alpha = 0.92f)
    val actionFill: Color get() = surface.copy(alpha = 0.88f)
}

private val DefaultHarrixColors = HarrixColors(
    background = Color(0xFF0B0B0E),
    surface = Color(0xFF17171B),
    surfaceHigh = Color(0xFF1F1F24),
    text = Color(0xFFF5F5F7),
    textMuted = Color(0xB3F5F5F7),
    accent = Color(0xFF6C8CFF),
    onAccent = Color(0xFF0B0B0E),
    border = Color(0x1AFFFFFF),
    isDark = true,
)

val LocalHarrixColors = staticCompositionLocalOf { DefaultHarrixColors }

fun resolveHarrixColors(context: Context): HarrixColors {
    val background = context.getProperBackgroundColor()
    val text = context.getProperTextColor()
    val accent = context.getProperPrimaryColor()
    val isDark = ColorUtils.calculateLuminance(background) < 0.5
    val surface = ColorUtils.blendARGB(background, text, if (isDark) 0.06f else 0.05f)
    val surfaceHigh = ColorUtils.blendARGB(background, text, if (isDark) 0.11f else 0.09f)
    // A blend of background and text keeps the 1dp hairline visible on both dark and light themes.
    val border = ColorUtils.blendARGB(background, text, if (isDark) 0.14f else 0.18f)
    return HarrixColors(
        background = Color(background),
        surface = Color(surface),
        surfaceHigh = Color(surfaceHigh),
        text = Color(text),
        textMuted = Color(text).copy(alpha = 0.70f),
        accent = Color(accent),
        onAccent = Color(accent.getContrastColor()),
        border = Color(border),
        isDark = isDark,
    )
}

@Composable
fun HarrixTheme(
    colors: HarrixColors,
    content: @Composable () -> Unit,
) {
    val scheme = if (colors.isDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            secondary = colors.accent,
            onSecondary = colors.onAccent,
            tertiary = colors.accent,
            onTertiary = colors.onAccent,
            background = colors.background,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceHigh,
            onSurfaceVariant = colors.textMuted,
            surfaceContainerLowest = colors.background,
            surfaceContainerLow = colors.surface,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceHigh,
            surfaceContainerHighest = colors.surfaceHigh,
            inverseSurface = colors.text,
            inverseOnSurface = colors.background,
            outline = colors.border,
            outlineVariant = colors.border,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            secondary = colors.accent,
            onSecondary = colors.onAccent,
            tertiary = colors.accent,
            onTertiary = colors.onAccent,
            background = colors.background,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceHigh,
            onSurfaceVariant = colors.textMuted,
            surfaceContainerLowest = colors.background,
            surfaceContainerLow = colors.surface,
            surfaceContainer = colors.surface,
            surfaceContainerHigh = colors.surfaceHigh,
            surfaceContainerHighest = colors.surfaceHigh,
            inverseSurface = colors.text,
            inverseOnSurface = colors.background,
            outline = colors.border,
            outlineVariant = colors.border,
        )
    }

    val base = Typography()
    val typography = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = ManropeFamily),
        displayMedium = base.displayMedium.copy(fontFamily = ManropeFamily),
        displaySmall = base.displaySmall.copy(fontFamily = ManropeFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = ManropeFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = ManropeFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = ManropeFamily),
        titleLarge = base.titleLarge.copy(fontFamily = ManropeFamily, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = ManropeFamily, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontFamily = ManropeFamily, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontFamily = ManropeFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = ManropeFamily),
        bodySmall = base.bodySmall.copy(fontFamily = ManropeFamily),
        labelLarge = base.labelLarge.copy(fontFamily = ManropeFamily, fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontFamily = ManropeFamily, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.copy(fontFamily = ManropeFamily, fontWeight = FontWeight.Medium),
    )

    val shapes = Shapes(
        extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        small = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
    )

    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        CompositionLocalProvider(LocalHarrixColors provides colors, content = content)
    }
}
