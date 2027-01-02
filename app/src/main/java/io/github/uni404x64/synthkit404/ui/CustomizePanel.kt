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
import io.github.uni404x64.synthkit404.data.ThemeByob
import io.github.uni404x64.synthkit404.data.UiState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import io.github.uni404x64.synthkit404.ui.theme.PRESETS
import io.github.uni404x64.synthkit404.ui.theme.hexOrNull

// Same order as before; the keys are the ones a BYOB theme sets (ThemeByob.COLOR_KEYS).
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
                DimText("Ask any AI for a theme with Copy Spec, then paste its JSON. rain, accent and bg are needed; it can also set the six " +
                    "custom colors and every Glass, Shape and glow slider.")
                OutlinedTextField(
                    value = byobText, onValueChange = { byobText = it }, modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp), colors = glassFieldColors(),
                    placeholder = { Text("{\"rain\":\"#00ffaa\",\"accent\":\"#ffd700\",\"bg\":\"#000d0f\"}") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("📋 Copy Spec", onClick = {
                        copyPlain(context, ThemeByob.SPEC)
                        Toast.makeText(context, "Theme spec copied", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.weight(1f))
                    GhostButton("Apply", filled = true, onClick = {
                        val t = ThemeByob.parse(byobText)
                        if (t == null) {
                            Toast.makeText(context, "Need rain, accent and bg as hex colors", Toast.LENGTH_LONG).show()
                        } else {
                            set { ThemeByob.apply(it, t) }
                            byobOpen = false
                            val extra = buildList {
                                if (t.ignored.isNotEmpty()) add("Skipped: " + t.ignored.joinToString("; "))
                                addAll(t.notes)
                            }
                            val msg = (listOf("Custom theme applied") + extra).joinToString(". ")
                            Toast.makeText(context, msg, if (extra.isEmpty()) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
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
        LabeledSlider("Panel Opacity", "${ui.panelOpacity}%", ui.panelOpacity.toFloat(), 0f..100f) { v -> set { it.copy(panelOpacity = v.toInt()) } }
        OptionalSlider("Surface Opacity", ui.surfaceOpacity, 100, 0..100, "%") { v -> set { it.copy(surfaceOpacity = v) } }
        OptionalSlider("Inputs Opacity", ui.inputsOpacity, 100, 0..100, "%") { v -> set { it.copy(inputsOpacity = v) } }
        OptionalSlider("Borders Opacity", ui.bordersOpacity, 100, 0..100, "%") { v -> set { it.copy(bordersOpacity = v) } }
        if (ui.panelOpacity < 30 || (ui.surfaceOpacity ?: 100) < 30 || (ui.inputsOpacity ?: 100) < 30) {
            DimText("Below 30% text can get hard to read over the moving background.")
        }
        LabeledSlider("Background Blur", "${ui.blurDp}dp", ui.blurDp.toFloat(), 0f..24f) { v -> set { it.copy(blurDp = v.toInt()) } }
        DimText(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Blur applies to the background animation only, never to panels."
            else "Blur needs Android 12 or newer; it does nothing on this phone.",
        )

        SectionHeader("Shape and glow") {
            val custom = ui.cornerRadius != null || ui.borderWidth != null || ui.insetBlur > 0 || ui.insetSpread > 0 ||
                ui.insetColor.isNotEmpty() || ui.glowRadius > 0 || ui.glowColor.isNotEmpty() || ui.glowOpacity != UiState().glowOpacity
            if (custom) {
                Text("Reset", color = p.red, fontSize = 13.sp, modifier = Modifier.clickable {
                    set {
                        val d = UiState()
                        it.copy(cornerRadius = null, borderWidth = null, insetBlur = 0, insetSpread = 0, insetColor = "",
                            glowRadius = 0, glowOpacity = d.glowOpacity, glowColor = "")
                    }
                }.padding(10.dp))
            }
        }
        OptionalSlider("Corner Radius", ui.cornerRadius, 16, 0..24, "dp") { v -> set { it.copy(cornerRadius = v) } }
        OptionalSlider("Border Width", ui.borderWidth, 1, 0..4, "dp") { v -> set { it.copy(borderWidth = v) } }
        LabeledSlider("Inset Shadow Blur", "${ui.insetBlur}dp", ui.insetBlur.toFloat(), 0f..24f) { v -> set { it.copy(insetBlur = v.toInt()) } }
        LabeledSlider("Inset Shadow Spread", "${ui.insetSpread}dp", ui.insetSpread.toFloat(), 0f..12f) { v -> set { it.copy(insetSpread = v.toInt()) } }
        LabeledSlider("Glow Radius", if (ui.glowRadius == 0) "Off" else "${ui.glowRadius}dp", ui.glowRadius.toFloat(), 0f..24f) { v -> set { it.copy(glowRadius = v.toInt()) } }
        LabeledSlider("Glow Opacity", "${ui.glowOpacity}%", ui.glowOpacity.toFloat(), 0f..100f) { v -> set { it.copy(glowOpacity = v.toInt()) } }
        GridRow {
            ColorField("Inset Color", ui.insetColor, Modifier.weight(1f)) { v ->
                if (v.isBlank()) set { it.copy(insetColor = "") } else ThemeByob.hex(v)?.let { h -> set { it.copy(insetColor = h) } }
            }
            ColorField("Glow Color", ui.glowColor, Modifier.weight(1f)) { v ->
                if (v.isBlank()) set { it.copy(glowColor = "") } else ThemeByob.hex(v)?.let { h -> set { it.copy(glowColor = h) } }
            }
        }
        DimText("Corners and borders reach panels, cards, fields and buttons. Inset shadow and glow: 0 = off and costs nothing. " +
            "Blank colors = black shadow, accent glow.")

        SectionHeader("Custom colors") {
            if (ui.customColors.isNotEmpty()) {
                Text("Reset All Colors", color = p.red, fontSize = 13.sp,
                    modifier = Modifier.clickable { set { it.copy(customColors = emptyMap()) } }.padding(10.dp))
            }
        }
        DimText("A BYOB theme can set these too. Hex like #0e101c; blank = default.")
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

/** A slider whose null value means "Default": shown at [default] until moved. */
@Composable
private fun OptionalSlider(label: String, value: Int?, default: Int, range: IntRange, unit: String, onChange: (Int) -> Unit) {
    LabeledSlider(label, value?.let { "$it$unit" } ?: "Default", (value ?: default).toFloat(),
        range.first.toFloat()..range.last.toFloat()) { v -> onChange(v.toInt()) }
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
