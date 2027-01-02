package io.github.uni404x64.synthkit404.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.uni404x64.synthkit404.data.UiState

/** A theme preset from the v8 WebUI: rain, accent and background. */
data class ThemePreset(val id: String, val label: String, val rain: Color, val accent: Color, val bg: Color)

val PRESETS = listOf(
    ThemePreset("midnight", "Midnight", hex("#00ff41"), hex("#00e7ff"), hex("#000000")),
    ThemePreset("matrix", "Matrix", hex("#00ff41"), hex("#00ff90"), hex("#000a00")),
    ThemePreset("ember", "Ember", hex("#ff6600"), hex("#ff9944"), hex("#0a0500")),
    ThemePreset("vaporwave", "Vaporwave", hex("#ff00ff"), hex("#ff69b4"), hex("#0a0015")),
    ThemePreset("ocean", "Ocean", hex("#0088ff"), hex("#44bbff"), hex("#000a14")),
    ThemePreset("mono", "Mono", hex("#888888"), hex("#cccccc"), hex("#0f0f0f")),
    ThemePreset("bloodmoon", "Blood Moon", hex("#ff0033"), hex("#ff4466"), hex("#0a0008")),
    ThemePreset("sonnet", "Sonnet", hex("#00ffaa"), hex("#ffd700"), hex("#000d0f")),
    ThemePreset("opus", "Opus", hex("#ff6b1a"), hex("#e8a040"), hex("#08050a")),
)

/** Every color the UI draws with. Built from UiState on each change. */
@Immutable
data class Palette(
    val light: Boolean,
    val bg: Color,
    val rain: Color,
    val accent: Color,
    val panelBase: Color,
    val panelAlpha: Float,
    val border: Color,
    val borderActive: Color,
    val surface: Color,
    val surface2: Color,
    val input: Color,
    val purple: Color,
    val green: Color,
    val red: Color,
    val yellow: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    /** Theme geometry (Customize → Shape and glow). null radius = each component's own. */
    val cornerRadius: Dp? = null,
    val borderWidth: Dp = 1.dp,
    val insetBlur: Dp = 0.dp,
    val insetSpread: Dp = 0.dp,
    val insetColor: Color = Color.Black,
    val glowRadius: Dp = 0.dp,
    val glowColor: Color = Color.Transparent,
) {
    val glass: Color get() = panelBase.copy(alpha = panelAlpha)
}

val LocalPalette = staticCompositionLocalOf { buildPalette(UiState()) }

fun hex(s: String): Color {
    val h = s.trim().removePrefix("#")
    val v = when (h.length) {
        3 -> h.map { "$it$it" }.joinToString("")
        6, 8 -> h
        else -> "000000"
    }
    val n = v.toLongOrNull(16) ?: 0L
    return if (v.length == 8) Color(n.toInt()) else Color((0xFF000000L or n).toInt())
}

