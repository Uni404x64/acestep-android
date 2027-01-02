package io.github.uni404x64.synthkit404.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.LibraryItem
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.GenJob
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.player.Peaks
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Which songs the Library lists. */
object LibraryNav {
    const val ALL = 0
    const val STARRED = 1
    const val SESSION = 2
    var tab by mutableIntStateOf(ALL)
}

private enum class MorePage { MENU, RENAME, MY_WAY, PLAN, DETAILS }

/**
 * Library: one list. Filters on top, then the song that's rendering and the
 * queue, then the songs. Every row has Play and Star; tapping the title opens
 * the song (waveform, Save, Share, New take, More, Edit and make another).
 * No swipe-to-delete: Delete is last in More, with an Undo bar after it.
 * This session also lists the renders that failed, with Retry and the log.
 */
@Composable
fun HistoryPanel(onReapplied: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val items by app.library.items.collectAsStateWithLifecycle()
    val ui by app.ui.state.collectAsStateWithLifecycle()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val player by app.player.ui.collectAsStateWithLifecycle()
    // Re-read the library when a render ends any way (a cancelled or failed one leaves an entry too).
    val doneCount = jobs.count { it.state is GenState.Done || it.state is GenState.Failed || it.state is GenState.Cancelled }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf<LibraryItem?>(null) }
    var undo by remember { mutableStateOf<LibraryItem?>(null) }
    val scope = rememberCoroutineScope()
    val saveTo = rememberSaveTo()
    LaunchedEffect(doneCount) { app.library.refresh() }
    // Undo window: after it closes (or on the next delete), the trash is emptied for good.
    LaunchedEffect(undo) {
        if (undo != null) { delay(6000); undo = null } else app.library.purgeTrash()
    }

    fun delete(item: LibraryItem) {
        scope.launch {
            app.library.softDelete(item)
            if (app.player.ui.value.track?.audio == item.track.audio) app.player.stop()
        }
        undo = item
    }

    fun newTake(item: LibraryItem) {
        if (item.canRerender) {
            val (req, preset) = item.rerenderJob()
            app.queue.submit(req, preset = preset)
            Toast.makeText(context, "New take queued (new seed, same plan)", Toast.LENGTH_SHORT).show()
        } else if (item.canFlashRerender) {
            submitFlashTake(item, steps = 0, dit = "")
            Toast.makeText(context, "New take queued (same plan, codes and seeds)", Toast.LENGTH_SHORT).show()
        }
    }

    val running = jobs.lastOrNull { it.state is GenState.Running }
    val queued = jobs.filter { it.state is GenState.Queued }
    val sessionDirs = jobs.mapNotNull { (it.state as? GenState.Done)?.track?.dir?.absolutePath }.toSet()
    val failed = jobs.filter { it.state is GenState.Failed }.asReversed()
    val songs = when (LibraryNav.tab) {
        LibraryNav.STARRED -> items.filter { it.id in ui.favoriteTracks }
        LibraryNav.SESSION -> items.filter { it.track.dir.absolutePath in sessionDirs }
        else -> items
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("All songs", LibraryNav.tab == LibraryNav.ALL, { LibraryNav.tab = LibraryNav.ALL },
                modifier = Modifier.defaultMinSize(minHeight = 44.dp))
            Pill("Starred", LibraryNav.tab == LibraryNav.STARRED, { LibraryNav.tab = LibraryNav.STARRED },
                modifier = Modifier.defaultMinSize(minHeight = 44.dp))
            Pill("This session", LibraryNav.tab == LibraryNav.SESSION, { LibraryNav.tab = LibraryNav.SESSION },
                modifier = Modifier.defaultMinSize(minHeight = 44.dp))
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (running != null || queued.isNotEmpty()) {
                item(key = "queue") {
                    QueueCard(running, queued.size) { running?.let { app.queue.cancel(it.id) } ?: queued.firstOrNull()?.let { app.queue.cancel(it.id) } }
                }
            }
            if (LibraryNav.tab == LibraryNav.SESSION) {
                items(failed, key = { "failed-${it.id}" }) { job -> FailedJobCard(job) }
                jobs.lastOrNull { it.state is GenState.Draft }?.let { d ->
                    item(key = "draft-${d.id}") {
                        GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                            Text("📝 Stage 1 draft ready", color = p.text, fontWeight = FontWeight.SemiBold)
                            DimText("Edit & Synthesize it on Create.")
                            GhostButton("Open Create", onClick = { Nav.tab = Tab.CREATE }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            if (songs.isEmpty() && failed.isEmpty() && running == null && queued.isEmpty()) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when (LibraryNav.tab) {
                                LibraryNav.STARRED -> "No starred songs yet."
                                LibraryNav.SESSION -> "Nothing rendered since the app opened."
                                else -> "No songs yet."
                            },
                            color = p.text2, fontSize = 16.sp,
                        )
                        DimText(if (LibraryNav.tab == LibraryNav.STARRED) "Tap the star on a song to keep it here." else "Generate something!")
                    }
                }
            }
            items(songs, key = { it.id }) { item ->
                if (item.stopped) {
                    StoppedRow(item, onEdit = {
                        app.workspace.update { item.toWorkspace(it) }
                        Toast.makeText(context, "Loaded into Create", Toast.LENGTH_SHORT).show()
                        onReapplied()
                    }, onDelete = { delete(item) })
                    return@items
                }
                val fav = item.id in ui.favoriteTracks
                val open = expanded == item.id
                val mine = player.track?.audio == item.track.audio
                SongRow(
                    item = item,
                    open = open,
                    playing = mine && player.playing,
                    dimmed = item.id in ui.listenedTracks && !open,
                    starred = fav,
                    onToggleOpen = { expanded = if (open) null else item.id },
                    onPlay = {
                        if (mine) app.player.toggle() else {
                            app.player.play(item.track)
                            app.ui.update { it.copy(listenedTracks = it.listenedTracks + item.track.dir.name) }
                        }
                    },
                    onStar = {
                        app.ui.update {
                            it.copy(favoriteTracks = if (fav) it.favoriteTracks - item.id else it.favoriteTracks + item.id)
                        }
                    },
                    onSave = { saveTo(item.track) },
                    onShare = { shareTrack(context, item.track) },
                    onNewTake = if (item.canRerender || item.canFlashRerender) ({ newTake(item) }) else null,
                    onMore = { more = item },
                    onEdit = {
                        app.workspace.update { item.toWorkspace(it) }
                        Toast.makeText(context, "Loaded into Create", Toast.LENGTH_SHORT).show()
                        onReapplied()
                    },
                )
            }
        }
        undo?.let { item ->
            GlassCard(Modifier.fillMaxWidth().padding(12.dp), padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Deleted \"${item.track.title.take(40)}\"", color = p.text, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = {
                        undo = null
                        scope.launch { app.library.undoDelete(item.id) }
                    }, modifier = Modifier.defaultMinSize(minHeight = 44.dp)) { Text("Undo", color = p.accent, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }

    more?.let { item ->
        MoreDialog(
            item = item,
            onClose = { more = null },
            onNewTake = if (item.canRerender || item.canFlashRerender) ({ newTake(item); more = null }) else null,
            onDelete = { more = null; expanded = null; delete(item) },
        )
    }
}

/** The song that's rendering and how many wait behind it. */
@Composable
private fun QueueCard(running: GenJob?, waiting: Int, onCancel: () -> Unit) {
    val p = LocalPalette.current
    val st = running?.state as? GenState.Running
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (st == null) "Waiting to start" else "Rendering now" + (st.fraction?.let { ", ${(it * 100).toInt()}%" } ?: ""),
                    color = p.text, fontWeight = FontWeight.Bold,
                )
                val title = running?.request?.caption?.take(40)?.ifBlank { null } ?: "Next song"
                Text(title + if (waiting > 0) ", then $waiting more" else "", color = p.text2, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GhostButton("Cancel", onClick = onCancel, color = p.red)
        }
        st?.fraction?.let { f ->
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.border)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(0f, 1f)).background(p.accent))
            }
        }
    }
}

