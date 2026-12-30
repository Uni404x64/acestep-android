package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono

/** This session's renders: player, metadata, share, and failures with retry. */
@Composable
fun OutputPanel() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val ui by app.ui.state.collectAsStateWithLifecycle()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val saveTo = rememberSaveTo()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Auto-play on completion", color = p.text, modifier = Modifier.weight(1f))
            Switch(
                checked = ui.autoPlay,
                onCheckedChange = { v -> app.ui.update { it.copy(autoPlay = v) } },
                colors = SwitchDefaults.colors(checkedTrackColor = p.accent),
            )
        }
        if (jobs.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Waiting for generations...", color = p.text2, fontSize = 16.sp)
            }
            return@Column
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(jobs.asReversed(), key = { it.id }) { job ->
                GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Text(job.request.caption, color = p.text, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    when (val st = job.state) {
                        GenState.Queued -> DimText("Queued")
                        is GenState.Running -> DimText(st.stage + (st.fraction?.let { "  ${(it * 100).toInt()}%" } ?: ""))
                        is GenState.Done -> {
                            val meta = trackMeta(st.track)
                            if (meta.isNotBlank()) Text(meta, color = p.accent, fontFamily = Mono, fontSize = 13.sp)
                            PlayerRow(st.track)
                            DimText("Done in ${st.tookMs / 1000}s on ${job.backend.label} · seed ${job.request.seed.takeIf { it >= 0 } ?: "random"}", mono = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostButton("💾 Save to…", onClick = { saveTo(st.track) }, modifier = Modifier.weight(1f))
                                GhostButton("Share", onClick = { shareTrack(context, st.track) }, modifier = Modifier.weight(1f))
                            }
                            GenerationLogSection(st.track.dir)
                        }
                        is GenState.Failed -> {
                            var showLog by remember { mutableStateOf(false) }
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
                        GenState.Cancelled -> DimText("Cancelled")
                        is GenState.Draft -> DimText("📝 Stage 1 draft ready after ${st.tookMs / 1000}s. Edit & Synthesize it on the main screen.")
                    }
                }
            }
        }
    }
}
