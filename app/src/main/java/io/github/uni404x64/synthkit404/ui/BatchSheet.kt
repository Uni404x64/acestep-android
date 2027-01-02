package io.github.uni404x64.synthkit404.ui

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.Batch
import io.github.uni404x64.synthkit404.engine.FlashEngine
import io.github.uni404x64.synthkit404.ui.theme.Mono

/**
 * Multi-song queue: 2-5 prompts, a seed sweep, or several pasted BYOB
 * blocks, queued at once and rendered one after another unattended.
 */
@Composable
fun BatchSheet(onClose: () -> Unit) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val ws by app.workspace.state.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var prompts by rememberSaveable { mutableStateOf(listOf(ws.prompt, "")) }
    var count by rememberSaveable { mutableIntStateOf(3) }
    var blocks by rememberSaveable { mutableStateOf("") }

    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_LONG).show()

    val plan = remember(mode, prompts, count, blocks, ws, settings) {
        when (mode) {
            0 -> Batch.prompts(ws, prompts)
            1 -> Batch.seeds(ws, count)
            3 -> Batch.lockTest(ws)
            4 -> Batch.repeatTest(ws)
            else -> Batch.byob(ws, blocks, flash = settings.takeIf { it.isFlash })
        }
    }

    fun queue() {
        if (plan.items.size < Batch.MIN) { toast(plan.notes.lastOrNull() ?: "Need at least ${Batch.MIN} songs"); return }
        if (settings.isFlash) {
            val miss = flashMissing()
            if (miss.isNotEmpty()) { toast("Flash needs: ${miss.joinToString()}. Import the GGUFs in Settings → Engine and models."); return }
            plan.items.forEach { item -> FlashEngine.problem(item.workspace.toRequest())?.let { toast("${item.label}: $it"); return } }
            if (mode >= 3 && settings.flashReuseCodes) { toast("Turn off Reuse the last song's music in Tune first"); return }
        } else {
            plan.items.firstNotNullOfOrNull { it.workspace.sourceProblem() }?.let { toast(it); return }
            val missing = app.models.missingRoles()
            if (missing.isNotEmpty()) { toast("Models needed first: ${missing.joinToString { it.label }}"); return }
        }
        plan.items.forEach { item ->
            val w = if (settings.isFlash) item.workspace.copy(mode = "text2music", adapter = "") else item.workspace
            app.queue.submit(w.toRequest().copy(flashLock = item.flashLock, freshEngine = item.freshEngine))
        }
        toast("🧺 Queued ${plan.items.size} songs. They render one after another; finished ones land in the Library.")
        onClose()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DimText(
            "Queue ${Batch.MIN} to ${Batch.MAX} songs at once. They render one after another with the screen off, " +
                "using the settings you have now. Each song gets its own fixed seed.",
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Prompts", mode == 0, { mode = 0 })
            Pill("Seed sweep", mode == 1, { mode = 1 })
            Pill("BYOB blocks", mode == 2, { mode = 2 })
            if (settings.isFlash) Pill("Lock test", mode == 3, { mode = 3 })
            Pill("Repeat test", mode == 4, { mode = 4 })
        }
        when (mode) {
            0 -> {
                DimText("One description per song. Lyrics, tags, duration and the rest come from the workspace.")
                prompts.forEachIndexed { i, text ->
                    OutlinedTextField(
                        value = text,
                        onValueChange = { v -> prompts = prompts.toMutableList().also { it[i] = v } },
                        placeholder = { Text("Song ${i + 1} description") },
                        modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 4,
                        colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (prompts.size < Batch.MAX) GhostButton("+ Add prompt", onClick = { prompts = prompts + "" }, modifier = Modifier.weight(1f))
                    if (prompts.size > Batch.MIN) GhostButton("− Remove last", onClick = { prompts = prompts.dropLast(1) }, modifier = Modifier.weight(1f))
                }
            }
            1 -> {
                DimText("The current song, $count times, seeds counting up from " +
                    (ws.gen.seed.trim().toLongOrNull()?.takeIf { it >= 0 }?.toString() ?: "a random start") + ".")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (Batch.MIN..Batch.MAX).forEach { n -> Pill("$n", count == n, { count = n }) }
                }
            }
            4 -> DimText("The same song and seed three times: on a new engine, on that used engine, and on a new one. " +
                "Library → More → Details shows a fingerprint for each. All three the same: the engine is clean. " +
                "Only the 2nd different: the engine carries something over from song to song.")
            3 -> DimText("The current song on two seeds, twice each: once with your description kept as written, once with " +
                "Flash's own rewrite. The names don't say which is which. Pick the better one of each pair by ear, then look in " +
                "Library → More → Details and log.")
            else -> {
                DimText("Ask your AI for several versions (one ```json block each) and paste them all here. " +
                    "Song fields apply on a blank slate; engine fields are skipped in a batch.")
                OutlinedTextField(
                    value = blocks, onValueChange = { blocks = it },
                    placeholder = { Text("Paste 2 to 5 JSON blocks") },
                    modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 12,
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                    colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
                )
                GhostButton("📋 Paste", onClick = {
                    val clip = readClipboard(context)
                    if (clip.isNullOrBlank()) toast("Clipboard is empty") else blocks = clip
                }, modifier = Modifier.fillMaxWidth())
            }
        }
        if (plan.items.isNotEmpty()) {
            SectionHeader("Queue order")
            plan.items.forEachIndexed { i, it -> DimText("${i + 1}. ${it.label} (seed ${it.workspace.gen.seed})") }
        }
        plan.notes.forEach { DimText("⚠ $it") }
        GradientButton(
            if (plan.items.size >= Batch.MIN) "Queue ${plan.items.size} songs" else "Queue songs",
            onClick = { queue() },
            enabled = plan.items.size >= Batch.MIN,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
