package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.LibraryItem
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Which half of the 🎵 panel shows: 0 = this session, 1 = all songs. */
object LibraryNav {
    var tab by mutableIntStateOf(1)
}

/** 🎵 Library: this session's renders (was the 📊 Output panel) plus every saved song. */
@Composable
fun HistoryPanel(onReapplied: () -> Unit) {
    val app = SynthKitApp.instance
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val session = jobs.size
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (session > 0) "This session ($session)" else "This session", LibraryNav.tab == 0, { LibraryNav.tab = 0 })
            Pill("All songs", LibraryNav.tab == 1, { LibraryNav.tab = 1 })
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
            if (LibraryNav.tab == 0) OutputPanel() else LibraryPanel(onReapplied)
        }
    }
}

/** Every saved render, newest first. Played tracks dim; stars never expand a card. Swipe a card to delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPanel(onReapplied: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val items by app.library.items.collectAsStateWithLifecycle()
    val ui by app.ui.state.collectAsStateWithLifecycle()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val doneCount = jobs.count { it.state is GenState.Done }
    var expanded by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<LibraryItem?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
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

    if (items.isEmpty() && undo == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No songs yet.", color = p.text2, fontSize = 16.sp)
            DimText("Generate something!")
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }) { item ->
            val fav = item.id in ui.favoriteTracks
            val listened = item.id in ui.listenedTracks
            val open = expanded == item.id
            val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
                if (v != SwipeToDismissBoxValue.Settled) delete(item)
                v != SwipeToDismissBoxValue.Settled
            })
            SwipeToDismissBox(
                state = swipe,
                enableDismissFromStartToEnd = true,
                enableDismissFromEndToStart = true,
                backgroundContent = {
                    // Red only while a swipe is actually moving the card; at rest the
                    // translucent card would otherwise tint every song red (Uni's T-sweep, item 7).
                    if (swipe.dismissDirection != SwipeToDismissBoxValue.Settled) Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(p.red.copy(alpha = 0.25f))
                            .padding(horizontal = 20.dp),
                        contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
                    ) { Text("🗑 Delete", color = p.red, fontWeight = FontWeight.SemiBold) }
                },
            ) {
            GlassCard(Modifier.fillMaxWidth().alpha(if (listened && !open) 0.55f else 1f), padding = 12.dp) {
                Row(
                    Modifier.fillMaxWidth().clickable { expanded = if (open) null else item.id },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.track.title, color = p.text, fontWeight = FontWeight.SemiBold,
                            maxLines = if (open) 4 else 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                stamp(item.track.createdAt),
                                trackMeta(item.track).ifBlank { null },
                                item.track.tookMs.takeIf { it > 0 }?.let { "rendered in ${it / 1000}s" },
                            ).joinToString(" · "),
                            color = p.text2, fontSize = 12.sp, fontFamily = Mono,
                        )
                    }
                    TextButton(
                        onClick = {
                            app.ui.update {
                                it.copy(favoriteTracks = if (fav) it.favoriteTracks - item.id else it.favoriteTracks + item.id)
                            }
                        },
                        modifier = Modifier.size(48.dp),
                    ) { Text(if (fav) "★" else "☆", color = if (fav) p.yellow else p.text3, fontSize = 22.sp) }
                }
                if (open) {
                    PlayerRow(item.track)
                    KeyValue("Seed", item.seed.toString())
                    item.request["inference_steps"]?.let { KeyValue("Steps", it.toString()) }
                    if (item.track.backend.isNotBlank()) KeyValue("Engine", item.track.backend.uppercase())
                    if (item.uiTags.isNotEmpty()) KeyValue("Tags", item.uiTags.joinToString(", "))
                    if (item.lyrics.isNotBlank()) {
                        DimText(item.lyrics.take(600), mono = true)
                    }
                    if (item.isFlash) FlashLibrarySection(item)
                    GenerationLogSection(item.track.dir)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("Copy Prompt", onClick = {
                            copyPlain(context, item.caption)
                            Toast.makeText(context, "Prompt copied", Toast.LENGTH_SHORT).show()
                        }, modifier = Modifier.weight(1f))
                        GhostButton("Reapply Settings", onClick = {
                            app.workspace.update { item.toWorkspace(it) }
                            Toast.makeText(context, "Loaded into the workspace", Toast.LENGTH_SHORT).show()
                            onReapplied()
                        }, modifier = Modifier.weight(1f))
                    }
                    if (item.canRerender) {
                        GhostButton("🔁 Re-render (new seed, no LM pass)", onClick = {
                            val (req, preset) = item.rerenderJob()
                            app.queue.submit(req, preset = preset)
                            Toast.makeText(context, "Re-render queued", Toast.LENGTH_SHORT).show()
                        }, modifier = Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("💾 Save to…", onClick = { saveTo(item.track) }, modifier = Modifier.weight(1f))
                        GhostButton("Share audio", onClick = { shareTrack(context, item.track) }, modifier = Modifier.weight(1f))
                    }
                    GhostButton("Share recipe", onClick = { shareRecipe(context, item) }, modifier = Modifier.fillMaxWidth())
                    GhostButton("🗑 Delete", onClick = { delete(item) }, color = p.red, modifier = Modifier.fillMaxWidth())
                }
            }
            }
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
                }) { Text("Undo", color = p.accent, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    }

}

private fun stamp(ms: Long): String = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))

/**
 * Flash tracks: the plan and ABC score the LM wrote (collapsible), and a
 * re-render from the saved replay request: same plan, score, music codes and
 * seeds, so the LM never runs; only the DiT steps change.
 */
