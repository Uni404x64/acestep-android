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
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.material3.RadioButton
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.CrashLog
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
    var pickedPath by remember { mutableStateOf<String?>(null) }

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
            pickedPath = path
        } else if (uri != null) {
            remoteError = "That location isn't a normal folder. Pick one on internal storage or an SD card."
        }
    }

    val allFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Back from the system screen: re-check access and create the folder.
        if (app.models.hasAllFilesAccess()) app.models.dir().mkdirs()
        refresh++
    }

    fun openAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val perApp = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"))
        runCatching { allFilesLauncher.launch(perApp) }
            .recoverCatching { allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            .onFailure {
                CrashLog.nonFatal("open All files access", it)
                Toast.makeText(context, "Couldn't open the All files access screen", Toast.LENGTH_LONG).show()
            }
    }

    fun chooseShared(path: String) {
        app.settings.update { it.copy(sharedModelDir = path) }
        if (app.models.hasAllFilesAccess()) {
            val ok = java.io.File(path).let { it.isDirectory || it.mkdirs() }
            Toast.makeText(
                context,
                if (ok) "Models will go to ${path.substringAfter("/0/")}" else "Couldn't create $path",
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            openAllFilesAccess()
        }
        refresh++
    }

    LaunchedEffect(pickedPath) { pickedPath?.let { chooseShared(it); pickedPath = null } }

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

        item {
            Panel("Model folder") {
                val shared = settings.sharedModelDir
                val defaultShared = app.models.defaultSharedDir().absolutePath
                val access = remember(refresh) { app.models.hasAllFilesAccess() }

                LocationOption(
                    selected = shared == null,
                    title = "App storage",
                    subtitle = "Removed if you uninstall the app",
                ) { app.settings.update { it.copy(sharedModelDir = null) }; refresh++ }
                LocationOption(
                    selected = shared == defaultShared,
                    title = "Download/SynthKit404/models",
                    subtitle = "Survives reinstalls. Needs All files access.",
                ) { chooseShared(defaultShared) }
                if (shared != null && shared != defaultShared) {
                    LocationOption(selected = true, title = shared, subtitle = "Folder you picked") {}
                }
                TextButton(onClick = { folderPicker.launch(null) }) { Text("Pick another folder") }

                if (shared != null) {
                    KeyValue("All files access", if (access) "Allowed" else "Not allowed yet")
                    if (!access) {
                        Text(
                            "The engine reads models by file path, so a shared folder needs All files access. " +
                                "Turn it on for SynthKit 404 on the next screen, then come back.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = { openAllFilesAccess() }) { Text("Allow All files access") }
                    } else if (!usable) {
                        Text("Can't create or write this folder.", color = MaterialTheme.colorScheme.error)
                    }
                }
                KeyValue("Free space", formatBytes(free))
                Text(
                    "GGUF files you already have can go straight into the shared folder.",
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
            val npuDit = ModelCatalog.NPU_DIT
            val rf = remote?.firstOrNull { it.name == npuDit }
            Panel("NPU-friendly DiT (Q8_0)") {
                Text(
                    "For the Hexagon NPU: ${npuDit.removeSuffix(".gguf")}. Q8_0 is the NPU's native format. " +
                        "The repo has no Q4_0 DiT. Bigger than the default Q5_K_M (2.5 vs 1.7 GB), so it needs more RAM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (rf != null) {
                    FileRow(rf, rf.name in localNames, dl.files[rf.name], onGet = { app.downloader.start(listOf(rf)) })
                }
                if (npuDit in localNames && settings.ditModel != npuDit) {
                    TextButton(onClick = { app.settings.update { it.copy(ditModel = npuDit) } }) { Text("Use it as the DiT") }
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

@Composable
private fun LocationOption(selected: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) Text("In use", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium)
    }
}
