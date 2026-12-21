package io.github.uni404x64.synthkit404.ui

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
import androidx.compose.material3.AlertDialog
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

/** Every saved render, newest first. Played tracks dim; stars never expand a card. */
@Composable
fun LibraryPanel(onReapplied: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val items by app.library.items.collectAsStateWithLifecycle()
    val ui by app.ui.state.collectAsStateWithLifecycle()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val doneCount = jobs.count { it.state is GenState.Done }
    var expanded by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<LibraryItem?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(doneCount) { app.library.refresh() }

    if (items.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No songs yet.", color = p.text2, fontSize = 16.sp)
            DimText("Generate something!")
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }) { item ->
            val fav = item.id in ui.favoriteTracks
            val listened = item.id in ui.listenedTracks
            val open = expanded == item.id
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("Share", onClick = { shareTrack(context, item.track) }, modifier = Modifier.weight(1f))
                        GhostButton("🗑 Delete", onClick = { confirmDelete = item }, color = p.red, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this track?") },
            text = { Text("\"${item.track.title.take(60)}\" and its saved settings will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { app.library.delete(item) }
                    app.ui.update {
                        it.copy(favoriteTracks = it.favoriteTracks - item.id, listenedTracks = it.listenedTracks - item.id)
                    }
                    confirmDelete = null
                }) { Text("Delete", color = p.red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun stamp(ms: Long): String = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))
