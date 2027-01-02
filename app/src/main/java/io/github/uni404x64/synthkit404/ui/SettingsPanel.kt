package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.GenSettings
import io.github.uni404x64.synthkit404.engine.FlashEngine
import io.github.uni404x64.synthkit404.data.KeyScale
import io.github.uni404x64.synthkit404.data.KeyScale.METERS
import io.github.uni404x64.synthkit404.data.KeyScale.ROOTS
import io.github.uni404x64.synthkit404.data.KeyScale.f1
import io.github.uni404x64.synthkit404.data.KeyScale.f2
import io.github.uni404x64.synthkit404.models.ModelCatalog
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlin.math.roundToInt

/** Tune tab: settings for the next song. Phone / engine / model settings live on the Settings tab. */
@Composable
fun SettingsPanel() = TuneScreen()

private val LANGS = listOf(
    "en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian",
    "pt" to "Portuguese", "ja" to "Japanese", "ko" to "Korean", "zh" to "Chinese", "ru" to "Russian",
)
private val LENGTHS = listOf(30, 60, 120, 180)

private enum class TuneSheet(val title: String) {
    KEY("Key and time signature"), LANG("Vocal language"), LORA("Style add-on (LoRA)"),
    SEED("Seed"), FILE("File"), KNOBS("Nerd knobs"),
}

