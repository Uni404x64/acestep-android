package io.github.uni404x64.synthkit404.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.EngineSettings
import io.github.uni404x64.synthkit404.engine.NpuCheck
import io.github.uni404x64.synthkit404.models.AddModel
import io.github.uni404x64.synthkit404.models.AddModel.withChoice
import io.github.uni404x64.synthkit404.models.AddModelFetch
import io.github.uni404x64.synthkit404.models.DeviceInfo
import io.github.uni404x64.synthkit404.models.DownloadState
import io.github.uni404x64.synthkit404.models.RemoteFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A source whose files are downloading; when they're all here the app asks "Ready. Switch to it?". */
object AddModelPending {
    var source by mutableStateOf<Pair<AddModel.Source, AddModel.Plan>?>(null)
}

/** Settings → Models: "+ Add model" and the models added so far, each with a trash button. */
@Composable
internal fun AddedModelsPanel() {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources by app.models.sources.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<AddModel.Source?>(null) }

    Panel("Add a model") {
        Text(
            "Paste a Hugging Face repo, or let any AI chatbot pick the best one for this phone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Add model") }
        sources.forEach { s ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    val here = s.files.count { app.models.has(it.second) }
                    Text(
                        (if (s.engine == EngineSettings.ENGINE_ACEMUSIC) "ACE Music Flash" else "ACE-Step 1.5") +
                            " · ${s.license} · $here of ${s.files.size} files here",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { removing = s }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove ${s.title}", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (adding) AddModelDialog(onDismiss = { adding = false })

    removing?.let { s ->
        var alsoFiles by remember(s.id) { mutableStateOf(false) }
        val busy = app.queue.jobs.value.any {
            it.state is io.github.uni404x64.synthkit404.engine.GenState.Running || it.state is io.github.uni404x64.synthkit404.engine.GenState.Queued
        }
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${s.title}?") },
            text = {
                Column {
                    Text("It leaves the Models list.")
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { alsoFiles = !alsoFiles }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = alsoFiles, onCheckedChange = { alsoFiles = it }, enabled = !busy)
                        Text("Also delete its downloaded files")
                    }
                    if (busy) Text("Deleting files is off while a render runs.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = s
                    removing = null
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { app.models.removeSource(target.id) } }
                        if (alsoFiles && !busy) {
                            // Files another added model still uses stay.
                            val others = app.models.sources.value.flatMap { o -> o.files.map { it.second } }.toSet()
                            target.files.map { it.second }.filter { it !in others }.forEach { name ->
                                if (app.models.has(name)) deleteModel(context, name) {}
                            }
                        }
                        Toast.makeText(context, "Removed ${target.title}", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

/** Paste box, Paste, Ask an AI, Cancel, Add; then the summary card. */
@Composable
private fun AddModelDialog(onDismiss: () -> Unit) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<AddModel.Plan?>(null) }
    var picking by remember { mutableStateOf(false) }
    val device = remember { runCatching { DeviceInfo.read(context, NpuCheck.available) }.getOrNull() }
    val ram = device?.ramGb ?: 8
    val dl by app.downloader.state.collectAsStateWithLifecycle()
    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_SHORT).show()
    fun localSizes(): Map<String, Long> = app.models.localModels().associate { it.name to it.size }
    fun startGet(p: AddModel.Plan) {
        val source = AddModel.Source(
            id = (p.repo ?: p.title).lowercase(), title = p.title, repo = p.repo,
            engine = p.engine.id,
            files = p.picks.filter { !it.builtin }.map { it.slot.role to it.localName },
            license = p.license, addedAt = System.currentTimeMillis(),
        )
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { app.models.addSource(source) } }
            val files = p.toDownload.map { RemoteFile(it.localName, it.file.size, it.file.sha256, it.file.url) }
            AddModelPending.source = source to p
            if (files.isNotEmpty()) app.downloader.start(files)
            onDismiss()
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth().systemBarsPadding().imePadding().padding(12.dp),
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val p = plan
                if (p == null) {
                    Text("Add a model", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = text, onValueChange = { text = it; error = null },
                        placeholder = { Text("owner/repo, owner/repo @Q8_0, a link, or the AI's whole answer") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 220.dp),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val clip = readClipboard(context)
                            if (clip.isNullOrBlank()) toast("The clipboard is empty") else { text = clip; error = null }
                        }, modifier = Modifier.weight(1f)) { Text("Paste") }
                        OutlinedButton(onClick = {
                            val free = (app.models.freeBytes() / 1_073_741_824L).toInt()
                            val accel = if (device?.npu == true) "Hexagon NPU" else "GPU and CPU (no NPU found)"
                            copyPlain(context, AddModel.aiPrompt(device?.soc ?: "Unknown chip", ram, accel, free, app.settings.value.isFlash))
                            toast("Prompt copied. Paste it into any AI chatbot, then paste its answer here.")
                        }, modifier = Modifier.weight(1f)) { Text("Ask an AI") }
                    }
                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Reading the repo and checking each file...", style = MaterialTheme.typography.bodySmall)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(onClick = {
                            busy = true; error = null
                            scope.launch {
                                val pastes = AddModel.parseAll(text)
                                val local = withContext(Dispatchers.IO) { localSizes() }
                                val slots = withContext(Dispatchers.IO) { runCatching { app.models.localSlots() }.getOrDefault(emptySet()) }
                                AddModelFetch.resolveFirst(pastes, ram, local, slots)
                                    .onSuccess { plan = it }
                                    .onFailure { e -> error = (e as? AddModel.FailureException)?.message ?: AddModel.message(AddModel.Failure.Other(e.message ?: "Something went wrong")) }
                                busy = false
                            }
                        }, enabled = text.isNotBlank() && !busy, modifier = Modifier.weight(1f)) { Text("Add") }
                    }
                } else {
                    Summary(p, ram, picking, onPick = { picking = !picking }, onChoose = { slot, f -> plan = p.withChoice(slot, f, localSizes()) })
                    if (dl.running) Text("Another download is running. Get it starts when you tap it again after that one.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val total = p.downloadBytes
                    Button(onClick = {
                        if (dl.running) toast("Wait for the current download to finish")
                        else startGet(p)
                    }, enabled = p.missing.isEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text(if (total > 0) "Get it (${formatBytes(total)})" else if (p.toDownload.isEmpty()) "Use it (already here)" else "Get it")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { plan = null; picking = false }, modifier = Modifier.weight(1f)) { Text("Back") }
                        TextButton(onClick = { picking = !picking }, modifier = Modifier.weight(1f)) {
                            Text(if (picking) "Hide files" else "Pick files myself")
                        }
                    }
                }
            }
        }
    }
}

