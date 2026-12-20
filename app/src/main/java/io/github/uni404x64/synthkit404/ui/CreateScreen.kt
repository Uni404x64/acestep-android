package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.CreateRequest
import io.github.uni404x64.synthkit404.engine.GenJob
import io.github.uni404x64.synthkit404.engine.GenState
import kotlinx.coroutines.delay
import kotlin.random.Random

// Tag palette carried over from the v8 WebUI (docs/ui-inspiration.md).
private val TAGS = linkedMapOf(
    "Genre" to listOf("hip-hop", "rap", "lo-fi", "house", "EDM", "rock", "blues", "jazz", "classical", "R&B",
        "pop", "metal", "country", "folk", "ambient", "synthwave", "trap", "soul", "reggae", "punk"),
    "Instruments" to listOf("piano", "guitar", "bass", "drums", "808", "synth", "strings", "horns",
        "saxophone", "violin", "flute", "organ", "harp", "ukulele"),
    "Mood" to listOf("uplifting", "dark", "chill", "energetic", "melancholic", "aggressive", "dreamy",
        "romantic", "epic", "mysterious", "nostalgic", "triumphant", "haunting"),
    "Vocal" to listOf("female vocals", "male vocals", "duet", "choir", "rap vocals", "whispered",
        "powerful", "soft", "no vocals"),
)
private val STRUCTURE = listOf("[Instrumental]", "[Verse]", "[Chorus]", "[Bridge]", "[Outro]")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateScreen(padding: PaddingValues, onOpenModels: () -> Unit) {
    val app = SynthKitApp.instance
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()

    var prompt by rememberSaveable { mutableStateOf("") }
    var lyrics by rememberSaveable { mutableStateOf("") }
    var activeTags by rememberSaveable { mutableStateOf(listOf<String>()) }
    var duration by rememberSaveable { mutableStateOf(30f) }
    var bpm by rememberSaveable { mutableStateOf("") }
    var keyScale by rememberSaveable { mutableStateOf("") }
    var timeSig by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf("") }
    var seed by rememberSaveable { mutableStateOf("-1") }
    var seedLocked by rememberSaveable { mutableStateOf(false) }
    var steps by rememberSaveable { mutableStateOf("8") }
    var format by rememberSaveable { mutableStateOf("mp3") }
    var showMore by rememberSaveable { mutableStateOf(false) }
    var openTagCat by rememberSaveable { mutableStateOf("Genre") }

    val missing = remember(jobs.size) { app.models.missingRoles() }
    val latest = jobs.lastOrNull()
    val busy = jobs.any { it.state is GenState.Running || it.state is GenState.Queued }

    fun caption(): String = (activeTags + prompt.trim()).filter { it.isNotBlank() }.joinToString(", ")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Create", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Engine: ${settings.backend.label}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (missing.isNotEmpty()) {
            item {
                Panel("Models needed") {
                    Text("Missing: ${missing.joinToString { it.label }}. The Mobile Fast Pack is about 3.5 GB.")
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onOpenModels) { Text("Get models") }
                }
            }
        }
        item {
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                label = { Text("Style / caption") },
                placeholder = { Text("warm lo-fi beat with dusty vinyl and soft keys") },
                modifier = Modifier.fillMaxWidth(), minLines = 2,
            )
        }
        item {
            Panel("Tags") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TAGS.keys.forEach { cat ->
                        FilterChip(selected = cat == openTagCat, onClick = { openTagCat = cat }, label = { Text(cat) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TAGS[openTagCat].orEmpty().forEach { tag ->
                        val on = tag in activeTags
                        FilterChip(
                            selected = on,
                            onClick = { activeTags = if (on) activeTags - tag else activeTags + tag },
                            label = { Text(tag) },
                        )
                    }
                }
                if (activeTags.isNotEmpty()) {
                    Text(
                        "Caption: ${caption()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Panel("Lyrics") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    STRUCTURE.forEach { s ->
                        AssistChip(onClick = {
                            lyrics = if (lyrics.isEmpty() || lyrics.endsWith("\n")) lyrics + s + "\n" else lyrics + "\n" + s + "\n"
                        }, label = { Text(s) })
                    }
                }
                OutlinedTextField(
                    value = lyrics, onValueChange = { lyrics = it },
                    placeholder = { Text("Leave empty and the LM writes lyrics, or use [Instrumental]") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
        item {
            Panel("Settings") {
                Text("Duration: ${duration.toInt()} s")
                Slider(value = duration, onValueChange = { duration = it }, valueRange = 10f..240f, steps = 22)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = seed, onValueChange = { seed = it.filter { c -> c.isDigit() || c == '-' } },
                        label = { Text("Seed") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    IconButton(onClick = { seed = Random.nextLong(0, 4_294_967_295L).toString() }) {
                        Icon(Icons.Filled.Casino, contentDescription = "Random seed")
                    }
                    IconButton(onClick = { seedLocked = !seedLocked }) {
                        Icon(if (seedLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = if (seedLocked) "Seed locked" else "Seed random each time")
                    }
                    OutlinedTextField(
                        value = steps, onValueChange = { steps = it.filter(Char::isDigit).take(3) },
                        label = { Text("Steps") }, singleLine = true, modifier = Modifier.width(90.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("mp3" to "MP3", "wav16" to "WAV").forEachIndexed { i, (v, label) ->
                        SegmentedButton(
                            selected = format == v, onClick = { format = v },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
                TextButton(onClick = { showMore = !showMore }) {
                    Text(if (showMore) "Hide BPM, key and language" else "BPM, key, time signature, language")
                }
                if (showMore) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(bpm, { bpm = it.filter(Char::isDigit).take(3) }, label = { Text("BPM") },
                            singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        IconButton(onClick = { bpm = Random.nextInt(70, 160).toString() }) {
                            Icon(Icons.Filled.Casino, contentDescription = "Random BPM")
                        }
                        OutlinedTextField(timeSig, { timeSig = it.take(5) }, label = { Text("Time sig") },
                            placeholder = { Text("4/4") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(keyScale, { keyScale = it.take(20) }, label = { Text("Key") },
                            placeholder = { Text("A minor") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(language, { language = it.take(8) }, label = { Text("Vocal language") },
                            placeholder = { Text("en") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Text("Blank means auto: the LM picks it.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (!seedLocked) seed = "-1"
                        app.queue.submit(
                            CreateRequest(
                                caption = caption().ifBlank { "instrumental" },
                                lyrics = lyrics,
                                durationSec = duration.toInt(),
                                bpm = bpm.toIntOrNull() ?: 0,
                                keyScale = keyScale,
                                timeSignature = timeSig,
                                vocalLanguage = language,
                                seed = if (seedLocked) seed.toLongOrNull() ?: -1 else -1,
                                steps = steps.toIntOrNull()?.coerceIn(1, 200) ?: 8,
                                format = format,
                            )
                        )
                    },
                    enabled = missing.isEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Add to queue" else "Generate")
                }
                val running = jobs.lastOrNull { it.state is GenState.Running }
                if (running != null) {
                    OutlinedButton(onClick = { app.queue.cancel(running.id) }) {
                        Icon(Icons.Filled.Close, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel")
                    }
                }
            }
        }
        jobs.asReversed().take(5).forEach { job ->
            item(key = job.id) { JobCard(job) }
        }
        if (latest != null) item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun JobCard(job: GenJob) {
    val app = SynthKitApp.instance
    val player by app.player.ui.collectAsStateWithLifecycle()
    Panel(job.request.caption.take(60)) {
        when (val st = job.state) {
            GenState.Queued -> Text("Queued", color = MaterialTheme.colorScheme.onSurfaceVariant)
            is GenState.Running -> {
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(st.startedAt) { while (true) { now = System.currentTimeMillis(); delay(500) } }
                val secs = (now - st.startedAt) / 1000
                Text("${st.stage}  ${secs / 60}:${"%02d".format(secs % 60)}")
                Spacer(Modifier.height(6.dp))
                val f = st.fraction
                if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            is GenState.Done -> {
                val mine = player.track?.audio == st.track.audio
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (mine) app.player.toggle() else app.player.play(st.track) }) {
                        Icon(if (mine && player.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play")
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Done in ${st.tookMs / 1000} s on ${job.backend.label}")
                        if (mine && player.durationMs > 0) {
                            Slider(
                                value = player.positionMs.toFloat(),
                                onValueChange = { app.player.seekTo(it.toLong()) },
                                valueRange = 0f..player.durationMs.toFloat(),
                            )
                        }
                    }
                }
            }
            is GenState.Failed -> {
                var showLog by remember { mutableStateOf(false) }
                Text(st.message, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { app.queue.retry(job, onCpu = false) }) { Text("Retry") }
                    if (job.backend != io.github.uni404x64.synthkit404.engine.Backend.CPU) {
                        OutlinedButton(onClick = { app.queue.retry(job, onCpu = true) }) { Text("Retry on CPU") }
                    }
                    TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Hide log" else "Log") }
                }
                if (showLog) {
                    Text(st.diagnostics, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            GenState.Cancelled -> Text("Cancelled", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
