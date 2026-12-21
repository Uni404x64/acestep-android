package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.GenSettings
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette

private val TABS = listOf("Gen", "Engine", "Models")

/** ⚙ Settings: Gen (real ace-server fields only), Engine, Models. */
@Composable
fun SettingsPanel() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TABS.forEachIndexed { i, t -> Pill(t, tab == i, { tab = i; diagnostics = false }) }
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                tab == 0 -> GenTab()
                tab == 1 && diagnostics -> DiagnosticsScreen(PaddingValues(0.dp), onBack = { diagnostics = false })
                tab == 1 -> SettingsScreen(PaddingValues(0.dp), onOpenDiagnostics = { diagnostics = true })
                else -> ModelsScreen(PaddingValues(0.dp))
            }
        }
    }
}

/**
 * Every control maps to an AceRequest field in native/acestep.cpp/src/request.h:
 * duration, bpm, seed, inference_steps, guidance_scale, lm_cfg_scale,
 * output_format, vocal_language, keyscale, timesignature, lm_temperature,
 * lm_top_p. No batch size (one track per render keeps RAM in check).
 */
@Composable
private fun GenTab() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val g = ws.gen
    fun set(block: (GenSettings) -> GenSettings) = app.workspace.updateGen(block)
    fun num(s: String) = s.filter { it.isDigit() || it == '.' || it == '-' }.take(10)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader("Song")
        GridRow {
            GridField("Duration (sec)", g.duration, { v -> set { it.copy(duration = num(v)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "auto", trailing = { Dice { set { it.copy(duration = "") } } })
            GridField("BPM", g.bpm, { v -> set { it.copy(bpm = num(v)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "auto", trailing = { Dice { set { it.copy(bpm = "") } } })
        }
        GridRow {
            GridField("Key", g.keyScale, { v -> set { it.copy(keyScale = v.take(20)) } }, Modifier.weight(1f), placeholder = "auto")
            GridField("Time Sig", g.timeSignature, { v -> set { it.copy(timeSignature = v.take(4)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "4")
        }
        GridRow {
            GridField("Vocal Language", g.vocalLanguage, { v -> set { it.copy(vocalLanguage = v.trim().take(8)) } },
                Modifier.weight(1f), placeholder = "auto (en, es, ja...)")
            Column(Modifier.weight(1f)) {
                Text("Audio Format", color = p.text2, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("MP3", g.format == "mp3", { set { it.copy(format = "mp3") } })
                    Pill("WAV", g.format != "mp3", { set { it.copy(format = "wav16") } })
                }
            }
        }

        SectionHeader("Diffusion")
        GridRow {
            GridField("Seed", g.seed, { v -> set { it.copy(seed = num(v)) } }, Modifier.weight(1f),
                numeric = true, trailing = { Dice { set { it.copy(seed = "-1") } } })
            GridField("Infer Steps", g.steps, { v -> set { it.copy(steps = num(v)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "8")
        }
        GridRow {
            GridField("Guidance Scale", g.guidance, { v -> set { it.copy(guidance = num(v)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "model default")
            Spacer(Modifier.weight(1f))
        }

        SectionHeader("Composer (LM)")
        GridRow {
            GridField("LM CFG Scale", g.lmCfg, { v -> set { it.copy(lmCfg = num(v)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "2.0")
            GridField("LM Temperature", g.lmTemperature, { v -> set { it.copy(lmTemperature = num(v)) } },
                Modifier.weight(1f), numeric = true, placeholder = "0.85")
        }
        GridRow {
            GridField("LM Top-P", g.lmTopP, { v -> set { it.copy(lmTopP = num(v)) } }, Modifier.weight(1f),
                numeric = true, placeholder = "0.9")
            Spacer(Modifier.weight(1f))
        }
        DimText("Blank = auto: the composer or the model picks it. 🎲 clears duration and BPM, and sets seed to -1 (random).")
        TextButton(onClick = { app.workspace.update { it.copy(gen = GenSettings()) } }) {
            Text("Reset to defaults", color = p.red)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Dice(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text("🎲", fontSize = 18.sp) }
}
