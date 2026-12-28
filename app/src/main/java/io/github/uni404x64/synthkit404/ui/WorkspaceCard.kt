package io.github.uni404x64.synthkit404.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.Sources
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

private val MODES = listOf(
    "text2music" to "Text → Music",
    "repaint" to "Repaint",
    "cover" to "Cover",
    "extend" to "Extend",
)
private val STRUCTURE = listOf("[Verse]", "[Chorus]", "[Bridge]", "[Outro]", "[Instrumental]")

@Composable
fun WorkspaceCard(
    generating: Boolean,
    doneCount: Int,
    flash: String?,
    openOverlay: (Overlay) -> Unit,
) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val running = jobs.lastOrNull { it.state is GenState.Running }
    var formatting by remember { mutableStateOf(false) }
    var understanding by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<Long?>(null) }
    val draftJob = jobs.lastOrNull { it.state is GenState.Draft }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            try {
                val src = Sources.import(context, uri)
                app.workspace.update {
                    it.copy(
                        sourcePath = src.file.absolutePath, sourceName = src.name, sourceSec = src.seconds,
                        repaintEnd = if (it.sourcePath == null) "" else it.repaintEnd,
                    )
                }
            } catch (t: Throwable) {
                toast("Couldn't load that file: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                importing = false
            }
        }
    }

    fun understand() {
        val path = ws.sourcePath ?: return
        if (understanding || generating) return
        if (app.models.missingRoles().isNotEmpty()) { toast("Download the models first"); return }
        understanding = true
        scope.launch {
            try {
                val r = app.queue.understand(java.io.File(path))
                app.workspace.update { applyFormat(it, r) }
                toast("🔍 Caption, lyrics and metadata filled in from the source")
            } catch (t: Throwable) {
                toast("Understand failed: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                understanding = false
            }
        }
    }

    fun generate() {
        if (app.settings.value.isFlash) {
            // Flash is text + lyrics -> music only: no source modes, LoRA, two-stage draft.
            val miss = flashMissing()
            if (miss.isNotEmpty()) {
                toast("Flash needs: ${miss.joinToString()}. Import the GGUFs in Phone → Engine.")
                PhoneNav.startTab = PhoneNav.ENGINE
                Nav.tab = Tab.PHONE
                return
            }
            app.queue.submit(ws.copy(mode = "text2music", adapter = "", pauseAfterDraft = false).toRequest())
            return
        }
        ws.sourceProblem()?.let { toast(it); return }
        val missing = app.models.missingRoles()
        if (missing.isNotEmpty()) {
            toast("Models needed first: ${missing.joinToString { it.label }}")
            PhoneNav.startTab = PhoneNav.MODELS
            Nav.tab = Tab.PHONE
            return
        }
        app.queue.submit(ws.toRequest())
    }

    fun format() {
        if (formatting || generating) return
        if (app.models.missingRoles().isNotEmpty()) { toast("Download the models first"); return }
        if (ws.caption().isBlank()) { toast("Write a description or pick tags first"); return }
        formatting = true
        scope.launch {
            try {
                val r = app.queue.format(ws.toRequest())
                app.workspace.update { applyFormat(it, r) }
                toast("✨ Formatted: tags merged into the description")
            } catch (t: Throwable) {
                toast("Format failed: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                formatting = false
            }
        }
    }

    val dlState by app.downloader.state.collectAsStateWithLifecycle()
    val settingsState by app.settings.state.collectAsStateWithLifecycle()
    val flashOn = settingsState.isFlash
    val missingModels = remember(dlState, settingsState.sharedModelDir, settingsState.packId, doneCount, flashOn) {
        if (flashOn) emptySet() else app.models.missingRoles()
    }

    val scroll = rememberScrollState()

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        if (missingModels.isNotEmpty()) {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Text("Models needed", color = p.yellow, fontWeight = FontWeight.SemiBold)
                DimText("Missing: ${missingModels.joinToString { it.label }}. The Mobile Fast Pack is about 3.5 GB.")
                GhostButton("📦 Get models", onClick = {
                    PhoneNav.startTab = PhoneNav.MODELS
                    Nav.tab = Tab.PHONE
                }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            // 1. Mode pills
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MODES.filter { !flashOn || it.first == "text2music" }.forEach { (id, label) ->
                    Pill(label, ws.mode == id || (flashOn && id == "text2music"), { app.workspace.update { it.copy(mode = id) } })
                }
            }
            if (flashOn) FlashAttribution()

            // 2. Tags trigger bar + active strip
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.surface.copy(alpha = 0.7f))
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .clickable { openOverlay(Overlay.TAGS) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🏷  Tags", color = p.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (ws.activeTags.isNotEmpty()) {
                    Text("(${ws.activeTags.size})", color = p.accent, fontFamily = Mono)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Clear", color = p.red, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { app.workspace.update { it.copy(activeTags = emptyList()) } }
                            .padding(vertical = 12.dp, horizontal = 6.dp),
                    )
                }
            }
            if (ws.activeTags.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ws.activeTags.forEach { tag ->
                        Pill("$tag  ×", true, { app.workspace.update { it.copy(activeTags = it.activeTags - tag) } })
                    }
                }
            }

            // Source audio for Cover / Repaint / Extend (DiT only, no LM pass).
            if (ws.mode != "text2music") {
                val hint = when (ws.mode) {
                    "repaint" -> "The track you want to edit"
                    "cover" -> "The song to reinterpret in a new style"
                    else -> "We'll continue where it left off"
                }
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, p.borderActive, RoundedCornerShape(12.dp))
                        .clickable(enabled = !importing) { picker.launch(arrayOf("audio/*")) }
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val label = when {
                        importing -> "Loading..."
                        ws.sourcePath == null -> "🎵  Tap to pick an audio file"
                        else -> "✓  ${ws.sourceName}" + (if (ws.sourceSec > 0f) "  (${mmss((ws.sourceSec * 1000).toLong())})" else "")
                    }
                    Text(label, color = p.text, fontWeight = FontWeight.SemiBold)
                    DimText(if (ws.sourcePath == null) hint else "$hint · tap to pick another")
                }
                when (ws.mode) {
                    "cover" -> {
                        DimText("Follow the source: ${"%.2f".format(ws.coverStrength)} (higher = closer to the original)")
                        Slider(
                            value = ws.coverStrength,
                            onValueChange = { v -> app.workspace.update { it.copy(coverStrength = (v * 20).roundToInt() / 20f) } },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                        )
                    }
                    "repaint" -> GridRow {
                        GridField("Start (s)", ws.repaintStart, { v -> app.workspace.update { it.copy(repaintStart = v) } },
                            Modifier.weight(1f), numeric = true, placeholder = "0")
                        GridField("End (s)", ws.repaintEnd, { v -> app.workspace.update { it.copy(repaintEnd = v) } },
                            Modifier.weight(1f), numeric = true, placeholder = "end")
                    }
                    "extend" -> GridRow {
                        GridField("Add seconds", ws.extendSec, { v -> app.workspace.update { it.copy(extendSec = v) } },
                            Modifier.weight(1f), numeric = true, placeholder = "30")
                    }
                }
                if (ws.sourcePath != null) {
                    GhostButton(
                        if (understanding) "Listening..." else "🔍 Understand: fill caption + lyrics from it",
                        onClick = { understand() },
                        enabled = !understanding && !generating,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 3. Prompt + lyrics
            OutlinedTextField(
                value = ws.prompt,
                onValueChange = { v -> app.workspace.update { it.copy(prompt = v) } },
                placeholder = { Text("Music description — style, vibe, feel... Active tags prepend automatically.") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                colors = glassFieldColors(),
                shape = RoundedCornerShape(12.dp),
                textStyle = TextStyle(fontSize = 15.sp),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                STRUCTURE.forEach { s ->
                    Pill(s, false, {
                        app.workspace.update {
                            val l = it.lyrics
                            it.copy(lyrics = if (l.isEmpty() || l.endsWith("\n")) "$l$s\n" else "$l\n$s\n")
                        }
                    })
                }
            }
            OutlinedTextField(
                value = ws.lyrics,
                onValueChange = { v -> app.workspace.update { it.copy(lyrics = v) } },
                placeholder = {
                    Text(
                        if (ws.mode == "text2music") "Lyrics. Leave empty and the LM writes them, or use [Instrumental]."
                        else "Lyrics for the new take, used as written (no LM pass in this mode).",
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                colors = glassFieldColors(),
                shape = RoundedCornerShape(12.dp),
                textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp),
            )

            // LoRA adapter (from the adapters folder), applies to every mode.
            val adapters = remember(ws.mode, doneCount) { app.models.adapters() }
            if (!flashOn && (adapters.isNotEmpty() || ws.adapter.isNotBlank())) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    DimText("LoRA")
                    Pill("None", ws.adapter.isBlank(), { app.workspace.update { it.copy(adapter = "") } })
                    (adapters + listOfNotNull(ws.adapter.takeIf { it.isNotBlank() && it !in adapters })).forEach { a ->
                        Pill(a.removeSuffix(".safetensors"), ws.adapter == a, { app.workspace.update { it.copy(adapter = a) } })
                    }
                }
                if (ws.adapter.isNotBlank()) {
                    DimText("LoRA weight: ${"%.2f".format(ws.adapterScale)}")
                    Slider(
                        value = ws.adapterScale,
                        onValueChange = { v -> app.workspace.update { it.copy(adapterScale = (v * 20).roundToInt() / 20f) } },
                        valueRange = 0f..2f,
                        colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                    )
                }
            }

            // 4. Action row
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (generating) {
                    val t = rememberInfiniteTransition(label = "pulse")
                    val a by t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
                    GradientButton(
                        "Generating...", onClick = {}, modifier = Modifier.weight(1f),
                        colors = listOf(p.accent.copy(alpha = a), p.purple.copy(alpha = a)),
                    )
                    GhostButton("✕ Cancel", onClick = { running?.let { app.queue.cancel(it.id) } }, color = p.red)
                } else {
                    val label = flash ?: if (doneCount > 0) "✓ Done — Generate Again" else "Generate Music"
                    GradientButton(label, onClick = { generate() }, modifier = Modifier.weight(1f))
                }
            }
            if (!flashOn && ws.mode == "text2music" && !settingsState.skipLm) {
                Pill(
                    "⏸ Pause after the Stage 1 draft", ws.pauseAfterDraft,
                    { app.workspace.update { it.copy(pauseAfterDraft = !it.pauseAfterDraft) } },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("🍺 BYOB", onClick = { openOverlay(Overlay.BYOB) }, modifier = Modifier.weight(1f))
                GhostButton("🧺 Batch", onClick = { openOverlay(Overlay.BATCH) }, modifier = Modifier.weight(1f))
                if (!flashOn) GhostButton(
                    if (formatting) "Formatting..." else "✨ Format",
                    onClick = { format() },
                    enabled = !formatting && !generating,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 5. Live timer card
        if (running != null) {
            Spacer(Modifier.height(10.dp))
            TimerCard(running.state as GenState.Running)
        }
        // Two-stage: the LM's draft waits here for Edit & Synthesize.
        if (draftJob != null) {
            Spacer(Modifier.height(10.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Text("📝 Stage 1 draft ready", color = p.text, fontWeight = FontWeight.SemiBold)
                DimText(draftJob.request.caption.take(120))
                GradientButton("Edit & Synthesize", onClick = { editingDraft = draftJob.id }, modifier = Modifier.fillMaxWidth())
            }
        }
        editingDraft?.let { id ->
            jobs.firstOrNull { it.id == id && it.state is GenState.Draft }?.let { j -> DraftEditor(j) { editingDraft = null } }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TimerCard(st: GenState.Running) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.startedAt) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val secs = ((now - st.startedAt) / 1000).coerceAtLeast(0)
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Waveform(Modifier.width(70.dp).height(34.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("${secs / 60}:${"%02d".format(secs % 60)}", color = p.accent, fontFamily = Mono,
                    fontSize = 26.sp, fontWeight = FontWeight.Bold)
                val stage = when {
                    st.stage.startsWith("Starting") || st.stage.startsWith("Loading") -> "Loading models..."
                    st.stage.startsWith("Composing") || st.stage.startsWith("Writing") -> "LM Planning..."
                    st.stage.startsWith("Synth") -> "Synthesizing..."
                    st.stage.startsWith("Decoding") -> "Decoding audio..."
                    else -> st.stage
                }
                Text(stage + (st.fraction?.let { "  ${(it * 100).toInt()}%" } ?: ""), color = p.text2, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun Waveform(modifier: Modifier) {
    val p = LocalPalette.current
    val t = rememberInfiniteTransition(label = "wave")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(7) { i ->
            val h by t.animateFloat(
                0.25f, 1f,
                infiniteRepeatable(tween(420 + i * 70, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "bar$i",
            )
            Box(Modifier.weight(1f).fillMaxHeightFraction(h).clip(RoundedCornerShape(2.dp)).background(p.accent))
        }
    }
}

private fun Modifier.fillMaxHeightFraction(f: Float): Modifier = this.then(Modifier.fillMaxHeight(f))

/** Fold the LM "format" result back into the workspace. */
private fun applyFormat(ws: io.github.uni404x64.synthkit404.data.Workspace, r: JsonObject): io.github.uni404x64.synthkit404.data.Workspace {
    fun s(k: String) = r[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    var g = ws.gen
    r["bpm"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.let { g = g.copy(bpm = it.toString()) }
    r["duration"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 }?.let { g = g.copy(duration = it.toInt().toString()) }
    s("keyscale")?.let { g = g.copy(keyScale = it) }
    s("timesignature")?.let { g = g.copy(timeSignature = it) }
    s("vocal_language")?.takeIf { it != "unknown" }?.let { g = g.copy(vocalLanguage = it) }
    return ws.copy(
        prompt = s("caption") ?: ws.caption(),
        activeTags = emptyList(),
        lyrics = s("lyrics") ?: ws.lyrics,
        gen = g,
    )
}

/** Which Flash slots have no GGUF in the model folder (scanned by general.architecture). */
internal fun flashMissing(): List<String> {
    val app = SynthKitApp.instance
    val local = app.models.localModels().map { it.name to io.github.uni404x64.synthkit404.models.GgufInfo.architecture(it.file) }
    return io.github.uni404x64.synthkit404.engine.FlashEngine.resolveSlots(local, app.settings.value)
        .filterValues { it == null }.keys.map { it.label }
}

/** "Model by ACE Music", shown while the Flash engine is picked (as acemusic.cpp's own UI does). */
@Composable
internal fun FlashAttribution(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val context = LocalContext.current
    Text(
        "Model by ACE Music",
        color = p.text3, fontSize = 11.sp,
        modifier = modifier.padding(top = 4.dp).clickable {
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://acemusic.ai")))
            }
        },
    )
}
