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
import io.github.uni404x64.synthkit404.models.ModelCatalog
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette

/** ⚙ Generation settings (bottom-left). Phone/engine/model settings live in 📱 PhonePanel. */
@Composable
fun SettingsPanel() = GenTab()

/**
 * Every control maps to an AceRequest field in native/acestep.cpp/src/request.h,
 * with the server's own auto conventions (blank here = left out of the
 * request): duration, bpm, keyscale, timesignature, vocal_language,
 * output_format, inference_steps, guidance_scale, shift, seed, lm_cfg_scale,
 * lm_temperature, lm_top_p, lm_top_k. No batch size (one track per render
 * keeps RAM in check).
 */
@Composable
private fun GenTab() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val es by app.settings.state.collectAsStateWithLifecycle()
    val g = ws.gen
    val dit = ModelCatalog.ditInUse(es.ditModel, es.packId)
    val turbo = ModelCatalog.isTurbo(dit)
    fun set(block: (GenSettings) -> GenSettings) = app.workspace.updateGen(block)
    fun num(s: String) = s.filter { it.isDigit() || it == '.' || it == '-' }.take(10)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader("Song & Timing")
        GridRow {
            HelpField("Duration (s)", "blank = auto", g.duration, { v -> set { it.copy(duration = num(v)) } },
                Modifier.weight(1f), numeric = true, placeholder = "auto",
                trailing = { Dice { set { it.copy(duration = "") } } })
            HelpField("BPM", "blank = auto", g.bpm, { v -> set { it.copy(bpm = num(v)) } },
                Modifier.weight(1f), numeric = true, placeholder = "auto",
                trailing = { Dice { set { it.copy(bpm = "") } } })
        }
        GridRow {
            HelpField("Key / Scale", "blank = auto · e.g. A minor", g.keyScale, { v -> set { it.copy(keyScale = v.take(20)) } },
                Modifier.weight(1f), placeholder = "auto")
            HelpField("Time Signature", "blank = auto · beats per bar", g.timeSignature,
                { v -> set { it.copy(timeSignature = v.filter { c -> c.isDigit() || c == '/' }.take(5)) } },
                Modifier.weight(1f), placeholder = "auto")
        }
        GridRow {
            HelpField("Vocal Language", "blank = auto · en, es, ja…", g.vocalLanguage,
                { v -> set { it.copy(vocalLanguage = v.trim().lowercase().take(8)) } }, Modifier.weight(1f), placeholder = "auto")
            Column(Modifier.weight(1f)) {
                Text("Audio Format", color = p.text2, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("MP3", g.format == "mp3", { set { it.copy(format = "mp3") } })
                    Pill("WAV", g.format != "mp3", { set { it.copy(format = "wav16") } })
                }
            }
        }

        SectionHeader("Music Model (DiT)")
        Text(
            if (dit.isBlank()) "Model: first DiT found" else "Model: ${dit.removeSuffix(".gguf")}" + if (turbo) " (turbo)" else "",
            color = p.text3, fontSize = 11.sp,
        )
        GridRow {
            HelpField("Denoising Steps", "0 = auto · Turbo: 8, Base/SFT: 32–50", g.steps,
                { v -> set { it.copy(steps = num(v)) } }, Modifier.weight(1f), numeric = true, placeholder = "auto")
            HelpField("Timestep Shift", "0 = auto · Turbo: 3.0, Base/SFT: 1.0", g.shift,
                { v -> set { it.copy(shift = num(v)) } }, Modifier.weight(1f), numeric = true, placeholder = "auto")
        }
        GridRow {
            HelpField("Music Guidance (DiT CFG)", "0 = auto · keep 1.0/auto on Turbo; 5–7 for Base/SFT only", g.guidance,
                { v -> set { it.copy(guidance = num(v)) } }, Modifier.weight(1f), numeric = true, placeholder = "auto")
            HelpField("Seed", "-1 = random", g.seed, { v -> set { it.copy(seed = num(v)) } }, Modifier.weight(1f),
                numeric = true, trailing = { Dice { set { it.copy(seed = "-1") } } })
        }
        val gs = g.guidance.trim().toFloatOrNull() ?: 0f
        if (turbo && gs > 1f) {
            Text(
                "⚠ Music Guidance above 1.0 on a turbo model runs a second pass (about double DiT time) " +
                    "and usually oversaturates. Leave it blank.",
                color = p.yellow, fontSize = 12.sp,
            )
        }
        val st = g.steps.trim().toFloatOrNull()?.toInt() ?: 0
        if (turbo && st > 12) {
            Text("⚠ Turbo is tuned for 8 steps; more mostly costs time.", color = p.yellow, fontSize = 12.sp)
        }

        SectionHeader("Planner (5Hz LM)")
        GridRow {
            HelpField("LM Guidance (LM CFG)", "default 2.0 · how tightly the planner follows your prompt", g.lmCfg,
                { v -> set { it.copy(lmCfg = num(v)) } }, Modifier.weight(1f), numeric = true, placeholder = "2.0")
            HelpField("LM Temperature", "default 0.85 · higher = more varied", g.lmTemperature,
                { v -> set { it.copy(lmTemperature = num(v)) } }, Modifier.weight(1f), numeric = true, placeholder = "0.85")
        }
        GridRow {
            HelpField("LM Top-P", "default 0.90", g.lmTopP, { v -> set { it.copy(lmTopP = num(v)) } },
                Modifier.weight(1f), numeric = true, placeholder = "0.9")
            HelpField("LM Top-K", "blank/0 = off", g.lmTopK, { v -> set { it.copy(lmTopK = num(v)) } },
                Modifier.weight(1f), numeric = true, placeholder = "off")
        }
        DimText("🎲 clears duration and BPM to auto and sets seed to -1 (random).")
        GhostButton("↺ Reset Gen Defaults (Auto)", onClick = { app.workspace.updateGen { GenSettings() } },
            modifier = Modifier.fillMaxWidth())
        DimText("Resets only these generation values. Your prompt, lyrics and tags stay.")
        Spacer(Modifier.height(8.dp))
    }
}

/** A GridField with a one-line helper under it. */
@Composable
private fun HelpField(
    label: String,
    help: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    placeholder: String = "",
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    Column(modifier) {
        GridField(label, value, onChange, Modifier.fillMaxWidth(), numeric = numeric, placeholder = placeholder, trailing = trailing)
        Text(help, color = p.text3, fontSize = 11.sp, lineHeight = 13.sp, modifier = Modifier.padding(top = 2.dp, start = 2.dp))
    }
}

@Composable
private fun Dice(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text("🎲", fontSize = 18.sp) }
}
