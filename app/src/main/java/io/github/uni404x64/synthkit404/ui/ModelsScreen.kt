package io.github.uni404x64.synthkit404.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.models.DownloadState
import io.github.uni404x64.synthkit404.models.ModelCatalog
import io.github.uni404x64.synthkit404.models.ModelRole
import io.github.uni404x64.synthkit404.models.ModelStore
import io.github.uni404x64.synthkit404.models.RemoteFile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(padding: PaddingValues) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val dl by app.downloader.state.collectAsStateWithLifecycle()

    var remote by remember { mutableStateOf<List<RemoteFile>?>(null) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) } // bump to re-read local state
    var showAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { ModelCatalog.remoteFiles() }
            .onSuccess { remote = it }
            .onFailure { remoteError = it.message ?: "Could not reach Hugging Face" }
    }
    // Coming back from the All files access screen: re-check.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val path = uri?.let { ModelStore.treeUriToPath(it) }
        if (path != null) {
            app.settings.update { it.copy(sharedModelDir = path) }
            refresh++
        } else if (uri != null) {
            remoteError = "That location isn't a normal folder. Pick one on internal storage or an SD card."
        }
    }

    val pack = ModelCatalog.pack(settings.packId)
    val local = remember(refresh, dl, settings.sharedModelDir) { app.models.localModels() }
    val localNames = local.map { it.name }.toSet()
    val usable = remember(refresh, settings.sharedModelDir) { app.models.dirUsable() }
    val free = remember(refresh, dl, settings.sharedModelDir) { app.models.freeBytes() }
    val packFiles = remote?.filter { it.name in pack.files }.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Models", style = MaterialTheme.typography.headlineSmall) }

        item {
            Panel("Model folder") {
                val shared = settings.sharedModelDir
                Text(shared ?: "App storage (removed if you uninstall)")
                KeyValue("Free space", formatBytes(free))
                if (shared != null && !app.models.hasAllFilesAccess()) {
                    Text(
                        "A shared folder needs All files access so the engine can read the models by path.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}"))
                            runCatching { context.startActivity(i) }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }
                        }
                    }) { Text("Allow All files access") }
                } else if (!usable) {
                    Text("This folder can't be written.", color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        app.settings.update { it.copy(sharedModelDir = app.models.defaultSharedDir().absolutePath) }
                        refresh++
                    }) { Text("Use Download/SynthKit404") }
                    OutlinedButton(onClick = { folderPicker.launch(null) }) { Text("Pick folder") }
                }
                if (shared != null) {
                    TextButton(onClick = { app.settings.update { it.copy(sharedModelDir = null) }; refresh++ }) {
                        Text("Back to app storage")
                    }
                }
                Text(
                    "A shared folder survives reinstalls, so you never download the pack twice. " +
                        "GGUF files you already have can go straight in it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Panel("Pack") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModelCatalog.PACKS.forEach { p ->
                        FilterChip(selected = p.id == pack.id, onClick = {
                            app.settings.update { it.copy(packId = p.id) }
                        }, label = { Text(p.label.removePrefix("Mobile ")) })
                    }
                }
                Text(pack.note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    remote == null && remoteError == null -> Text("Reading the model list from Hugging Face...")
                    remote == null -> Text("Offline: ${remoteError}", color = MaterialTheme.colorScheme.error)
                    else -> {
                        val total = packFiles.sumOf { it.size }
                        val left = app.downloader.remainingBytes(packFiles)
                        KeyValue("Pack size", formatBytes(total))
                        KeyValue("Still to download", formatBytes(left))
                        packFiles.forEach { f -> FileRow(f, f.name in localNames, dl.files[f.name]) }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (dl.running) {
                                OutlinedButton(onClick = { app.downloader.pause() }) { Text("Pause") }
                            } else if (left > 0) {
                                Button(onClick = { app.downloader.start(packFiles) }, enabled = usable) {
                                    Text(if (dl.files.values.any { it is DownloadState.Paused }) "Resume" else "Download pack")
                                }
                            }
                        }
                    }
                }
                dl.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { app.downloader.clearError() }) { Text("Dismiss") }
                }
            }
        }

        item {
            Panel("Pick models") {
                Text(
                    "The engine uses the first model it finds for each role unless you pick one here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(ModelRole.LM, ModelRole.DIT).forEach { role ->
                    val options = local.filter { it.role == role }
                    val current = if (role == ModelRole.LM) settings.lmModel else settings.ditModel
                    Text(role.label, style = MaterialTheme.typography.labelLarge)
                    if (options.isEmpty()) Text("None downloaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    options.forEach { m ->
                        FilterChip(
                            selected = m.name == current,
                            onClick = {
                                val v = if (m.name == current) "" else m.name
                                app.settings.update {
                                    if (role == ModelRole.LM) it.copy(lmModel = v) else it.copy(ditModel = v)
                                }
                            },
                            label = { Text("${m.name.removeSuffix(".gguf")} (${formatBytes(m.size)})") },
                        )
                    }
                }
            }
        }

        item {
            Panel("All files in the repo") {
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Hide" else "Show ${remote?.size ?: 0} files") }
                if (showAll) {
                    remote.orEmpty().forEach { f ->
                        FileRow(f, f.name in localNames, dl.files[f.name], onGet = {
                            app.downloader.start(listOf(f))
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun FileRow(f: RemoteFile, present: Boolean, st: DownloadState?, onGet: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.name, style = MaterialTheme.typography.bodyMedium)
                val status = when {
                    present -> "Ready"
                    st is DownloadState.Running -> {
                        val eta = st.etaSec
                        "${formatBytes(st.done)} of ${formatBytes(st.total)}, ${formatBytes(st.bytesPerSec)}/s" +
                            if (eta >= 0) ", ${eta / 60} min left" else ""
                    }
                    st is DownloadState.Verifying -> "Checking SHA-256..."
                    st is DownloadState.Paused -> "Paused at ${formatBytes(st.done)}"
                    st is DownloadState.Failed -> "Failed: ${st.message}"
                    st is DownloadState.Queued -> "Queued"
                    else -> formatBytes(f.size)
                }
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (st is DownloadState.Failed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onGet != null && !present && st !is DownloadState.Running) {
                TextButton(onClick = onGet) { Text("Get") }
            }
        }
        if (st is DownloadState.Running) {
            LinearProgressIndicator(progress = { st.fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}