/** The one clean card: repo, engine, the tier picked, license (tap to read), then the files when picking. */
@Composable
private fun Summary(
    p: AddModel.Plan, ram: Int, picking: Boolean, onPick: () -> Unit,
    onChoose: (AddModel.Slot, AddModel.Candidate) -> Unit,
) {
    val context = LocalContext.current
    Text(p.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Text("Works with ${p.engine.label}", color = MaterialTheme.colorScheme.primary)
    val main = p.picks.filter { !it.builtin }
    Text("Selected: ${p.tierLabel} (${formatBytes(main.sumOf { it.file.size })})" +
        if (p.requestedQuant == null && p.repo != null) " for $ram GB RAM" else "")
    Text(
        "License: ${p.license}" + if (p.licenseUrl != null) ", tap to read" else "",
        color = if (p.licenseUrl != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        textDecoration = if (p.licenseUrl != null) TextDecoration.Underline else null,
        modifier = Modifier.clickable(enabled = p.licenseUrl != null) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.licenseUrl))) }
        },
    )
    val fills = p.picks.filter { it.builtin && !it.present }
    if (fills.isNotEmpty()) {
        Text("Also gets ${fills.joinToString { it.slot.label.lowercase() }} from the built-in MIT repo, since this one doesn't include it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (p.missing.isNotEmpty()) {
        Text("Missing: ${p.missing.joinToString { it.label }}. This repo doesn't have it and the phone doesn't either, so it can't run yet.",
            color = MaterialTheme.colorScheme.error)
    }
    val here = p.picks.count { it.present }
    if (here > 0) Text("$here of ${p.picks.size} files are already on this phone.", style = MaterialTheme.typography.bodySmall)
    if (picking) {
        p.choices.forEach { (slot, files) ->
            Text(slot.label, style = MaterialTheme.typography.labelLarge)
            val chosen = p.picks.filter { it.slot == slot }.map { it.file.path }.toSet()
            files.sortedBy { AddModel.qualityRank(it.quant ?: "") }.forEach { f ->
                Row(Modifier.fillMaxWidth().clickable { onChoose(slot, f) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = f.path in chosen, onClick = { onChoose(slot, f) })
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.bodySmall)
                        Text(listOfNotNull(f.quant, f.size.takeIf { it > 0 }?.let(::formatBytes)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/**
 * Shown over every tab: once the files of a model added with Get it are all
 * here, "Ready. Switch to it?" Switch picks the engine and puts each file in
 * its slot.
 */
@Composable
internal fun AddModelSwitchPrompt() {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val pending = AddModelPending.source ?: return
    val dl by app.downloader.state.collectAsStateWithLifecycle()
    val (source, plan) = pending
    val names = plan.picks.map { it.localName }
    var ready by remember(source.id) { mutableStateOf(false) }
    LaunchedEffect(dl, source.id) {
        val failed = names.any { dl.files[it] is DownloadState.Failed }
        if (failed) {
            Toast.makeText(context, "${source.title}: a download failed. Settings → Engine and models shows why.", Toast.LENGTH_LONG).show()
            AddModelPending.source = null
            return@LaunchedEffect
        }
        ready = withContext(Dispatchers.IO) { names.all { app.models.has(it) } }
    }
    if (!ready) return
    AlertDialog(
        onDismissRequest = { AddModelPending.source = null },
        title = { Text("Ready. Switch to it?") },
        text = { Text("${source.title} runs on ${plan.engine.label}. Switch puts each file in its slot.") },
        confirmButton = {
            TextButton(onClick = {
                app.settings.update { s -> switchTo(s, plan) }
                app.engine.markModelsChanged()
                AddModelPending.source = null
                Toast.makeText(context, "Switched to ${source.title}", Toast.LENGTH_SHORT).show()
            }) { Text("Switch") }
        },
        dismissButton = { TextButton(onClick = { AddModelPending.source = null }) { Text("Not now") } },
    )
}

private fun switchTo(s: EngineSettings, plan: AddModel.Plan): EngineSettings {
    fun name(role: String) = plan.picks.firstOrNull { it.slot.role == role }?.localName
    return when (plan.engine) {
        AddModel.Engine.ACESTEP -> s.copy(
            engineType = EngineSettings.ENGINE_ACESTEP,
            lmModel = name("lm") ?: s.lmModel,
            ditModel = name("dit") ?: s.ditModel,
        )
        AddModel.Engine.ACEMUSIC -> s.copy(
            engineType = EngineSettings.ENGINE_ACEMUSIC,
            flashLm = name("lm") ?: s.flashLm,
            flashDit = name("dit") ?: s.flashDit,
            flashDecoder = name("decoder") ?: s.flashDecoder,
            flashHissy = name("hissyfilter") ?: s.flashHissy,
        )
    }
}
