package io.github.uni404x64.synthkit404.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.Track
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono

fun mmss(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "${s / 60}:${"%02d".format(s % 60)}"
}

/** Inline Media3 player row: play/pause, scrubber, time. */
@Composable
fun PlayerRow(track: Track) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val player by app.player.ui.collectAsStateWithLifecycle()
    val mine = player.track?.audio == track.audio
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(p.accent)
                .clickable {
                    if (mine) app.player.toggle() else {
                        app.player.play(track)
                        app.ui.update { it.copy(listenedTracks = it.listenedTracks + track.dir.name) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(if (mine && player.playing) "❚❚" else "▶", color = if (p.light) Color.White else Color.Black, fontSize = 16.sp)
        }
        Column(Modifier.weight(1f).padding6()) {
            val dur = if (mine && player.durationMs > 0) player.durationMs else (track.seconds * 1000).toLong()
            Slider(
                value = if (mine) player.positionMs.toFloat().coerceAtMost(dur.toFloat().coerceAtLeast(1f)) else 0f,
                onValueChange = { if (mine) app.player.seekTo(it.toLong()) },
                valueRange = 0f..dur.toFloat().coerceAtLeast(1f),
                enabled = mine,
                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
            )
            Text("${mmss(if (mine) player.positionMs else 0)} / ${mmss(dur)}", color = p.text2, fontFamily = Mono, fontSize = 12.sp)
        }
    }
}

private fun Modifier.padding6(): Modifier = this.then(Modifier.padding(start = 10.dp))

/** Metadata line: BPM · duration · key. */
fun trackMeta(t: Track): String = listOfNotNull(
    t.bpm.takeIf { it > 0 }?.let { "$it BPM" },
    t.seconds.takeIf { it > 0 }?.let { mmss((it * 1000).toLong()) },
    t.keyScale.takeIf { it.isNotBlank() },
).joinToString(" · ")

fun shareTrack(context: Context, t: Track) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", t.audio)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (t.audio.extension == "wav") "audio/wav" else "audio/mpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, t.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share track"))
    }.onFailure { io.github.uni404x64.synthkit404.data.CrashLog.nonFatal("share track", it) }
}
