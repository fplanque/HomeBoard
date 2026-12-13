package com.evofactory.homeboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.isSpecified
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

private val SurfaceBase = Color(0xFF2B2A2F)
private val FocusedDarkText = Color(0xFF1C1B1F)

/** Preset text size scales for TV viewing distance. */
enum class FontScalePreset(val key: String, val label: String, val scale: Float) {
    Small("small", "Small", 0.88f),
    Default("default", "Default", 1.00f),
    Large("large", "Large", 1.12f),
    ExtraLarge("xlarge", "Extra Large", 1.24f);

    companion object {
        fun fromKey(key: String?): FontScalePreset = entries.find { it.key == key } ?: Default
    }
}

/** Preset text colors tuned for dark-room TV contrast and focus inversion. */
enum class FontColorPreset(val key: String, val label: String, val color: Color) {
    SoftGray("gray", "Soft Gray", Color(0xFFC4C1C6)),
    White("white", "White", Color(0xFFF2EFF5)),
    Warm("warm", "Warm", Color(0xFFE8DCC4)),
    Amber("amber", "Amber", Color(0xFFE6B46A)),
    Blue("blue", "Blue", Color(0xFFA8C7FA)),
    Green("green", "Green", Color(0xFF9CD6B4));

    companion object {
        fun fromKey(key: String?): FontColorPreset = entries.find { it.key == key } ?: SoftGray
    }
}

/**
 * The launcher's colors, dimmed for a dark room. The library's components read these too, so
 * screens use the scheme rather than their own colors:
 * - surfaceVariant: panels, dialogs and inactive buttons
 * - onSurface: text, and the fill of the item the remote is on
 * - onSurfaceVariant: secondary text and the text of inactive buttons
 * - border: the outline of the item the remote is on
 */
fun appColorScheme(fontColor: FontColorPreset = FontColorPreset.SoftGray): ColorScheme {
    val primaryText = fontColor.color
    val secondaryText = if (fontColor == FontColorPreset.SoftGray) {
        Color(0xFF9A979D)
    } else {
        lerp(SurfaceBase, primaryText, 0.74f)
    }
    return darkColorScheme(
        surfaceVariant = SurfaceBase,
        onBackground = primaryText,
        onSurface = primaryText,
        onSurfaceVariant = secondaryText,
        inverseSurface = primaryText,
        inverseOnSurface = FocusedDarkText,
    )
}

val AppColorScheme: ColorScheme = appColorScheme()

private fun TextStyle.scaled(factor: Float): TextStyle {
    if (factor == 1f) return this
    return copy(
        fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight,
    )
}

/** Scales every Material typography style uniformly by [scale]. */
fun appTypography(scale: Float = 1f): Typography {
    val base = Typography()
    if (scale == 1f) return base
    return Typography(
        displayLarge = base.displayLarge.scaled(scale),
        displayMedium = base.displayMedium.scaled(scale),
        displaySmall = base.displaySmall.scaled(scale),
        headlineLarge = base.headlineLarge.scaled(scale),
        headlineMedium = base.headlineMedium.scaled(scale),
        headlineSmall = base.headlineSmall.scaled(scale),
        titleLarge = base.titleLarge.scaled(scale),
        titleMedium = base.titleMedium.scaled(scale),
        titleSmall = base.titleSmall.scaled(scale),
        bodyLarge = base.bodyLarge.scaled(scale),
        bodyMedium = base.bodyMedium.scaled(scale),
        bodySmall = base.bodySmall.scaled(scale),
        labelLarge = base.labelLarge.scaled(scale),
        labelMedium = base.labelMedium.scaled(scale),
        labelSmall = base.labelSmall.scaled(scale),
    )
}

@Composable
fun HomeBoardTheme(
    fontScale: FontScalePreset = FontScalePreset.Default,
    fontColor: FontColorPreset = FontColorPreset.SoftGray,
    content: @Composable () -> Unit,
) {
    val colors = remember(fontColor) { appColorScheme(fontColor) }
    val typography = remember(fontScale) { appTypography(fontScale.scale) }
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface, content = content)
    }
}

/** A step above surfaceVariant: menus over panels, buttons on dialogs, the card gone into */
val RaisedSurface = Color(0xFF3D3C42)

/** A step above RaisedSurface: buttons on a raised card */
val HigherSurface = Color(0xFF504E55)

/** A switch that's on: its track, the blue of the remote's blue button, and its knob */
val SwitchOn = Color(0xFF5A8FD9)
val SwitchKnob = Color(0xFFEDEBF0)

/** A step below onSurfaceVariant: figures that are only there if you look for them */
val FaintText = Color(0xFF6E6C72)
