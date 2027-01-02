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
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

// Order on screen: New song first, then the three modes that start from a song.
private val MODES = listOf(
    "text2music" to "New song",
    "cover" to "Cover",
    "repaint" to "Repaint",
    "extend" to "Extend",
)
private val STRUCTURE = listOf("Verse", "Chorus", "Bridge", "Outro")
private const val INSTRUMENTAL = "[Instrumental]"

/**
 * Create: the song itself scrolls (mode, source song, description, lyrics,
 * a summary of Tune), and the actions sit pinned under it: whatever needs
 * attention (models, a Stage 1 draft, the song that's rendering), then
 * BYOB, Generate and the arrow for the other ways to generate. While a song
 * renders, Generate queues the next one.
 */
@Composable
fun WorkspaceCard(
    generating: Boolean,
    doneCount: Int,
    flash: String?,
    keyboardOpen: Boolean,
    openOverlay: (Overlay) -> Unit,
) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val running = jobs.lastOrNull { it.state is GenState.Running }
    val waiting = jobs.count { it.state is GenState.Queued }
    var formatting by remember { mutableStateOf(false) }
    var understanding by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<Long?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    // Lyrics set aside by No vocals, so switching it off brings them back.
    var lyricsBeforeNoVocals by rememberSaveable { mutableStateOf("") }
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
                toast("🔍 Style, lyrics and details filled in from the song")
            } catch (t: Throwable) {
                toast("Couldn't read the song: ${t.message ?: t.javaClass.simpleName}")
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
                toast("Flash needs: ${miss.joinToString()}. Import the GGUFs in Settings → Engine and models.")
                PhoneNav.startTab = PhoneNav.ENGINE
                Nav.tab = Tab.PHONE
                return
            }
            val req = ws.copy(mode = "text2music", adapter = "", pauseAfterDraft = false).toRequest()
            if (!app.settings.value.flashReuseCodes) io.github.uni404x64.synthkit404.engine.FlashEngine.problem(req)?.let { toast(it); return }
            app.queue.submit(req)
            if (generating) toast("Added to the queue")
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
        if (generating) toast("Added to the queue")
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
    // Draft first only means something when the planner runs on a new song.
    val draftPossible = !flashOn && ws.mode == "text2music" && !settingsState.skipLm
    val draftFirst = draftPossible && ws.pauseAfterDraft
    val noVocals = ws.lyrics.trim().equals(INSTRUMENTAL, ignoreCase = true)

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Mode switch: four equal parts. Flash only makes new songs.
            if (!flashOn) {
                ModeSwitch(ws.mode) { id -> app.workspace.update { it.copy(mode = id) } }
            } else {
                FlashAttribution()
            }

            // 2. Cover / Repaint / Extend: the source song, that mode's control, Understand.
            if (!flashOn && ws.mode != "text2music") {
                GlassCard(Modifier.fillMaxWidth()) {
                    val hint = when (ws.mode) {
                        "repaint" -> "The song you want to edit"
                        "cover" -> "The song to reinterpret in a new style"
                        else -> "We'll continue where it left off"
                    }
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, p.borderActive, RoundedCornerShape(12.dp))
                            .clickable(enabled = !importing) { picker.launch(arrayOf("audio/*")) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            val label = when {
                                importing -> "Loading..."
                                ws.sourcePath == null -> "🎵  Pick a song"
                                else -> ws.sourceName
                            }
                            Text(label, color = p.text, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            DimText(
                                if (ws.sourcePath == null) hint
                                else (if (ws.sourceSec > 0f) mmss((ws.sourceSec * 1000).toLong()) + " · " else "") + hint,
                            )
                        }
                        if (ws.sourcePath != null) Text("Change", color = p.accent, fontWeight = FontWeight.SemiBold)
                    }
                    when (ws.mode) {
                        "cover" -> {
                            Row {
                                Text("Wild new take", color = p.text2, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text("%.2f".format(ws.coverStrength), color = p.accent, fontFamily = Mono, fontSize = 12.sp)
                                Text("Close to the original", color = p.text2, fontSize = 12.sp,
                                    modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                            }
                            Slider(
                                value = ws.coverStrength,
                                onValueChange = { v -> app.workspace.update { it.copy(coverStrength = (v * 20).roundToInt() / 20f) } },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                            )
                        }
                        "repaint" -> GridRow {
                            GridField("Redo from (s)", ws.repaintStart, { v -> app.workspace.update { it.copy(repaintStart = v) } },
                                Modifier.weight(1f), numeric = true, placeholder = "0")
                            GridField("Redo until (s)", ws.repaintEnd, { v -> app.workspace.update { it.copy(repaintEnd = v) } },
                                Modifier.weight(1f), numeric = true, placeholder = "end")
                        }
                        "extend" -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf("15", "30", "60").forEach { sec ->
                                    Pill("+$sec s", ws.extendSec.trim() == sec, { app.workspace.update { it.copy(extendSec = sec) } })
                                }
                            }
                            GridField("Add seconds", ws.extendSec, { v -> app.workspace.update { it.copy(extendSec = v) } },
                                Modifier.fillMaxWidth(), numeric = true, placeholder = "30")
                        }
                    }
                    if (ws.sourcePath != null) {
                        GhostButton(
                            if (understanding) "Listening..." else "Fill in style and lyrics from this song",
                            onClick = { understand() },
                            enabled = !understanding && !generating,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // 3. The song's name (BYOB fills it in). Blank = named from the description.
            OutlinedTextField(
                value = ws.title,
                onValueChange = { v -> app.workspace.update { it.copy(title = v.take(80)) } },
                placeholder = { Text("Song name (BYOB names it, or type one)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = glassFieldColors(),
                shape = RoundedCornerShape(12.dp),
                textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            )

            // 4. Description, with Format beside the label and the tags under the box.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("What should it sound like?") {
                    if (!flashOn) SmallAction(
                        if (formatting) "Formatting..." else "Format",
                        enabled = !formatting && !generating,
                        onClick = { format() },
                    )
                }
                OutlinedTextField(
                    value = ws.prompt,
                    onValueChange = { v -> app.workspace.update { it.copy(prompt = v) } },
                    placeholder = {
                        Text(
                            if (flashOn) "A sentence or two: genre, mood, instruments, voice. A few tags is plenty."
                            else "Style, vibe, instruments. Your tags go in front automatically.",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    colors = glassFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = TextStyle(fontSize = 15.sp),
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill("+ Tags", false, { openOverlay(Overlay.TAGS) }, modifier = Modifier.defaultMinSize(minHeight = 44.dp))
                    ws.activeTags.forEach { tag ->
                        Pill("$tag  ×", true, { app.workspace.update { it.copy(activeTags = it.activeTags - tag) } },
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp))
                    }
                }
            }

            // 4. Lyrics, with No vocals beside the label and the section buttons under the box.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel("Lyrics") {
                    Pill("No vocals", noVocals, {
                        if (noVocals) {
                            val back = lyricsBeforeNoVocals
                            app.workspace.update { it.copy(lyrics = back) }
                            lyricsBeforeNoVocals = ""
                        } else {
                            lyricsBeforeNoVocals = ws.lyrics
                            app.workspace.update { it.copy(lyrics = INSTRUMENTAL) }
                        }
                    }, modifier = Modifier.defaultMinSize(minHeight = 44.dp))
                }
                OutlinedTextField(
                    value = ws.lyrics,
                    onValueChange = { v -> app.workspace.update { it.copy(lyrics = v) } },
                    placeholder = {
                        Text(
                            if (flashOn) "Leave empty for an instrumental. Sections like [Verse 1 - soft piano]."
                            else if (ws.mode == "text2music") "Leave empty and the app writes them."
                            else "Lyrics for the new take, used as written.",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    colors = glassFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    STRUCTURE.forEach { name ->
                        Pill("+ $name", false, {
                            val tag = "[$name]"
                            app.workspace.update {
                                val l = if (it.lyrics.trim().equals(INSTRUMENTAL, ignoreCase = true)) "" else it.lyrics
                                it.copy(lyrics = if (l.isEmpty() || l.endsWith("\n")) "$l$tag\n" else "$l\n$tag\n")
                            }
                        }, modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp), centered = true)
                    }
                }
            }

            // 5. What Tune will use. Tap to change it there.
            TuneSummary(ws.gen) { Nav.tab = Tab.TUNE }
            Spacer(Modifier.height(4.dp))
        }

        editingDraft?.let { id ->
            jobs.firstOrNull { it.id == id && it.state is GenState.Draft }?.let { j -> DraftEditor(j) { editingDraft = null } }
        }

        // Pinned actions. Hidden with the keyboard, like the tab bar.
        if (!keyboardOpen) {
            Column(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (missingModels.isNotEmpty()) {
                    AttentionCard(
                        title = "Models needed",
                        detail = "Missing: ${missingModels.joinToString { it.label }}. The Mobile Fast Pack is about 3.5 GB.",
                        titleColor = p.yellow,
                        action = "Get models",
                    ) {
                        PhoneNav.startTab = PhoneNav.MODELS
                        Nav.tab = Tab.PHONE
                    }
                }
                if (draftJob != null) {
                    AttentionCard(
                        title = "📝 Stage 1 draft ready",
                        detail = draftJob.request.caption.take(120),
                        action = "Edit & Synthesize",
                        primary = true,
                    ) { editingDraft = draftJob.id }
                }
                if (running != null) {
                    ProgressCard(running.state as GenState.Running, waiting, flash) { app.queue.cancel(running.id) }
                } else if (flash != null) {
                    Text(flash, color = p.text2, fontSize = 13.sp, fontStyle = FontStyle.Italic,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp))
                }
                if (menuOpen) {
                    GlassCard(Modifier.fillMaxWidth(), padding = 6.dp) {
                        MenuRow("One song", "Plan it and render it", selected = draftPossible && !draftFirst) {
                            app.workspace.update { it.copy(pauseAfterDraft = false) }
                            menuOpen = false
                        }
                        if (draftPossible) {
                            MenuRow("Draft first", "Edit the plan before it renders", selected = draftFirst) {
                                app.workspace.update { it.copy(pauseAfterDraft = true) }
                                menuOpen = false
                            }
                        }
                        MenuRow("Batch", "Queue 2 to 5 songs", selected = false) {
                            menuOpen = false
                            openOverlay(Overlay.BATCH)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GhostButton("🍺 BYOB", onClick = { openOverlay(Overlay.BYOB) }, modifier = Modifier.height(52.dp), color = p.yellow)
                    val label = when {
                        generating -> "Add to queue"
                        draftFirst -> "Generate draft"
                        else -> "Generate"
                    }
                    GradientButton(label, onClick = { menuOpen = false; generate() }, modifier = Modifier.weight(1f).height(52.dp))
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, p.accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .clickable(onClickLabel = "More ways to generate") { menuOpen = !menuOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (menuOpen) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "More ways to generate", tint = p.accent,
                        )
                    }
                }
            }
        }
    }
}

