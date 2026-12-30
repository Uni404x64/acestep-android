package io.github.uni404x64.synthkit404.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.ThemeColors
import io.github.uni404x64.synthkit404.data.UiState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import io.github.uni404x64.synthkit404.ui.theme.PRESETS
import io.github.uni404x64.synthkit404.ui.theme.hexOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val THEME_SPEC = """Create a color theme for a dark music generation UI. Return ONLY a JSON object with these 3 hex color fields:
- rain: particle/trail color (the animated background elements)
- accent: UI highlight color (buttons, active states, links)
- bg: page background color (should be very dark, near-black)

Example: {"rain":"#ff00ff","accent":"#ff69b4","bg":"#0a0015"}

Rules: bg must be very dark (#000-#1a range). rain and accent should complement each other. All values must be hex strings."""

private val CUSTOM_KEYS = listOf(
    "panel" to "Panel", "text" to "Text", "text2" to "Text Dim",
    "border" to "Borders", "surface" to "Surface", "input" to "Inputs",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomizePanel() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val ui by app.ui.state.collectAsStateWithLifecycle()
    var byobOpen by remember { mutableStateOf(false) }
    var byobText by remember { mutableStateOf("") }
    fun set(block: (UiState) -> UiState) = app.ui.update(block)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader("Mode")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("🌙 Dark", !ui.light, { set { it.copy(light = false) } })
            Pill("☀ Flashbang", ui.light, { set { it.copy(light = true) } })
        }

        SectionHeader("Theme presets")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PRESETS.forEach { t ->
                Swatch(t.label, Brush.linearGradient(listOf(t.bg, t.accent.copy(alpha = 0.6f), t.rain)),
                    ui.themeId == t.id) { set { it.copy(themeId = t.id) } }
            }
            val c = ui.customTheme
            val brush = if (c != null) Brush.linearGradient(listOfNotNull(hexOrNull(c.bg), hexOrNull(c.accent), hexOrNull(c.rain)).let { if (it.size < 2) listOf(p.surface, p.surface2) else it })
            else Brush.linearGradient(listOf(p.surface, p.surface2))
            Swatch(if (c != null) "Custom" else "+ BYOB", brush, ui.themeId == "custom") {
                if (c != null && ui.themeId != "custom" && !byobOpen) set { it.copy(themeId = "custom") } else byobOpen = !byobOpen
            }
        }
        if (byobOpen) {
            GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                DimText("Ask any AI for a theme, then paste its JSON: {\"rain\":\"#hex\",\"accent\":\"#hex\",\"bg\":\"#hex\"}")
                OutlinedTextField(
                    value = byobText, onValueChange = { byobText = it }, modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp), colors = glassFieldColors(),
                    placeholder = { Text("{\"rain\":\"#00ffaa\",\"accent\":\"#ffd700\",\"bg\":\"#000d0f\"}") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("📋 Copy Spec", onClick = {
                        copyPlain(context, THEME_SPEC)
                        Toast.makeText(context, "Theme spec copied", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.weight(1f))
                    GhostButton("Apply", filled = true, onClick = {
                        val t = parseTheme(byobText)
                        if (t == null) {
                            Toast.makeText(context, "Need rain, accent and bg as hex colors", Toast.LENGTH_LONG).show()
                        } else {
                            set { it.copy(customTheme = t, themeId = "custom") }
                            byobOpen = false
                            Toast.makeText(context, "Custom theme applied", Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.weight(1f))
                }
            }
        }

        SectionHeader("Background") {
            Switch(
                checked = ui.bgOn, onCheckedChange = { v -> set { it.copy(bgOn = v) } },
                colors = SwitchDefaults.colors(checkedTrackColor = p.accent),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Neural Net", ui.bgMode == "neural", { set { it.copy(bgMode = "neural") } })
            Pill("Matrix Rain", ui.bgMode == "matrix", { set { it.copy(bgMode = "matrix") } })
        }
        DimText("It freezes while a track renders and whenever the app isn't on screen.")
        LabeledSlider("Speed", "${ui.bgSpeed}%", ui.bgSpeed.toFloat(), 0f..100f) { v -> set { it.copy(bgSpeed = v.toInt()) } }
        if (ui.bgMode == "neural") {
            LabeledSlider("Node Count", "${ui.nodeCount}", ui.nodeCount.toFloat(), 10f..80f) { v -> set { it.copy(nodeCount = v.toInt()) } }
            LabeledSlider("Brightness", "${ui.nodeBrightness}%", ui.nodeBrightness.toFloat(), 10f..100f) { v -> set { it.copy(nodeBrightness = v.toInt()) } }
            LabeledSlider("Connection Range", "${ui.connRange}dp", ui.connRange.toFloat(), 40f..260f) { v -> set { it.copy(connRange = v.toInt()) } }
        }

        SectionHeader("Glass")
        LabeledSlider("Panel Opacity", "${ui.panelOpacity}%", ui.panelOpacity.toFloat(), 30f..100f) { v -> set { it.copy(panelOpacity = v.toInt()) } }
        LabeledSlider("Background Blur", "${ui.blurDp}dp", ui.blurDp.toFloat(), 0f..24f) { v -> set { it.copy(blurDp = v.toInt()) } }
        DimText(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Blur applies to the background animation only, never to panels."
            else "Blur needs Android 12 or newer; it does nothing on this phone.",
        )

        SectionHeader("Custom colors") {
            if (ui.customColors.isNotEmpty()) {
                Text("Reset All Colors", color = p.red, fontSize = 13.sp,
                    modifier = Modifier.clickable { set { it.copy(customColors = emptyMap()) } }.padding(10.dp))
            }
        }
        DimText("Everything the theme doesn't touch. Hex like #0e101c; blank = default.")
        CUSTOM_KEYS.chunked(2).forEach { pair ->
            GridRow {
                pair.forEach { (key, label) ->
                    ColorField(label, ui.customColors[key].orEmpty(), Modifier.weight(1f)) { v ->
                        set {
                            val m = it.customColors.toMutableMap()
                            if (v.isBlank()) m.remove(key) else if (hexOrNull(v) != null) m[key] = if (v.startsWith("#")) v else "#$v"
                            it.copy(customColors = m)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.size(12.dp))
    }
}

@Composable
private fun Swatch(label: String, brush: Brush, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).clickable(onClick = onClick)) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(brush)
                .border(if (selected) 3.dp else 1.dp, if (selected) p.accent else p.border, CircleShape),
        )
        Text(label, color = if (selected) p.accent else p.text2, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val p = LocalPalette.current
    Column {
        Row {
            Text(label, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(value, color = p.accent, fontFamily = Mono, fontSize = 13.sp)
        }
        Slider(
            value = v.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
        )
    }
}

@Composable
private fun ColorField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val c = hexOrNull(text)
    GridField(
        label = label, value = text, onChange = { text = it.take(9); onChange(text) }, modifier = modifier,
        placeholder = "#", trailing = {
            if (c != null) Box(Modifier.size(18.dp).clip(CircleShape).background(c))
        },
    )
}

private fun parseTheme(raw: String): ThemeColors? = runCatching {
    var s = raw.trim().replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```$"), "")
    s = s.replace('\'', '"').replace(Regex("""([{,]\s*)(\w+)\s*:"""), "$1\"$2\":")
    val o = Json.parseToJsonElement(s).jsonObject
    fun h(k: String) = o[k]?.jsonPrimitive?.contentOrNull?.takeIf { hexOrNull(it) != null }
    ThemeColors(rain = h("rain") ?: return null, accent = h("accent") ?: return null, bg = h("bg") ?: return null)
}.getOrNull()
