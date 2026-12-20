package io.github.uni404x64.synthkit404.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark-first palette: obsidian surfaces, one accent. Phase 4 makes the accent
// and panel opacity user-configurable (spec section 6).
val Obsidian = Color(0xFF0E0F13)
val Charcoal = Color(0xFF17181E)
val CharcoalHigh = Color(0xFF20222A)
val Accent = Color(0xFF7C5CFF)
val TextPrimary = Color(0xFFE8E8EE)
val TextDim = Color(0xFF9A9BA8)
val Ok = Color(0xFF4ADE80)
val Bad = Color(0xFFF87171)

private val DarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Color(0xFF9F87FF),
    background = Obsidian,
    onBackground = TextPrimary,
    surface = Charcoal,
    onSurface = TextPrimary,
    surfaceVariant = CharcoalHigh,
    onSurfaceVariant = TextDim,
    surfaceContainer = Charcoal,
    surfaceContainerHigh = CharcoalHigh,
    error = Bad,
)

@Composable
fun AceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = Typography(),
        content = content,
    )
}
