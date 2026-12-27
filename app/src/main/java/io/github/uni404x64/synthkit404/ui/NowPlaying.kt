package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import io.github.uni404x64.synthkit404.engine.GenJob
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono

/**
 * Which finished render is "new". [announce] runs once per finished job
 * (Shell keys it on the job id), so the result card and the now-playing bar
 * are driven by state, not by a one-shot popup that can be missed.
 */
object Results {
    /** Job id of the newest finished render, -1 before the first. */
    var latestId by mutableLongStateOf(-1L)
        private set

    /** Result card on Create was closed for this job id. */
    var dismissedId by mutableLongStateOf(-1L)

    /** Renders finished since Library was last opened. */
    var unseenInLibrary by mutableIntStateOf(0)
        private set

    fun announce(id: Long) {
        latestId = id
        if (Nav.tab != Tab.LIBRARY) unseenInLibrary++
    }

    fun librarySeen() { unseenInLibrary = 0 }
}

/** The newest finished job of this session, if its card hasn't been closed. */
@Composable
fun latestResult(): GenJob? {
    val jobs by SynthKitApp.instance.queue.jobs.collectAsStateWithLifecycle()
    val job = jobs.lastOrNull { it.state is GenState.Done } ?: return null
    return job.takeIf { it.id != Results.dismissedId }
}

/** Top of Create: the track that just finished, ready to play and share. */
@Composable
fun ResultCard(job: GenJob) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val st = job.state as? GenState.Done ?: return
    GlassCard(Modifier.fillMaxWidth().border(1.dp, p.green.copy(alpha = 0.6f), RoundedCornerShape(16.dp))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("✓ Your track is ready", color = p.green, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    st.track.title.ifBlank { job.request.caption },
                    color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                )
            }
            IconButton(onClick = { Results.dismissedId = job.id }) {
                Icon(Icons.Rounded.Close, contentDescription = "Hide", tint = p.text3)
            }
        }
        val meta = trackMeta(st.track)
        if (meta.isNotBlank()) Text(meta, color = p.accent, fontFamily = Mono, fontSize = 12.sp)
        PlayerRow(st.track)
        DimText("Done in ${st.tookMs / 1000}s on ${job.backend.label}", mono = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Share / Save", onClick = { shareTrack(context, st.track) }, modifier = Modifier.weight(1f))
            GhostButton("Library", onClick = { Nav.tab = Tab.LIBRARY }, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Slim bar above the tabs: whatever is loaded in the player, on every tab.
 * Tap the title to open Library; ✕ stops playback and hides it.
 */
@Composable
fun NowPlayingBar() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val player by app.player.ui.collectAsStateWithLifecycle()
    val track = player.track ?: return
    val dur = player.durationMs.takeIf { it > 0 } ?: (track.seconds * 1000).toLong()
    val frac = if (dur > 0) (player.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.92f)))
            .border(1.dp, p.border, RoundedCornerShape(14.dp)),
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
            Column(Modifier.weight(1f).clickable { Nav.tab = Tab.LIBRARY }.padding(vertical = 8.dp)) {
                Text(track.title.ifBlank { "Untitled" }, color = p.text, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${mmss(player.positionMs)} / ${mmss(dur)}", color = p.text2, fontSize = 11.sp, fontFamily = Mono)
            }
            val context = LocalContext.current
            IconButton(onClick = { shareTrack(context, track) }) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = p.text2)
            }
            IconButton(onClick = { Nav.tab = Tab.LIBRARY }) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = "Library", tint = p.text2)
            }
            IconButton(onClick = { app.player.stop() }) {
                Icon(Icons.Rounded.Close, contentDescription = "Stop", tint = p.text3)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.border)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.accent))
        }
    }
}