/** One song: Play, title and details, Star. Open, it adds the waveform and its actions. */
@Composable
private fun SongRow(
    item: LibraryItem,
    open: Boolean,
    playing: Boolean,
    dimmed: Boolean,
    starred: Boolean,
    onToggleOpen: () -> Unit,
    onPlay: () -> Unit,
    onStar: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onNewTake: (() -> Unit)?,
    onMore: () -> Unit,
    onEdit: () -> Unit,
) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    GlassCard(Modifier.fillMaxWidth().alpha(if (dimmed) 0.6f else 1f), padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (open || playing) p.accent else p.surface2)
                    .clickable(onClickLabel = if (playing) "Pause" else "Play", onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = if (open || playing) (if (p.light) Color.White else Color.Black) else p.accent,
                )
            }
            Column(
                Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).clickable(onClickLabel = "Open song", onClick = onToggleOpen)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(item.track.title.ifBlank { "Untitled" }, color = p.text, fontWeight = FontWeight.SemiBold,
                    maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        item.track.seconds.takeIf { it > 0 }?.let { mmss((it * 1000).toLong()) },
                        item.track.bpm.takeIf { it > 0 }?.let { "$it BPM" },
                        item.track.keyScale.takeIf { it.isNotBlank() },
                    ).joinToString(" · ").ifBlank { stamp(item.track.createdAt) },
                    color = p.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = if (starred) "Unstar" else "Star", onClick = onStar),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (starred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = if (starred) "Starred" else "Star",
                    tint = if (starred) p.yellow else p.text2,
                )
            }
        }
        if (open) {
            val player by app.player.ui.collectAsStateWithLifecycle()
            val mine = player.track?.audio == item.track.audio
            val peaks by produceState<FloatArray?>(null, item.track.audio) { value = Peaks.load(item.track.audio) }
            val dur = if (mine && player.durationMs > 0) player.durationMs else (item.track.seconds * 1000).toLong()
            val frac = if (mine && dur > 0) (player.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
            peaks?.let { pk ->
                // Seeks only the loaded song; with no swipe-to-delete, a drag on any other song does nothing.
                WaveformScrubber(pk, frac, enabled = mine, height = 56.dp, onSeek = { f -> app.player.seekTo((f * dur).toLong()) })
            }
            Text("${mmss(if (mine) player.positionMs else 0)} / ${mmss(dur)}", color = p.text2, fontFamily = Mono, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Rounded.SaveAlt, "Save", Modifier.weight(1f), onSave)
                ActionTile(Icons.Rounded.Share, "Share", Modifier.weight(1f), onShare)
                if (onNewTake != null) ActionTile(Icons.Rounded.Refresh, "New take", Modifier.weight(1f), onNewTake)
                ActionTile(Icons.Rounded.MoreHoriz, "More", Modifier.weight(1f), onMore)
            }
            GhostButton("✎  Edit and make another", onClick = onEdit, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ActionTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier.defaultMinSize(minHeight = 64.dp).clip(themedShape(12.dp)).background(p.surface2)
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = p.accent)
        Text(label, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * More, for one song: New take my way (Flash steps and DiT), Copy prompt,
 * Share recipe, Plan and score, Details and log, then Delete on its own.
 * Rows that don't apply to the song are hidden.
 */
@Composable
private fun MoreDialog(item: LibraryItem, onClose: () -> Unit, onNewTake: (() -> Unit)?, onDelete: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var page by remember(item.id) { mutableStateOf(MorePage.MENU) }
    val title = when (page) {
        MorePage.MENU -> item.track.title.ifBlank { "Untitled" }
        MorePage.RENAME -> "Rename"
        MorePage.MY_WAY -> "New take, my way"
        MorePage.PLAN -> "Plan and score"
        MorePage.DETAILS -> "Details and log"
    }
    PanelDialog(title, onClose = { if (page == MorePage.MENU) onClose() else page = MorePage.MENU }) {
        when (page) {
            MorePage.MENU -> {
                if (onNewTake != null) MoreRow("New take", if (item.isFlash) "Same plan, codes and seeds" else "New seed, same plan", onClick = onNewTake)
                if (item.canFlashRerender) MoreRow("New take, my way", "Pick the steps and sound model") { page = MorePage.MY_WAY }
                if (item.isFlash && (item.canFlashRerender || java.io.File(item.track.dir, io.github.uni404x64.synthkit404.engine.Hybrid.SEMANTIC_FILE).isFile)) {
                    MoreRow("Re-render (Hybrid)", "Its 25 Hz codes through your YuE2 GGUFs, as a new song") {
                        val app = SynthKitApp.instance
                        if (!app.queue.hybridModels.ready) {
                            Toast.makeText(context, "Add your YuE2 GGUFs first: Engine and models → Hybrid renderer", Toast.LENGTH_LONG).show()
                            PhoneNav.startTab = PhoneNav.ENGINE
                            Nav.tab = Tab.PHONE
                        } else {
                            app.queue.submitHybrid(item.track.dir, item.track.title, item.caption, item.lyrics, item.seed)
                            Toast.makeText(context, "Re-render (Hybrid) added to the queue", Toast.LENGTH_SHORT).show()
                        }
                        onClose()
                    }
                }
                MoreRow("Rename", "Shown in the Library and used as the file name") { page = MorePage.RENAME }
                MoreRow("Copy prompt", null) {
                    copyPlain(context, item.caption)
                    Toast.makeText(context, "Prompt copied", Toast.LENGTH_SHORT).show()
                }
                MoreRow("Share recipe", "Everything needed to remake this song") { shareRecipe(context, item) }
                if (item.flashPlan.isNotBlank() || item.flashScore.isNotBlank()) MoreRow("Plan and score", null) { page = MorePage.PLAN }
                MoreRow("Details and log", "Seed, engine, render time") { page = MorePage.DETAILS }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                Spacer(Modifier.height(6.dp))
                MoreRow("Delete", null, color = p.red, onClick = onDelete)
            }
            MorePage.RENAME -> {
                var name by remember(item.id) { mutableStateOf(item.songTitle) }
                GridField("Song name", name, { name = it.take(80) }, Modifier.fillMaxWidth(), placeholder = "Leave empty to use the description")
                GradientButton("Save name", onClick = {
                    // Outlives the dialog, which closes right away.
                    val n = name
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                        runCatching { SynthKitApp.instance.library.rename(item, n) }
                    }
                    Toast.makeText(context, "Renamed", Toast.LENGTH_SHORT).show()
                    onClose()
                }, modifier = Modifier.fillMaxWidth())
            }
            MorePage.MY_WAY -> FlashTakeControls(item) { onClose() }
            MorePage.PLAN -> {
                if (item.flashPlan.isNotBlank()) DimText(item.flashPlan.take(2000), mono = true)
                if (item.flashScore.isNotBlank()) DimText(item.flashScore.take(4000), mono = true)
            }
            MorePage.DETAILS -> {
                KeyValue("Made", stamp(item.track.createdAt))
                KeyValue("Seed", item.seed.toString())
                if (item.fingerprint.isNotEmpty()) KeyValue("Fingerprint", item.fingerprint)
                if (item.isFlash && item.flashReplay != null) KeyValue("Description", if (item.request["use_cot_caption"]?.toString() == "false") "Kept as written" else "Rewritten by Flash")
                item.request["inference_steps"]?.let { KeyValue("Steps", it.toString()) }
                if (item.track.backend.isNotBlank()) KeyValue("Engine", item.track.backend.uppercase())
                if (item.track.tookMs > 0) KeyValue("Render time", "${item.track.tookMs / 1000}s")
                if (item.uiTags.isNotEmpty()) KeyValue("Tags", item.uiTags.joinToString(", "))
                if (item.lyrics.isNotBlank()) {
                    androidx.compose.foundation.text.selection.SelectionContainer { DimText(item.lyrics.take(600), mono = true) }
                }
                GenerationLogSection(item.track.dir)
            }
        }
    }
}

@Composable
private fun MoreRow(title: String, detail: String?, color: Color? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).clip(themedShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, color = color ?: p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        if (detail != null) Text(detail, color = p.text2, fontSize = 12.sp)
    }
}

