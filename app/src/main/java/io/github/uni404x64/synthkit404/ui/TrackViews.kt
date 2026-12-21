package io.github.uni404x64.synthkit404.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import io.github.uni404x64.synthkit404.player.Peaks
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

/** Inline Media3 player row: play/pause, waveform scrubber, live level bars, time. */
@Composable
fun PlayerRow(track: Track) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val player by app.player.ui.collectAsStateWithLifecycle()
    val mine = player.track?.audio == track.audio
    val peaks by produceState<FloatArray?>(null, track.audio) { value = Peaks.load(track.audio) }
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
            val frac = if (mine && dur > 0) (player.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
            val pk = peaks
            if (pk != null) {
                WaveformScrubber(pk, frac, enabled = mine, onSeek = { f -> app.player.seekTo((f * dur).toLong()) })
            } else {
                Slider(
                    value = frac,
                    onValueChange = { if (mine) app.player.seekTo((it * dur).toLong()) },
                    enabled = mine,
                    colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${mmss(if (mine) player.positionMs else 0)} / ${mmss(dur)}", color = p.text2, fontFamily = Mono,
                    fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (pk != null && mine && player.playing) LevelBars(pk, frac)
            }
        }
    }
}

/** Peaks as bars; the played part in the accent color. Tap or drag to seek. */
@Composable
private fun WaveformScrubber(peaks: FloatArray, progress: Float, enabled: Boolean, onSeek: (Float) -> Unit) {
    val p = LocalPalette.current
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        Modifier.fillMaxWidth().height(40.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures { change, _ -> seek((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val n = peaks.size
        val slot = size.width / n
        val barW = (slot * 0.62f).coerceAtLeast(1f)
        val mid = size.height / 2f
        for (i in 0 until n) {
            val h = (peaks[i].coerceAtLeast(0.04f) * size.height * 0.95f)
            val x = i * slot + (slot - barW) / 2f
            val played = (i + 0.5f) / n <= progress
            drawRect(
                color = if (played) p.accent else p.text3.copy(alpha = 0.6f),
                topLeft = Offset(x, mid - h / 2f),
                size = Size(barW, h),
            )
        }
    }
}

/**
 * Small live level meter while playing, driven by the track's own peaks
 * around the playhead (no microphone or audio-capture permission needed).
 */
@Composable
private fun LevelBars(peaks: FloatArray, progress: Float) {
    val p = LocalPalette.current
    val center = (progress * peaks.size).toInt()
    Row(Modifier.height(16.dp).width(46.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (k in -3..3) {
            val v = peaks.getOrNull((center + k).coerceIn(0, peaks.size - 1)) ?: 0f
            val h by animateFloatAsState(v.coerceIn(0.12f, 1f), tween(160), label = "lvl")
            Box(Modifier.weight(1f).fillMaxHeight(h).clip(RoundedCornerShape(1.dp)).background(p.accent))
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

/** Share recipe: request + Stage 1 as one JSON file next to the track. */
fun shareRecipe(context: Context, item: io.github.uni404x64.synthkit404.data.LibraryItem) {
    runCatching {
        val f = java.io.File(item.track.dir, "recipe.json")
        f.writeText(item.recipe().toString())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${item.track.title} (SynthKit 404 recipe)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share recipe"))
    }.onFailure { io.github.uni404x64.synthkit404.data.CrashLog.nonFatal("share recipe", it) }
}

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
