package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.pointerInput
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.Track
import io.github.uni404x64.synthkit404.player.Peaks
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono

/**
 * Which finished render is "new". [announce] runs once per finished job
 * (Shell keys it on the job id), so the now-playing bar and the Library
 * badge are driven by state, not by a one-shot popup that can be missed.
 */
object Results {
    /** Job id of the newest finished render, -1 before the first. */
    var latestId by mutableLongStateOf(-1L)
        private set

    /** Renders finished since Library was last opened. */
    var unseenInLibrary by mutableIntStateOf(0)
        private set

    fun announce(id: Long) {
        latestId = id
        if (Nav.tab != Tab.LIBRARY) unseenInLibrary++
    }

    fun librarySeen() { unseenInLibrary = 0 }
}

/**
 * Slim bar above the tabs: whatever is loaded in the player, on every tab.
 * Play, title, Save, Open. Tap the title or the chevron, or swipe up, for
 * the full player sheet, which has Share and Stop.
 */
@Composable
fun NowPlayingBar() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val player by app.player.ui.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(false) }
    val saveTo = rememberSaveTo()
    val track = player.track ?: run { sheet = false; return }
    val dur = player.durationMs.takeIf { it > 0 } ?: (track.seconds * 1000).toLong()
    val frac = if (dur > 0) (player.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.92f)))
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = { if (dy < -40f) sheet = true },
                ) { _, d -> dy += d }
            },
    ) {
        Row(Modifier.padding(start = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(p.accent).clickable { app.player.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (player.playing) "Pause" else "Play",
                    tint = if (p.light) Color.White else Color.Black,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).clickable { sheet = true }.padding(vertical = 8.dp)) {
                Text(track.title.ifBlank { "Untitled" }, color = p.text, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${mmss(player.positionMs)} / ${mmss(dur)}", color = p.text2, fontSize = 11.sp, fontFamily = Mono)
            }
            IconButton(onClick = { saveTo(track) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.SaveAlt, contentDescription = "Save song", tint = p.text2)
            }
            IconButton(onClick = { sheet = true }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.ExpandLess, contentDescription = "Open player", tint = p.text2)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.border)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.accent))
        }
    }
    if (sheet) PlayerSheet(track, onDismiss = { sheet = false })
}

/** The expanded player: big waveform scrubber, metadata, render time, share and the song's log. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(track: Track, onDismiss: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val player by app.player.ui.collectAsStateWithLifecycle()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val saveTo = rememberSaveTo()
    val peaks by produceState<FloatArray?>(null, track.audio) { value = Peaks.load(track.audio, Peaks.HI_RES) }
    val dur = player.durationMs.takeIf { it > 0 } ?: (track.seconds * 1000).toLong()
    val frac = if (dur > 0) (player.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.97f)),
        contentColor = p.text,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(track.title.ifBlank { "Untitled" }, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            val meta = trackMeta(track)
            if (meta.isNotBlank()) Text(meta, color = p.accent, fontFamily = Mono, fontSize = 13.sp)
            val pk = peaks
            if (pk != null) {
                WaveformScrubber(pk, frac, enabled = true, height = 96.dp,
                    onSeek = { f -> app.player.seekTo((f * dur).toLong()) })
            } else {
                Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
                    Text("Reading waveform…", color = p.text3, fontSize = 12.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${mmss(player.positionMs)} / ${mmss(dur)}", color = p.text2, fontFamily = Mono, fontSize = 12.sp,
                    modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(60.dp).clip(CircleShape).background(p.accent).clickable { app.player.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (player.playing) "Pause" else "Play",
                        tint = if (p.light) Color.White else Color.Black, modifier = Modifier.size(32.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            if (track.tookMs > 0) {
                val where = Backend.entries.firstOrNull { it.id == track.backend }?.label ?: track.backend.uppercase()
                DimText("Done in ${track.tookMs / 1000}s" + (if (where.isNotBlank()) " on $where" else ""), mono = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("💾 Save to…", onClick = { saveTo(track) }, modifier = Modifier.weight(1f))
                GhostButton("Share", onClick = { shareTrack(context, track) }, modifier = Modifier.weight(1f))
                GhostButton("Library", onClick = { Nav.tab = Tab.LIBRARY; onDismiss() }, modifier = Modifier.weight(1f))
            }
            GhostButton("■  Stop and close the player", onClick = { app.player.stop(); onDismiss() },
                color = p.text2, modifier = Modifier.fillMaxWidth())
            GenerationLogSection(track.dir)
        }
    }
}