fun hexOrNull(s: String?): Color? {
    val h = s?.trim()?.removePrefix("#") ?: return null
    if (h.length !in listOf(3, 6, 8) || h.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
    return hex(h)
}

fun Color.toHex(): String {
    val r = (red * 255).toInt(); val g = (green * 255).toInt(); val b = (blue * 255).toInt()
    return "#%02x%02x%02x".format(r, g, b)
}

fun buildPalette(ui: UiState): Palette {
    val preset = PRESETS.firstOrNull { it.id == ui.themeId } ?: PRESETS.first()
    val custom = ui.customTheme?.takeIf { ui.themeId == "custom" }
    val rain = custom?.let { hexOrNull(it.rain) } ?: preset.rain
    val accent = custom?.let { hexOrNull(it.accent) } ?: preset.accent
    val bgTheme = custom?.let { hexOrNull(it.bg) } ?: preset.bg
    val c = ui.customColors
    fun o(key: String, def: Color) = hexOrNull(c[key]) ?: def
    val alpha = ui.panelOpacity.coerceIn(0, 100) / 100f
    fun Color.at(op: Int?) = if (op == null) this else copy(alpha = op.coerceIn(0, 100) / 100f)
    return (if (!ui.light) {
        Palette(
            light = false,
            bg = bgTheme,
            rain = rain,
            accent = accent,
            panelBase = o("panel", hex("#080a12")),
            panelAlpha = alpha,
            border = o("border", accent.copy(alpha = 0.14f)),
            borderActive = accent.copy(alpha = 0.40f),
            surface = o("surface", hex("#0e101c")),
            surface2 = hex("#141828"),
            input = o("input", hex("#0a0c16")),
            purple = hex("#4100ff"),
            green = hex("#3ddc84"),
            red = hex("#ff4757"),
            yellow = hex("#ffc107"),
            text = o("text", hex("#e4e4ee")),
            text2 = o("text2", hex("#9aa0b8")),
            text3 = hex("#8088a3"),   // hints, Stop icon: ~5:1 on the dark panel (was #4a4e68, ~2.4:1)
        )
    } else {
        // Flashbang: light surfaces, no glow. Accent darkened for contrast.
        val deep = Color(accent.red * 0.55f, accent.green * 0.55f, accent.blue * 0.55f)
        Palette(
            light = true,
            bg = hex("#eef1f6"),
            rain = rain.copy(alpha = 0.5f),
            accent = deep,
            panelBase = o("panel", hex("#ffffff")),
            panelAlpha = alpha,
            border = o("border", hex("#d5dae6")),
            borderActive = deep.copy(alpha = 0.6f),
            surface = o("surface", hex("#ffffff")),
            surface2 = hex("#f3f5fa"),
            input = o("input", hex("#f6f7fb")),
            purple = hex("#4100ff"),
            green = hex("#1e9e57"),
            red = hex("#d62839"),
            yellow = hex("#b07d00"),
            text = o("text", hex("#151826")),
            text2 = o("text2", hex("#4a5068")),
            text3 = hex("#6b7088"),   // ~4.9:1 on white (was #8b90a8, ~3.3:1)
        )
    }).let { pal ->
        pal.copy(
            surface = pal.surface.at(ui.surfaceOpacity),
            input = pal.input.at(ui.inputsOpacity),
            border = pal.border.at(ui.bordersOpacity),
            cornerRadius = ui.cornerRadius?.coerceIn(0, 24)?.dp,
            borderWidth = (ui.borderWidth ?: 1).coerceIn(0, 4).dp,
            insetBlur = ui.insetBlur.coerceIn(0, 24).dp,
            insetSpread = ui.insetSpread.coerceIn(0, 12).dp,
            insetColor = hexOrNull(ui.insetColor) ?: Color.Black,
            glowRadius = ui.glowRadius.coerceIn(0, 24).dp,
            glowColor = (hexOrNull(ui.glowColor) ?: pal.accent).copy(alpha = ui.glowOpacity.coerceIn(0, 100) / 100f),
        )
    }
}

val Mono = FontFamily.Monospace

@Composable
fun AppTheme(palette: Palette, content: @Composable () -> Unit) {
    val scheme = if (palette.light) {
        lightColorScheme(
            primary = palette.accent, onPrimary = Color.White, secondary = palette.purple,
            background = palette.bg, onBackground = palette.text,
            surface = palette.surface, onSurface = palette.text,
            surfaceVariant = palette.surface2, onSurfaceVariant = palette.text2,
            surfaceContainer = palette.surface, surfaceContainerHigh = palette.surface2,
            surfaceContainerHighest = palette.surface2,
            outline = palette.border, outlineVariant = palette.border, error = palette.red,
        )
    } else {
        darkColorScheme(
            primary = palette.accent, onPrimary = Color.Black, secondary = palette.purple,
            background = palette.bg, onBackground = palette.text,
            surface = palette.surface, onSurface = palette.text,
            surfaceVariant = palette.surface2, onSurfaceVariant = palette.text2,
            surfaceContainer = palette.surface, surfaceContainerHigh = palette.surface2,
            surfaceContainerHighest = palette.surface2,
            outline = palette.borderActive, outlineVariant = palette.border, error = palette.red,
        )
    }
    val base = Typography()
    val type = base.copy(
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp),
        labelSmall = base.labelSmall.copy(fontSize = 12.sp),
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = type) {
            // Text outside a Surface (e.g. on glass panels) otherwise falls back
            // to black, which is invisible in dark mode.
            CompositionLocalProvider(LocalContentColor provides palette.text, content = content)
        }
    }
}

/** Uppercase, letter-spaced section header style (color applied by caller). */
val SectionStyle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 1.6.sp)

// Used by screens written before the overhaul.
val Ok = hex("#3ddc84")
val Bad = hex("#ff4757")