/** Flash re-render from the saved replay: same plan, score, codes and seeds; only the DiT steps (and the DiT file) change. */
private fun submitFlashTake(item: LibraryItem, steps: Int, dit: String) {
    val app = SynthKitApp.instance
    val replay = item.flashReplay ?: return
    val req = io.github.uni404x64.synthkit404.engine.CreateRequest(
        caption = item.caption,
        lyrics = item.lyrics,
        steps = steps,
        format = item.request["output_format"]?.toString()?.trim('"') ?: "mp3",
        uiPrompt = item.uiPrompt,
        uiTags = item.uiTags,
    )
    val current = app.settings.value.flashDit
    app.queue.submit(req, flashReplay = replay, flashDit = dit.takeIf { it.isNotBlank() && it != current })
}

/** Steps and DiT for a Flash new take (no LM: same codes and seeds). */
@Composable
private fun FlashTakeControls(item: LibraryItem, onQueued: () -> Unit) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val replay = item.flashReplay ?: return
    val current = replay["steps"]?.toString()?.toIntOrNull()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    // Local Flash DiT files (any quant): the new take can swap the DiT, never the LM.
    val dits = remember(item.id) {
        app.models.localModels()
            .filter { io.github.uni404x64.synthkit404.models.GgufInfo.architecture(it.file) == io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DIT.arch }
            .map { it.name }.sorted()
    }
    val made = item.flashDit
    var dit by remember(item.id) { mutableStateOf(settings.flashDit.ifBlank { dits.firstOrNull().orEmpty() }) }
    DimText("No LM pass: same codes and seeds" + (current?.let { ", made with $it steps" } ?: "") +
        (if (made.isNotBlank()) " on $made" else "") + ".")
    if (dits.size > 1) {
        DimText("Sound model (DiT)")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dits.forEach { n -> Pill(n.removeSuffix(".gguf"), dit == n, { dit = n }) }
        }
    }
    DimText("Steps")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0, 4, 8, 16, 32, 50).forEach { n ->
            Pill(if (n == 0) "Same steps" else "$n steps", false, {
                submitFlashTake(item, n, dit)
                Toast.makeText(context, "Flash new take queued", Toast.LENGTH_SHORT).show()
                onQueued()
            })
        }
    }
}