/** New song / Cover / Repaint / Extend as one bar of four equal parts. */
@Composable
private fun ModeSwitch(mode: String, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(p.surface.copy(alpha = 0.7f)).border(1.dp, p.border, shape).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MODES.forEach { (id, label) ->
            val on = mode == id
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (on) p.accent.copy(alpha = 0.18f) else Color.Transparent)
                    .then(if (on) Modifier.border(1.dp, p.accent, RoundedCornerShape(11.dp)) else Modifier)
                    .clickable { onPick(id) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) p.accent else p.text, fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** A field's label, with a small action at its right. */
@Composable
private fun FieldLabel(text: String, trailing: @Composable () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Text button at least 44 dp tall, for actions beside a label. */
@Composable
private fun SmallAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.defaultMinSize(minHeight = 44.dp, minWidth = 44.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) p.accent else p.text3, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** Length, Tempo, Key and Language as Tune has them; tapping opens Tune. */
@Composable
private fun TuneSummary(g: io.github.uni404x64.synthkit404.data.GenSettings, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val dur = g.duration.trim().toFloatOrNull()?.takeIf { it > 0f }
    val bpm = g.bpm.trim().toFloatOrNull()?.takeIf { it > 0f }
    val cells = listOf(
        "Length" to (dur?.let { mmss((it * 1000).toLong()) } ?: "Auto"),
        "Tempo" to (bpm?.let { "${it.roundToInt()}" } ?: "Auto"),
        "Key" to g.keyScale.trim().ifBlank { "Auto" },
        "Language" to g.vocalLanguage.trim().ifBlank { "Auto" },
    )
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).clip(shape).background(p.glass).border(1.dp, p.border, shape)
            .clickable(onClickLabel = "Open Tune", onClick = onOpen).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cells.forEach { (k, v) ->
            Column(Modifier.weight(if (k == "Key") 1.3f else 1f)) {
                Text(k, color = p.text2, fontSize = 11.sp)
                Text(v, color = p.text, fontFamily = Mono, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.accent)
    }
}

/** Something waiting on the person, in the pinned area: models to get, a draft to edit. */
@Composable
private fun AttentionCard(
    title: String,
    detail: String,
    action: String,
    titleColor: Color? = null,
    primary: Boolean = false,
    onAction: () -> Unit,
) {
    val p = LocalPalette.current
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Text(title, color = titleColor ?: p.text, fontWeight = FontWeight.SemiBold)
        if (detail.isNotBlank()) Text(detail, color = p.text2, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (primary) GradientButton(action, onClick = onAction, modifier = Modifier.fillMaxWidth())
        else GhostButton(action, onClick = onAction, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun MenuRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(detail, color = p.text2, fontSize = 12.sp)
        }
        if (selected) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = p.accent)
    }
}

/** The song that's rendering: timer, stage and percent, the queue, Cancel, and the trash talk. */
@Composable
private fun ProgressCard(st: GenState.Running, waiting: Int, flash: String?, onCancel: () -> Unit) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.startedAt) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val secs = ((now - st.startedAt) / 1000).coerceAtLeast(0)
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Waveform(Modifier.width(52.dp).height(30.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${secs / 60}:${"%02d".format(secs % 60)}", color = p.accent, fontFamily = Mono,
                        fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    // Flash stages carry their backend ("Decoding audio on CPU (pinned)").
                    val on = st.stage.substringAfter(" on ", "").ifBlank { null }?.let { " on $it" }.orEmpty()
                    val stage = when {
                        st.stage.startsWith("Starting") || st.stage.startsWith("Loading") -> "Loading models"
                        st.stage.startsWith("Composing") || st.stage.startsWith("Writing") -> "Planning$on"
                        st.stage.startsWith("Synth") -> "Rendering$on"
                        st.stage.startsWith("Decoding") -> "Decoding audio$on"
                        else -> st.stage
                    }
                    Text(stage + (st.fraction?.let { ", ${(it * 100).toInt()}%" } ?: ""), color = p.text2, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (waiting > 0) Text("$waiting more waiting", color = p.text2, fontSize = 12.sp)
            }
            GhostButton("Cancel", onClick = onCancel, color = p.red)
        }
        st.fraction?.let { f ->
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.border)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(0f, 1f)).background(p.accent))
            }
        }
        if (flash != null) Text(flash, color = p.text2, fontSize = 13.sp, fontStyle = FontStyle.Italic)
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
    val slots = io.github.uni404x64.synthkit404.engine.FlashEngine.resolveSlots(local, app.settings.value)
    return io.github.uni404x64.synthkit404.engine.FlashEngine.missingSlots(slots).map { it.label }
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
