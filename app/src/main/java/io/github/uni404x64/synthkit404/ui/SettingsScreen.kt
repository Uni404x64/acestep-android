package io.github.uni404x64.synthkit404.ui

import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import io.github.uni404x64.synthkit404.data.EngineSettings
import io.github.uni404x64.synthkit404.engine.NpuCheck
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.clickable
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import io.github.uni404x64.synthkit404.engine.EngineEnv
import io.github.uni404x64.synthkit404.engine.EngineState
import io.github.uni404x64.synthkit404.engine.VaeDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BASE_BACKENDS = listOf(Backend.CPU, Backend.OPENCL, Backend.VULKAN)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(padding: PaddingValues, onOpenDiagnostics: () -> Unit, expert: Boolean = false) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by app.settings.state.collectAsStateWithLifecycle()
    val engine by app.engine.state.collectAsStateWithLifecycle()
    var batteryOk by remember { mutableStateOf(isIgnoringBattery(context)) }
    // Every APK carries the NPU files; Hexagon is usable only where the probe found the NPU.
    val npu = NpuCheck.state
    val selectable = remember {
        BASE_BACKENDS + listOfNotNull(Backend.HEXAGON.takeIf { EngineEnv.bundledModules(context, it).isNotEmpty() })
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { batteryOk = isIgnoringBattery(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {

        if (!expert) item {
            Panel("Music engine") {
                val engines = listOf(EngineSettings.ENGINE_ACESTEP to "ACE-Step 1.5", EngineSettings.ENGINE_ACEMUSIC to "ACE Music Flash")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    engines.forEachIndexed { i, (id, label) ->
                        SegmentedButton(
                            selected = s.engineType == id,
                            onClick = { app.settings.update { it.copy(engineType = id) } },
                            shape = SegmentedButtonDefaults.itemShape(i, engines.size),
                        ) { Text(label) }
                    }
                }
                Text(
                    if (s.isFlash) "ACE Music Flash runs through acemusic.cpp with GGUFs you bring (LM, DiT, audio decoder). " +
                        "Text and lyrics to music only: no Format, Cover, Repaint, Extend, LoRA or two-stage draft."
                    else "ACE-Step 1.5 is the built-in engine, with the models from Models.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s.isFlash) FlashAttribution()
            }
        }

        if (s.isFlash && !expert) item { FlashPanel(s) }

        item {
            Panel(if (expert) "Decoder and planner" else "Engine backend") {
                if (!expert) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    selectable.forEachIndexed { i, b ->
                        SegmentedButton(
                            selected = s.backend == b,
                            enabled = b != Backend.HEXAGON || npu == NpuCheck.State.AVAILABLE || s.backend == b,
                            onClick = {
                                // Picking the NPU applies the setup verified on the S25 (T14); every
                                // field stays editable below, and the button there re-applies it.
                                app.settings.update { if (b == Backend.HEXAGON && it.backend != b) it.withNpuRecommended() else it.copy(backend = b) }
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, selectable.size),
                        ) { Text(b.label.substringBefore(" ")) }
                    }
                }
                if (!expert && selectable.contains(Backend.HEXAGON) && npu != NpuCheck.State.AVAILABLE) {
                    Text(
                        when (npu) {
                            NpuCheck.State.CHECKING, NpuCheck.State.UNKNOWN -> "Checking for a Hexagon NPU..."
                            else -> "Hexagon NPU isn't available on this phone (${NpuCheck.detail}). Diagnostics can re-check."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (s.backend == Backend.HEXAGON && npu == NpuCheck.State.UNAVAILABLE) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "CPU is the safe default. OpenCL (Adreno), Vulkan" +
                        (if (selectable.contains(Backend.HEXAGON)) " and Hexagon NPU" else "") +
                        " are opt-in: if one crashes, the failed render offers Retry on CPU. " +
                        "Diagnostics shows which ones actually load on this phone. The engine's backend runs every stage " +
                        "except the ones you move below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!expert) {
                    ToggleRow("Fresh engine for every song", s.freshEngine) { v ->
                        app.settings.update { it.copy(freshEngine = v) }
                    }
                    Text(
                        "Every song gets the engine a just-opened app has, with nothing left from the last one. Adds a few " +
                            "seconds per song. Batch → Repeat test shows whether your phone needs it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!s.isFlash) {
                Text("Audio decoder (VAE) runs on", style = MaterialTheme.typography.bodyMedium)
                val vaeChoices = remember(selectable) {
                    VaeDevice.entries.filter { it != VaeDevice.VULKAN || selectable.contains(Backend.VULKAN) }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    vaeChoices.forEachIndexed { i, d ->
                        SegmentedButton(
                            selected = s.vaeDevice == d,
                            onClick = { app.settings.update { it.copy(vaeDevice = d) } },
                            shape = SegmentedButtonDefaults.itemShape(i, vaeChoices.size),
                        ) { Text(d.label) }
                    }
                }
                Text(
                    "On the Hexagon NPU, Same is fastest: the VAE runs on HTP0 at about 15 ms per frame, 2.35x the " +
                        "CPU VAE, with the same output. On the other backends CPU is the safe pick. Vulkan GPU needs the " +
                        "serialize env vars in Debug on this phone. The DiT is unloaded before the VAE loads.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s.backend != Backend.CPU) {
                    ToggleRow("Run the song planner (LM) on CPU", s.lmOnCpu) { v ->
                        app.settings.update { it.copy(lmOnCpu = v) }
                    }
                    Text(
                        "If tracks come out longer than asked (the LM never stops and runs to its cap), " +
                            "the LM is misbehaving on this GPU/NPU. This keeps it on the CPU and leaves the DiT accelerated.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Skip the song planner now lives on the Tune tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                }
                KeyValue("Engine", engineText(engine))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { scope.launch { app.engine.kill() } }) { Text("Stop engine") }
                    OutlinedButton(onClick = onOpenDiagnostics) { Text("Diagnostics") }
                }
            }
        }

        if (s.backend == Backend.HEXAGON) {
            item {
                Panel("Hexagon NPU") {
                    if (s.isNpuRecommended) {
                        Text("✓ Recommended NPU settings", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Button(onClick = { app.settings.update { it.withNpuRecommended() } }, modifier = Modifier.fillMaxWidth()) {
                            Text("Apply recommended NPU settings")
                        }
                    }
                    Text(
                        "Everything on HTP0 (VAE Same, LM on the NPU), flash attention on, no FP16 clamp, batched CFG, " +
                            "HMX FP16 + F32, 8 threads, VAE 256/16. That rendered a 2:30 song in 171 s on the S25.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Power mode", style = MaterialTheme.typography.bodyMedium)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        EngineDefaults.HEXAGON_POWER_MODES.forEachIndexed { i, m ->
                            SegmentedButton(
                                selected = s.hexagonPowerMode == m,
                                onClick = { app.settings.update { it.copy(hexagonPowerMode = m) } },
                                shape = SegmentedButtonDefaults.itemShape(i, EngineDefaults.HEXAGON_POWER_MODES.size),
                            ) {
                                Text(
                                    when (m) {
                                        "balanced" -> "Balanced"
                                        "high_performance" -> "High"
                                        else -> "Sustained"
                                    },
                                )
                            }
                        }
                    }
                    Text("NPU precision", style = MaterialTheme.typography.bodyMedium)
                    // Config keys stay int8/fp16/fp32/hvx; only the names on screen changed.
                    EngineDefaults.HEXAGON_PRECISIONS.sortedBy { if (it == "fp32") 0 else 1 }.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable { app.settings.update { it.copy(hexagonPrecision = m) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = s.hexagonPrecision == m, onClick = { app.settings.update { it.copy(hexagonPrecision = m) } })
                            Column(Modifier.weight(1f)) {
                                Text(precisionLabel(m), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    when (m) {
                                        "fp32" -> "Matrix unit in FP16, everything else F32. Clean audio, fastest verified."
                                        "hvx" -> "Vector cores only, no matrix unit. Slower; rules HMX out as a cause."
                                        "fp16" -> "Activations lowered to FP16 too. Rendered silence on an 8 Elite."
                                        else -> "ggml's LLM default. Fastest, can turn music into noise."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    var filter by remember(s.hexagonOpFilter) { mutableStateOf(s.hexagonOpFilter) }
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { v -> filter = v; app.settings.update { it.copy(hexagonOpFilter = v.take(200)) } },
                        label = { Text("Ops kept on CPU (regex, advanced)") },
                        placeholder = { Text("e.g. FLASH_ATTN_EXT|IM2COL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ToggleRow("Shared host buffers (GGML_HEXAGON_HOSTBUF)", s.hexagonHostBuf) { v ->
                        app.settings.update { it.copy(hexagonHostBuf = v) }
                    }
                    Text(
                        "Turn host buffers off if an older driver fails with memory-mapping (IOVA) errors. " +
                            "The NPU runs Q8_0 natively; this ggml also has HTP kernels for Q4_0 and K-quants " +
                            "like the default turbo Q5_K_M. If the DiT is slow on the NPU, try turbo Q8_0 in Engine and models, " +
                            "or run it on OpenCL.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Panel("Performance") {
                Text("CPU threads: ${s.threads}")
                Slider(
                    value = s.threads.toFloat(),
                    onValueChange = { v -> app.settings.update { it.copy(threads = v.toInt()) } },
                    valueRange = 1f..8f, steps = 6,
                )
                Text(
                    "Default ${EngineDefaults.CPU_THREADS}: keeps work on the big cores and the phone cooler.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (s.isFlash) {
                    Text("Flash's decoder tiles are with its models on Engine and models.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                NumberRow(
                    "VAE chunk", s.vaeChunk, "VAE overlap", s.vaeOverlap,
                    onA = { v -> app.settings.update { it.copy(vaeChunk = v.coerceIn(16, 2048)) } },
                    onB = { v -> app.settings.update { it.copy(vaeOverlap = v.coerceIn(0, 256)) } },
                )
                TextButton(onClick = {
                    app.settings.update { it.copy(vaeChunk = EngineDefaults.VAE_CHUNK, vaeOverlap = EngineDefaults.VAE_OVERLAP) }
                }) { Text("Reset VAE to ${EngineDefaults.VAE_CHUNK} / ${EngineDefaults.VAE_OVERLAP}") }
                }
            }
        }

        item {
            Panel("Debug") {
                ToggleRow("Disable flash attention (--no-fa)", s.noFlashAttention) { v ->
                    app.settings.update { it.copy(noFlashAttention = v) }
                }
                ToggleRow("Clamp to FP16 range (--clamp-fp16)", s.clampFp16) { v ->
                    app.settings.update { it.copy(clampFp16 = v) }
                }
                Text(
                    "Leave off. It clipped the song planner's activations: no end of song and near-silent audio on " +
                        "CPU and NPU alike. This build no longer clamps the planner, but the flag still touches the encoders.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (s.clampFp16) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow("Split CFG passes (--no-batch-cfg)", s.noBatchCfg) { v ->
                    app.settings.update { it.copy(noBatchCfg = v) }
                }
                Text(
                    "The engine debug env (ACE_* and GGML_* flags) is on Engine and models, under Testing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Battery optimization: the Settings list shows it as a problem with its fix, so it isn't repeated here.
        if (!expert) item {
            Panel("Background renders") {
                if (batteryOk) {
                    Text("Battery optimization is off for SynthKit 404, so Doze won't stop a render.")
                } else {
                    Text("Battery optimization can pause long renders when the screen is off.")
                    Button(onClick = { requestIgnoreBattery(context) }) { Text("Turn off battery optimization") }
                }
            }
        }

        // Tucked at the very bottom on purpose: a testing tool, not an everyday setting.
        if (!expert) item { AdvancedByobToggle() }
    }
}

@Composable
private fun NumberRow(la: String, a: Int, lb: String, b: Int, onA: (Int) -> Unit, onB: (Int) -> Unit) {
    var ta by remember(a) { mutableStateOf(a.toString()) }
    var tb by remember(b) { mutableStateOf(b.toString()) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(ta, { ta = it.filter(Char::isDigit).take(4); ta.toIntOrNull()?.let(onA) },
            label = { Text(la) }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedTextField(tb, { tb = it.filter(Char::isDigit).take(4); tb.toIntOrNull()?.let(onB) },
            label = { Text(lb) }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
}

@Composable
private fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

private fun engineText(st: EngineState): String = when (st) {
    EngineState.Stopped -> "Stopped (starts on Generate)"
    EngineState.Starting -> "Starting..."
    is EngineState.Ready -> "Running on ${st.backend.label}"
    is EngineState.Crashed -> "Crashed (exit ${st.exitCode ?: "?"})"
    is EngineState.Failed -> st.message
}

internal fun isIgnoringBattery(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@SuppressLint("BatteryLife") // sideloaded music renderer: long jobs are the whole point
internal fun requestIgnoreBattery(context: Context) {
    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(i) }
        .onFailure { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
}

/** Engine log console for Diagnostics. */
@Composable
fun EngineConsole() {
    val app = SynthKitApp.instance
    val log by app.engine.log.collectAsStateWithLifecycle()
    var lines by remember { mutableIntStateOf(40) }
    val context = LocalContext.current
    var copied by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(copied) { if (copied != null) { delay(2500); copied = null } }
    Panel("Engine log") {
        if (log.isEmpty()) Text("Nothing yet. The engine starts on the first Generate.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (log.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val all = log.joinToString("\n")
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("SynthKit 404 engine log", all))
                        copied = log.size
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(copied?.let { "Copied $it lines" } ?: "Copy logs (all ${log.size} lines)") }
                OutlinedButton(onClick = { app.engine.clearLogs(); copied = null }) { Text("Clear") }
            }
        }
        SelectionContainer {
            Text(
                log.takeLast(lines).joinToString("\n"),
                fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (log.size > lines) TextButton(onClick = { lines += 100 }) { Text("Show more") }
    }
}

/** On-screen name of a Hexagon precision preset (the config key stays as is). */
fun precisionLabel(key: String): String = when (key) {
    "fp32" -> "HMX FP16 + F32 (Recommended)"
    "hvx" -> "HVX only"
    "fp16" -> "FP16 everywhere"
    "int8" -> "INT8"
    else -> key
}

/**
 * ACE Music Flash: the three GGUF slots (found by general.architecture in the
 * model folder, any quant), the import picker, and Flash's own launch options.
 */
@Composable
internal fun FlashPanel(s: EngineSettings) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<java.io.File?>(null) }
    val files = remember(tick, s.sharedModelDir) {
        app.models.localModels().map { it to io.github.uni404x64.synthkit404.models.GgufInfo.architecture(it.file) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = "Importing ${uris.size} file(s)..."
        scope.launch {
            report = FlashImport.import(context, uris) { busy = it }
            busy = null
            tick++
        }
    }
    Panel("ACE Music Flash models") {
        Text(
            "Bring your own GGUFs: one language model, one DiT and one audio decoder. They're found by what's inside " +
                "(general.architecture), whatever the file is called. Weights are not included and have their own license.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.entries.forEach { slot ->
            val of = files.filter { it.second == slot.arch }.map { it.first }
            // the de-hiss filter is optional: no row at all until a file is in the folder
            if (slot.optional && of.isEmpty()) return@forEach
            val chosen = when (slot) {
                io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.LM -> s.flashLm
                io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DIT -> s.flashDit
                io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DECODER -> s.flashDecoder
                io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.HISSY -> s.flashHissy
            }
            val active = of.firstOrNull { it.name == chosen }?.name ?: of.map { it.name }.sorted().firstOrNull()
            Text((if (active != null) "✓ " else "✗ ") + slot.label, style = MaterialTheme.typography.labelLarge,
                color = if (active != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if (of.isEmpty()) Text("None in the model folder yet.", style = MaterialTheme.typography.bodySmall)
            of.forEach { m ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = m.name == active,
                        onClick = {
                            app.settings.update {
                                when (slot) {
                                    io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.LM -> it.copy(flashLm = m.name)
                                    io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DIT -> it.copy(flashDit = m.name)
                                    io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DECODER -> it.copy(flashDecoder = m.name)
                                    io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.HISSY -> it.copy(flashHissy = m.name)
                                }
                            }
                        },
                        label = { Text("${io.github.uni404x64.synthkit404.models.GgufInfo.shortName(m.name)} (${formatBytes(m.size)})") },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { pendingDelete = m.file }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete ${m.name}", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (slot == io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.HISSY) {
                LabeledSlider("De-hiss strength", if (s.flashHissyStrength <= 0f) "off" else "%.2f".format(s.flashHissyStrength),
                    s.flashHissyStrength, 0f..io.github.uni404x64.synthkit404.data.HISSY_MAX) { v ->
                    val snapped = (Math.round(v * 20f) / 20f).coerceIn(0f, io.github.uni404x64.synthkit404.data.HISSY_MAX)
                    app.settings.update { it.copy(flashHissyStrength = snapped) }
                }
                Text("1 is the release's setting, 0 turns it off. Runs after the decoder, on the NPU when the engine uses it (else the CPU).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (slot == io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.LM) {
                Text("Q5_K_M or better is advised for the LM.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Button(onClick = { importer.launch(arrayOf("*/*")) }, enabled = busy == null, modifier = Modifier.fillMaxWidth()) {
            Text(busy ?: "Import GGUFs")
        }
        Text(
            "Moves the files into the model folder (copies and removes the original when Android won't move it), " +
                "so a 4 GB set isn't stored twice.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        report?.let { r ->
            Text(r, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { report = null }) { Text("Dismiss") }
        }
        ToggleRow("Low VRAM (--low-vram, one model at a time)", s.flashLowVram) { v ->
            app.settings.update { it.copy(flashLowVram = v) }
        }
        Text("LM runs on", style = MaterialTheme.typography.bodyMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("same" to "Same as engine", "cpu" to "CPU").forEachIndexed { i, (id, label) ->
                SegmentedButton(selected = s.flashLmDevice == id, onClick = { app.settings.update { it.copy(flashLmDevice = id) } },
                    shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
            }
        }
        Text("Audio decoder runs on", style = MaterialTheme.typography.bodyMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("cpu" to "CPU", "same" to "Same as engine").forEachIndexed { i, (id, label) ->
                SegmentedButton(selected = s.flashDecoderDevice == id, onClick = { app.settings.update { it.copy(flashDecoderDevice = id) } },
                    shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
            }
        }
        Text("The decoder leans on sin, so CPU is the default. Both are there for A/B tests.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NumberRow(
            "Decoder tile", s.flashVaeChunk, "Tile overlap", s.flashVaeOverlap,
            onA = { v -> app.settings.update { it.copy(flashVaeChunk = v.coerceIn(16, 2048)) } },
            onB = { v -> app.settings.update { it.copy(flashVaeOverlap = v.coerceIn(0, 256)) } },
        )
        TextButton(onClick = { app.settings.update { it.copy(flashVaeChunk = 96, flashVaeOverlap = 16) } }) {
            Text("Reset Flash tiles to 96 / 16")
        }
        Text("Keep the overlap at 16 or more: less degrades the audio. These are Flash's own; ACE-Step keeps ${s.vaeChunk} / ${s.vaeOverlap}.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ToggleRow("Write an ABC score (abc)", s.flashAbc) { v -> app.settings.update { it.copy(flashAbc = v) } }
        FlashAttribution()
    }
    pendingDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this model?") },
            text = { Text("${f.name}\nFrees ${formatBytes(f.length())}.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch { deleteModel(context, f.name) { tick++ } }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

/**
 * The engine debug env (ACE_* and GGML_* flags: ACE_MASTER=0, ACE_OP_CHECK,
 * ACE_HISSYFILTER_CPU=1, the Vulkan serialize flags...), on Engine and
 * models so A/B tests don't dig through Expert settings.
 */
@Composable
internal fun EngineEnvPanel(s: EngineSettings) {
    val app = SynthKitApp.instance
    Panel("Engine debug env") {
        var envText by remember(s.extraEnv) { mutableStateOf(s.extraEnv) }
        OutlinedTextField(
            value = envText,
            onValueChange = { v -> envText = v; app.settings.update { it.copy(extraEnv = v.take(2000)) } },
            label = { Text("Extra engine env (KEY=VALUE)") },
            placeholder = { Text("GGML_VK_SERIALIZE_SUBMISSIONS=1\nGGML_VK_MAX_NODES_PER_SUBMIT=1") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        val parsed = remember(s.extraEnv) { EngineEnv.parseExtraEnv(s.extraEnv) }
        Text(
            "One per line or space-separated; GGML_* and ACE_* only. Vulkan tests: " +
                "GGML_VK_SERIALIZE_SUBMISSIONS=1 + GGML_VK_MAX_NODES_PER_SUBMIT=1 (names the crashing node), " +
                "GGML_VK_DISABLE_FUSION=1, GGML_VK_DISABLE_F16=1. The values show in the log's accelerator env line." +
                (if (parsed.vars.isNotEmpty()) " Active: ${parsed.vars.size}." else "") +
                (if (parsed.rejected.isNotEmpty()) " Ignored: ${parsed.rejected.joinToString(" ")}" else ""),
            style = MaterialTheme.typography.bodySmall,
            color = if (parsed.rejected.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Changes apply on the next render; the engine restarts by itself.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
