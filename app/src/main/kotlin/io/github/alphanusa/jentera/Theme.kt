package io.github.alphanusa.jentera

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// Design tokens from Penpot, file "Jentara — UI": sets mode/light, mode/dark, and jentara/type.
// Change a value there first, then here.

class Palette(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val border: Color,
    val inverse: Color,
    val glass: Color,
    val aurora: Color,
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textInverse: Color,
    val brand: Color,
    val brandHover: Color,
    val brandOn: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
) {
    val brandSubtle = subtle(brand)

    /** The *.subtle tokens: the color itself at 10 % on light and 14 % on dark. */
    fun subtle(color: Color) = color.copy(alpha = if (dark) 0x24 / 255f else 0x1A / 255f)
}

private val light = Palette(
    dark = false,
    bg = Color(0xFFF2F7F8),
    surface = Color(0xFFFFFFFF),
    border = Color(0xFFC9D6D9),
    inverse = Color(0xFF0F2226),
    glass = Color(0xB8FFFFFF),
    aurora = Color(0xFF96D9E1),
    text = Color(0xFF0F2226),
    textSecondary = Color(0xFF4A5E63),
    textMuted = Color(0xFF56696E),
    textInverse = Color(0xFFE4EFF1),
    brand = Color(0xFF206B77),
    brandHover = Color(0xFF185760),
    brandOn = Color(0xFFFFFFFF),
    success = Color(0xFF1A7F4B),
    warning = Color(0xFF9A5B00),
    danger = Color(0xFFB42318),
    info = Color(0xFF2F5FB3),
)

private val dark = Palette(
    dark = true,
    bg = Color(0xFF0A1418),
    surface = Color(0xFF16272C),
    border = Color(0xFF2C3E43),
    inverse = Color(0xFFE4EFF1),
    glass = Color(0xB8102228),
    aurora = Color(0xFF10404A),
    text = Color(0xFFE4EFF1),
    textSecondary = Color(0xFFA6BABF),
    textMuted = Color(0xFF97ADB2),
    textInverse = Color(0xFF0F2226),
    brand = Color(0xFF3FB6C4),
    brandHover = Color(0xFF5CC6D2),
    brandOn = Color(0xFF062A30),
    success = Color(0xFF4ACB8A),
    warning = Color(0xFFF2B544),
    danger = Color(0xFFF97066),
    info = Color(0xFF7FA8F5),
)

private fun family(file: Int, vararg weights: FontWeight) = FontFamily(
    weights.map { Font(file, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) },
)

private val sans = family(R.font.plus_jakarta_sans, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)
private val mono = family(R.font.kode_mono, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)

private fun style(family: FontFamily, size: Int, weight: FontWeight, line: Double, spacing: Double = 0.0) =
    TextStyle(fontFamily = family, fontSize = size.sp, fontWeight = weight, lineHeight = line.em, letterSpacing = spacing.sp)

object Type {
    val headingXl = style(sans, 24, FontWeight.SemiBold, 1.3, -0.25)
    val headingL = style(sans, 20, FontWeight.SemiBold, 1.35)
    val body = style(sans, 14, FontWeight.Normal, 1.5)
    val bodyMedium = style(sans, 14, FontWeight.Medium, 1.5)
    val caption = style(sans, 12, FontWeight.Normal, 1.4)
    val label = style(sans, 12, FontWeight.SemiBold, 1.4)
    val monoCaption = style(mono, 12, FontWeight.Normal, 1.4)
    val monoCode = style(mono, 13, FontWeight.Normal, 1.6)
    val monoData = style(mono, 14, FontWeight.Normal, 1.5)
    val monoMetric = style(mono, 24, FontWeight.Medium, 1.2)
}

private val LocalPalette = staticCompositionLocalOf { dark }
val palette: Palette @Composable get() = LocalPalette.current

@Composable
fun JenteraTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (darkTheme) dark else light
    val scheme = (if (darkTheme) darkColorScheme() else lightColorScheme()).copy(
        primary = p.brand,
        onPrimary = p.brandOn,
        background = p.bg,
        onBackground = p.text,
        surface = p.surface,
        onSurface = p.text,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerHigh = p.surface,
        outline = p.border,
        error = p.danger,
    )
    MaterialTheme(scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalContentColor provides p.text,
            LocalTextStyle provides Type.body,
            LocalTextSelectionColors provides TextSelectionColors(p.brand, p.brandSubtle),
            content = content,
        )
    }
}