@Composable
private fun FlashLibrarySection(item: io.github.uni404x64.synthkit404.data.LibraryItem) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    var show by remember(item.id) { mutableStateOf(false) }
    if (item.flashPlan.isNotBlank() || item.flashScore.isNotBlank()) {
        GhostButton(if (show) "Hide plan / ABC score" else "Plan / ABC score", onClick = { show = !show }, modifier = Modifier.fillMaxWidth())
        if (show) {
            if (item.flashPlan.isNotBlank()) DimText(item.flashPlan.take(2000), mono = true)
            if (item.flashScore.isNotBlank()) DimText(item.flashScore.take(4000), mono = true)
        }
    }
    val replay = item.flashReplay
    if (item.canFlashRerender && replay != null) {
        val current = replay["steps"]?.toString()?.toIntOrNull()
        val settings by app.settings.state.collectAsStateWithLifecycle()
        // Local Flash DiT files (any quant): the re-render can swap the DiT, never the LM.
        val dits = remember(item.id) {
            app.models.localModels()
                .filter { io.github.uni404x64.synthkit404.models.GgufInfo.architecture(it.file) == io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DIT.arch }
                .map { it.name }.sorted()
        }
        val made = item.flashDit
        var dit by remember(item.id) { mutableStateOf(settings.flashDit.ifBlank { dits.firstOrNull().orEmpty() }) }
        DimText("🔁 Re-render this song (no LM, same codes and seeds)" + (current?.let { ", now $it steps" } ?: "") +
            (if (made.isNotBlank()) ", made with $made" else ""))
        if (dits.size > 1) {
            DimText("DiT for the re-render")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dits.forEach { n -> Pill(n.removeSuffix(".gguf"), dit == n, { dit = n }) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 4, 8, 16, 32, 50).forEach { n ->
                Pill(if (n == 0) "Same steps" else "$n steps", false, {
                    val req = io.github.uni404x64.synthkit404.engine.CreateRequest(
                        caption = item.caption,
                        lyrics = item.lyrics,
                        steps = n,
                        format = item.request["output_format"]?.toString()?.trim('"') ?: "mp3",
                        uiPrompt = item.uiPrompt,
                        uiTags = item.uiTags,
                    )
                    app.queue.submit(req, flashReplay = replay, flashDit = dit.takeIf { it.isNotBlank() && it != settings.flashDit })
                    Toast.makeText(context, "Flash re-render queued", Toast.LENGTH_SHORT).show()
                })
            }
        }
    }
}