/**
 * One screen: Length and Tempo stay open, everything else is a row that
 * opens its controls. Every control maps to the same AceRequest field as
 * before (native/acestep.cpp/src/request.h); "Auto" leaves the field out so
 * the server picks, exactly like a blank box did.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TuneScreen() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val es by app.settings.state.collectAsStateWithLifecycle()
    val g = ws.gen
    val dit = ModelCatalog.ditInUse(es.ditModel, es.packId)
    val turbo = ModelCatalog.isTurbo(dit)
    val flashOn = es.isFlash
    var sheet by rememberSaveable { mutableStateOf<TuneSheet?>(null) }
    val lang = g.vocalLanguage.trim()
    fun set(block: (GenSettings) -> GenSettings) = app.workspace.updateGen(block)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Used for your next song", color = p.text2, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier.defaultMinSize(minHeight = 44.dp).clip(themedShape(10.dp))
                    .clickable {
                        app.workspace.updateGen { GenSettings() }
                        if (flashOn) app.settings.update {
                            it.copy(flashSteps = 0, flashTemperature = 0f, flashTopK = 0, flashTopP = 0f, flashPenalty = 0f,
                                flashWindow = -1, flashReuseCodes = false, flashLockCaption = true)
                        }
                    }.padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Reset to Auto", color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
        }

        // Length
        val dur = g.duration.trim().toFloatOrNull()?.takeIf { it > 0f }
        SettingCard(Icons.Rounded.Timer, "Length", dur?.let { mmss((it * 1000).toLong()) } ?: "Auto") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Auto", dur == null, { set { it.copy(duration = "") } })
                LENGTHS.forEach { sec ->
                    Pill(mmss(sec * 1000L), dur?.roundToInt() == sec, { set { it.copy(duration = sec.toString()) } })
                }
            }
            StepSlider(dur ?: 30f, 10f..240f, 5f, enabled = dur != null) { v -> set { it.copy(duration = v.roundToInt().toString()) } }
            if (dur == null) Hint("Auto: the song planner picks a length (30 s if it's skipped). Drag to set one.")
        }

        // Tempo
        val bpm = g.bpm.trim().toFloatOrNull()?.takeIf { it > 0f }
        SettingCard(Icons.Rounded.Speed, "Tempo", bpm?.let { "${it.roundToInt()} BPM" } ?: "Auto") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Auto", bpm == null, { set { it.copy(bpm = "") } })
                listOf(80, 100, 120, 140).forEach { b ->
                    Pill("$b", bpm?.roundToInt() == b, { set { it.copy(bpm = b.toString()) } })
                }
            }
            StepSlider(bpm ?: 120f, 50f..200f, 1f, enabled = bpm != null) { v -> set { it.copy(bpm = v.roundToInt().toString()) } }
        }

        // Everything else: rows that open their controls.
        val adapterLabel = ws.adapter.ifBlank { "None" }.removeSuffix(".safetensors")
        val seedLabel = if (g.seed.trim() == "-1" || g.seed.isBlank()) "Random" else g.seed.trim()
        val knobsCustom = if (flashOn) es.flashSteps > 0 || FlashEngine.musicSampling(es) != null else g.steps.isNotBlank() || g.shift.isNotBlank() || g.guidance.isNotBlank() ||
            g.lmTopK.isNotBlank() || g != g.copy(lmTemperature = "0.85", lmCfg = "2.0", lmTopP = "0.9")
        GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
            NavRow("Key and time signature",
                listOfNotNull(g.keyScale.ifBlank { null }, KeyScale.meterLabel(g.timeSignature)).joinToString(" · ").ifBlank { "Auto" },
            ) { sheet = TuneSheet.KEY }
            RowDivider()
            NavRow("Vocal language", LANGS.firstOrNull { it.first == lang }?.second ?: lang.ifBlank { "Auto" }) { sheet = TuneSheet.LANG }
            if (!flashOn) {
                RowDivider()
                NavRow("Style add-on (LoRA)", adapterLabel) { sheet = TuneSheet.LORA }
            }
            RowDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                NavRow("Seed", seedLabel, Modifier.weight(1f)) { sheet = TuneSheet.SEED }
                NavRow("File", if (g.format == "mp3") "MP3" else "WAV", Modifier.weight(1f)) { sheet = TuneSheet.FILE }
            }
            if (flashOn) {
                RowDivider()
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).clip(themedShape(12.dp))
                        .clickable { app.settings.update { it.copy(flashLockCaption = !it.flashLockCaption) } }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Keep my description", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Hint("Uses your words exactly. Off, Flash rewrites them first and can drop instruments or change the style. Descriptions under ${FlashEngine.LOCK_MIN_WORDS} words are always rewritten.")
                    }
                    Switch(checked = es.flashLockCaption, onCheckedChange = { v -> app.settings.update { it.copy(flashLockCaption = v) } })
                }
                RowDivider()
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).clip(themedShape(12.dp))
                        .clickable { app.settings.update { it.copy(flashReuseCodes = !it.flashReuseCodes) } }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Reuse the last song's music", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Hint("Skips the LM: renders the newest Flash song's codes, plan and seeds again, so only the engine side changes. For A/B tests.")
                    }
                    Switch(checked = es.flashReuseCodes, onCheckedChange = { v -> app.settings.update { it.copy(flashReuseCodes = v) } })
                }
                RowDivider()
                // Renderer: Flash's own DiT + decoder, or its 25 Hz codes through the person's YuE2 GGUFs
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val hybridReady = remember(es.flashRenderer) { app.queue.hybridModels.ready }
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("Renderer", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Native Flash", es.flashRenderer != io.github.uni404x64.synthkit404.engine.Hybrid.RENDERER_HYBRID, {
                            app.settings.update { it.copy(flashRenderer = io.github.uni404x64.synthkit404.engine.Hybrid.RENDERER_NATIVE) }
                        })
                        Pill("Hybrid (25 Hz → YuE2)", es.flashRenderer == io.github.uni404x64.synthkit404.engine.Hybrid.RENDERER_HYBRID, {
                            if (!app.queue.hybridModels.ready) {
                                android.widget.Toast.makeText(ctx, "Add your YuE2 GGUFs first: Engine and models → Hybrid renderer", android.widget.Toast.LENGTH_LONG).show()
                                PhoneNav.startTab = PhoneNav.ENGINE
                                Nav.tab = Tab.PHONE
                            } else {
                                app.settings.update { it.copy(flashRenderer = io.github.uni404x64.synthkit404.engine.Hybrid.RENDERER_HYBRID) }
                            }
                        })
                    }
                    if (es.flashRenderer == io.github.uni404x64.synthkit404.engine.Hybrid.RENDERER_HYBRID) {
                        Hint("Flash writes the plan and the music codes, then its engine stops and YuE2 renders them with your GGUFs. CPU only for now.")
                        if (!hybridReady) Warn("The YuE2 files aren't all there: " + app.queue.hybridModels.missing().joinToString() + ".")
                        Spacer(Modifier.height(4.dp))
                        LabeledSlider("NAR steps", es.hybridSteps.toString(), es.hybridSteps.toFloat(),
                            io.github.uni404x64.synthkit404.engine.Hybrid.STEPS_MIN.toFloat()..io.github.uni404x64.synthkit404.engine.Hybrid.STEPS_MAX.toFloat()) { v ->
                            app.settings.update { it.copy(hybridSteps = v.roundToInt().coerceIn(io.github.uni404x64.synthkit404.engine.Hybrid.STEPS_MIN, io.github.uni404x64.synthkit404.engine.Hybrid.STEPS_MAX)) }
                        }
                        LabeledSlider("Guidance", "%.2f".format(es.hybridGuidance), es.hybridGuidance,
                            io.github.uni404x64.synthkit404.engine.Hybrid.GUIDANCE_MIN..io.github.uni404x64.synthkit404.engine.Hybrid.GUIDANCE_MAX) { v ->
                            app.settings.update { it.copy(hybridGuidance = (Math.round(v * 20f) / 20f).coerceIn(0.5f, 3.0f)) }
                        }
                        val vae = app.queue.hybridModels.vaePrecision()
                        Hint("VAE precision: " + when {
                            app.queue.hybridModels.standalone() -> "inside the single-file GGUF"
                            vae != null -> vae.uppercase()
                            else -> "no VAE file yet"
                        } + ". Defaults: 12 steps, guidance 1.0.")
                    }
                }
            }
            if (!flashOn) {
                RowDivider()
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).clip(themedShape(12.dp))
                        .clickable { app.settings.update { it.copy(skipLm = !it.skipLm) } }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Skip the song planner", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Hint("Uses your words exactly. Good with BYOB. Format still uses the planner.")
                    }
                    Switch(checked = es.skipLm, onCheckedChange = { v -> app.settings.update { it.copy(skipLm = v) } })
                }
            }
            RowDivider()
            NavRow("Nerd knobs", if (knobsCustom) "Custom" else "Auto",
                detail = if (flashOn) "Flash steps, LM temperature, Top-P, Top-K, repetition penalty" else "Steps, shift, guidance, creativity, Top-P, Top-K") { sheet = TuneSheet.KNOBS }
        }
        Hint("Reset to Auto changes only this tab: your description, lyrics and tags stay. Changes apply to the next song.")
        Spacer(Modifier.height(8.dp))
    }

    sheet?.let { which ->
        PanelDialog(which.title, onClose = { sheet = null }) {
            when (which) {
                TuneSheet.KEY -> {
                    val (root, minor) = KeyScale.parse(g.keyScale)
                    Label("Key")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Auto", root == null, { set { it.copy(keyScale = "") } })
                        ROOTS.forEach { r ->
                            Pill(r, root == r, { set { it.copy(keyScale = "$r ${if (minor) "minor" else "major"}") } })
                        }
                    }
                    if (root != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill("Major", !minor, { set { it.copy(keyScale = "$root major") } })
                            Pill("Minor", minor, { set { it.copy(keyScale = "$root minor") } })
                        }
                    }
                    Label("Time signature")
                    val num = g.timeSignature.substringBefore('/').trim()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Auto", num.isBlank(), { set { it.copy(timeSignature = "") } })
                        METERS.forEach { (n, label) -> Pill(label, num == n, { set { it.copy(timeSignature = n) } }) }
                    }
                }
                TuneSheet.LANG -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Auto", lang.isBlank(), { set { it.copy(vocalLanguage = "") } })
                        LANGS.forEach { (code, name) -> Pill(name, lang == code, { set { it.copy(vocalLanguage = code) } }) }
                    }
                    GridField("Other language code", if (LANGS.any { it.first == lang }) "" else lang,
                        { v -> set { it.copy(vocalLanguage = v.trim().lowercase().take(8)) } },
                        Modifier.fillMaxWidth(), placeholder = "e.g. nl, sv, hi")
                }
                TuneSheet.LORA -> {
                    val adapters = remember { app.models.adapters() }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("None", ws.adapter.isBlank(), { app.workspace.update { it.copy(adapter = "") } })
                        (adapters + listOfNotNull(ws.adapter.takeIf { it.isNotBlank() && it !in adapters })).forEach { a ->
                            Pill(a.removeSuffix(".safetensors"), ws.adapter == a, { app.workspace.update { it.copy(adapter = a) } })
                        }
                    }
                    if (adapters.isEmpty()) Hint("No LoRA files yet. Put .safetensors adapters in the adapters folder next to your models.")
                    if (ws.adapter.isNotBlank()) {
                        Label("LoRA weight: ${"%.2f".format(ws.adapterScale)}")
                        Slider(
                            value = ws.adapterScale,
                            onValueChange = { v -> app.workspace.update { it.copy(adapterScale = (v * 20).roundToInt() / 20f) } },
                            valueRange = 0f..2f,
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                        )
                    }
                    Hint("Applies to every mode: new songs, covers, repaints and extends.")
                }
                TuneSheet.SEED -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GridField("Seed", g.seed, { v -> set { it.copy(seed = v.filter { c -> c.isDigit() || c == '-' }.take(10)) } },
                            Modifier.weight(1f), numeric = true, placeholder = "-1")
                        Pill("Random", g.seed.trim() == "-1" || g.seed.isBlank(), { set { it.copy(seed = "-1") } })
                    }
                    Hint("-1 picks a new seed every song. Type one to repeat a result.")
                }
                TuneSheet.FILE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("MP3 (small)", g.format == "mp3", { set { it.copy(format = "mp3") } })
                        Pill("WAV (lossless)", g.format != "mp3", { set { it.copy(format = "wav16") } })
                    }
                }
                TuneSheet.KNOBS -> if (flashOn) {
                    // Flash has its own step count; ACE-Step's steps, shift, guidance and planner knobs don't apply.
                    val fs = es.flashSteps.takeIf { it > 0 }
                    AutoSliderRow("Denoising steps (Flash)", fs?.toString() ?: "Auto (engine default)",
                        (fs ?: 16).toFloat(), 1f..50f, 1f, isAuto = fs == null,
                        onAuto = { app.settings.update { it.copy(flashSteps = 0) } }) { v ->
                        app.settings.update { it.copy(flashSteps = v.roundToInt().coerceIn(1, 50)) }
                    }
                    Hint("Auto leaves it to the Flash engine. ACE-Step keeps its own steps.")

                    Label("Music codes (Flash LM)")
                    if (es.flashReuseCodes) Warn("Reuse the last song's music is on, so the LM doesn't run and these do nothing right now.")
                    fun setFlash(block: (io.github.uni404x64.synthkit404.data.EngineSettings) -> io.github.uni404x64.synthkit404.data.EngineSettings) =
                        app.settings.update(block)
                    val ft = es.flashTemperature.takeIf { it > 0f }
                    AutoSliderRow("Creativity (temperature)", ft?.let { f2(it) } ?: "Auto (${f2(FlashEngine.MUSIC_TEMPERATURE)})",
                        ft ?: FlashEngine.MUSIC_TEMPERATURE, 0.05f..2f, 0.05f, isAuto = ft == null,
                        onAuto = { setFlash { it.copy(flashTemperature = 0f) } }) { v -> setFlash { it.copy(flashTemperature = v) } }
                    val fp = es.flashTopP.takeIf { it > 0f }
                    AutoSliderRow("Top-P", fp?.let { f2(it) } ?: "Auto (${f2(FlashEngine.MUSIC_TOP_P)})",
                        fp ?: FlashEngine.MUSIC_TOP_P, 0.5f..1f, 0.01f, isAuto = fp == null,
                        onAuto = { setFlash { it.copy(flashTopP = 0f) } }) { v -> setFlash { it.copy(flashTopP = v) } }
                    val fk = es.flashTopK.takeIf { it > 0 }
                    AutoSliderRow("Top-K", fk?.toString() ?: "Auto (${FlashEngine.MUSIC_TOP_K})",
                        (fk ?: FlashEngine.MUSIC_TOP_K).toFloat(), 1f..500f, 1f, isAuto = fk == null,
                        onAuto = { setFlash { it.copy(flashTopK = 0) } }) { v -> setFlash { it.copy(flashTopK = v.roundToInt()) } }
                    val fr = es.flashPenalty.takeIf { it > 0f }
                    AutoSliderRow("Repetition penalty", fr?.let { "%.2f".format(it) } ?: "Auto (${"%.2f".format(FlashEngine.MUSIC_PENALTY)})",
                        fr ?: FlashEngine.MUSIC_PENALTY, 1f..2f, 0.01f, isAuto = fr == null,
                        onAuto = { setFlash { it.copy(flashPenalty = 0f) } }) { v -> setFlash { it.copy(flashPenalty = v) } }
                    val fw = es.flashWindow.takeIf { it >= 0 }
                    AutoSliderRow("Penalty window (tokens)", fw?.toString() ?: "Auto (${FlashEngine.MUSIC_WINDOW})",
                        (fw ?: FlashEngine.MUSIC_WINDOW).toFloat(), 0f..100f, 1f, isAuto = fw == null,
                        onAuto = { setFlash { it.copy(flashWindow = -1) } }) { v -> setFlash { it.copy(flashWindow = v.roundToInt()) } }
                    Hint("For the 25 music codes a second the LM writes. Higher temperature or Top-P = more varied, higher penalty = less repetition. The plan stage keeps the release recipe. The log's [Sampling] lines show what ran.")
                } else {
                    Hint("Sound model: " + (if (dit.isBlank()) "first DiT found" else dit.removeSuffix(".gguf") + if (turbo) " (turbo)" else ""))
                    val steps = g.steps.trim().toFloatOrNull()?.takeIf { it > 0f }
                    AutoSliderRow("Denoising steps", steps?.roundToInt()?.toString() ?: "Auto (${if (turbo) 8 else 32})",
                        steps ?: if (turbo) 8f else 32f, 1f..64f, 1f, isAuto = steps == null,
                        onAuto = { set { it.copy(steps = "") } }) { v -> set { it.copy(steps = v.roundToInt().toString()) } }
                    if (turbo && (steps ?: 0f) > 12f) Warn("Turbo is tuned for 8 steps; more mostly costs time.")

                    val shift = g.shift.trim().toFloatOrNull()?.takeIf { it > 0f }
                    AutoSliderRow("Timestep shift", shift?.let { f1(it) } ?: "Auto (${if (turbo) "3.0" else "1.0"})",
                        shift ?: if (turbo) 3f else 1f, 1f..6f, 0.1f, isAuto = shift == null,
                        onAuto = { set { it.copy(shift = "") } }) { v -> set { it.copy(shift = f1(v)) } }

                    val gs = g.guidance.trim().toFloatOrNull()?.takeIf { it > 0f }
                    AutoSliderRow("Music guidance (CFG)", gs?.let { f1(it) } ?: "Auto (1.0)",
                        gs ?: 1f, 1f..10f, 0.5f, isAuto = gs == null,
                        onAuto = { set { it.copy(guidance = "") } }) { v -> set { it.copy(guidance = f1(v)) } }
                    if (turbo && (gs ?: 0f) > 1f) {
                        Warn("Above 1.0 on a turbo model runs a second pass (about double the time) and usually oversaturates.")
                    }

                    Label("Song planner (LM)")
                    if (es.skipLm) Warn("Skip the song planner is on, so these do nothing right now.")
                    val temp = g.lmTemperature.trim().toFloatOrNull() ?: 0.85f
                    AutoSliderRow("Creativity (temperature)", f2(temp), temp, 0.1f..1.5f, 0.05f,
                        isAuto = kotlin.math.abs(temp - 0.85f) < 0.001f, autoLabel = "Default",
                        onAuto = { set { it.copy(lmTemperature = "0.85") } }) { v -> set { it.copy(lmTemperature = f2(v)) } }
                    Hint("Higher = more varied ideas, lower = safer and more repetitive.")
                    val cfg = g.lmCfg.trim().toFloatOrNull() ?: 2f
                    AutoSliderRow("Follow the prompt (LM CFG)", f1(cfg), cfg, 1f..5f, 0.1f,
                        isAuto = kotlin.math.abs(cfg - 2f) < 0.001f, autoLabel = "Default",
                        onAuto = { set { it.copy(lmCfg = "2.0") } }) { v -> set { it.copy(lmCfg = f1(v)) } }
                    val topP = g.lmTopP.trim().toFloatOrNull() ?: 0.9f
                    AutoSliderRow("Top-P", f2(topP), topP, 0.5f..1f, 0.01f,
                        isAuto = kotlin.math.abs(topP - 0.9f) < 0.001f, autoLabel = "Default",
                        onAuto = { set { it.copy(lmTopP = "0.9") } }) { v -> set { it.copy(lmTopP = f2(v)) } }
                    val topK = g.lmTopK.trim().toFloatOrNull()?.takeIf { it > 0f }
                    AutoSliderRow("Top-K", topK?.roundToInt()?.toString() ?: "Off", topK ?: 40f, 1f..100f, 1f,
                        isAuto = topK == null, autoLabel = "Off",
                        onAuto = { set { it.copy(lmTopK = "") } }) { v -> set { it.copy(lmTopK = v.roundToInt().toString()) } }
                }
            }
        }
    }
}

/** A row that opens its controls: title (and a line under it), the current value, a chevron. */
@Composable
private fun NavRow(title: String, value: String, modifier: Modifier = Modifier, detail: String? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).clip(themedShape(12.dp))
            .clickable(onClick = onClick).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
            if (detail != null) Hint(detail)
        }
        Text(value, color = p.text2, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp))
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.text2)
    }
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(LocalPalette.current.border))
}