/** A render that was cancelled or failed: kept in the Library for its log, with Edit and try again. */
@Composable
private fun StoppedRow(item: LibraryItem, onEdit: () -> Unit, onDelete: () -> Unit) {
    val p = LocalPalette.current
    val cancelled = item.status == io.github.uni404x64.synthkit404.engine.STATUS_CANCELLED
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Text(item.track.title, color = p.text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val took = item.track.tookMs / 1000
        Text(
            (if (cancelled) "Cancelled" else "Failed") + " · " + stamp(item.track.createdAt) +
                (if (took > 0) " · after ${took / 60}:${"%02d".format(took % 60)}" else ""),
            color = if (cancelled) p.text2 else p.red, fontSize = 13.sp,
        )
        if (!cancelled && item.error.isNotBlank()) Text(item.error, color = p.text2, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        GenerationLogSection(item.track.dir)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Edit and try again", onClick = onEdit, modifier = Modifier.weight(1f))
            GhostButton("Delete", onClick = onDelete, color = p.red)
        }
    }
}

/** A render that failed this session: the error, Retry (on CPU / OpenCL), Show log and Copy log. */
@Composable
private fun FailedJobCard(job: GenJob) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val st = job.state as? GenState.Failed ?: return
    var showLog by remember(job.id) { mutableStateOf(false) }
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Text(job.request.caption, color = p.text, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(st.message, color = p.red)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Retry", onClick = { app.queue.retry(job, onCpu = false) }, modifier = Modifier.weight(1f))
            if (job.backend != Backend.CPU) {
                GhostButton("Retry on CPU", onClick = { app.queue.retry(job, onCpu = true) }, modifier = Modifier.weight(1f))
            }
            if (job.backend == Backend.HEXAGON) {
                GhostButton("Retry on OpenCL", onClick = { app.queue.retryOn(job, Backend.OPENCL) }, modifier = Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(if (showLog) "Hide log" else "Show log", onClick = { showLog = !showLog }, modifier = Modifier.weight(1f))
            GhostButton("Copy log", onClick = {
                copyPlain(context, st.message + "\n\n" + st.diagnostics)
                Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
            })
        }
        if (showLog) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(st.diagnostics, color = p.text2, fontFamily = Mono, fontSize = 11.sp, lineHeight = 13.sp)
            }
        }
    }
}

private fun stamp(ms: Long): String = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))