/** Card with an icon, a title and the current value on the right. */
@Composable
private fun SettingCard(icon: ImageVector, title: String, value: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(value, color = p.accent, fontFamily = Mono, fontSize = 13.sp, maxLines = 1)
        }
        content()
    }
}

/** Label, value, an Auto/Default pill and a slider that snaps to [step]. */
@Composable
private fun AutoSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    isAuto: Boolean,
    autoLabel: String = "Auto",
    onAuto: () -> Unit,
    onValue: (Float) -> Unit,
) {
    val p = LocalPalette.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = p.text2, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = if (isAuto) p.text3 else p.accent, fontFamily = Mono, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            Pill(autoLabel, isAuto, onAuto)
        }
        StepSlider(value, range, step, enabled = !isAuto, onValue = onValue)
    }
}

/**
 * Slider that snaps to [step]. When [enabled] is false it still moves: the
 * first drag takes the setting off Auto, so nobody hunts for a toggle.
 */
@Composable
private fun StepSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    enabled: Boolean,
    onValue: (Float) -> Unit,
) {
    val p = LocalPalette.current
    val n = ((range.endInclusive - range.start) / step).roundToInt()
    Slider(
        value = value.coerceIn(range),
        onValueChange = { v -> onValue(range.start + ((v - range.start) / step).roundToInt() * step) },
        valueRange = range,
        steps = if (n in 2..60) n - 1 else 0,
        colors = SliderDefaults.colors(
            thumbColor = if (enabled) p.accent else p.text3,
            activeTrackColor = if (enabled) p.accent else p.text3.copy(alpha = 0.5f),
            inactiveTrackColor = p.border,
            activeTickColor = androidx.compose.ui.graphics.Color.Transparent,
            inactiveTickColor = androidx.compose.ui.graphics.Color.Transparent,
        ),
    )
}

@Composable
private fun Label(text: String) {
    Text(text, color = LocalPalette.current.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Hint(text: String) {
    Text(text, color = LocalPalette.current.text3, fontSize = 12.sp, lineHeight = 15.sp)
}

@Composable
private fun Warn(text: String) {
    Text("⚠ $text", color = LocalPalette.current.yellow, fontSize = 12.sp, lineHeight = 15.sp)
}
