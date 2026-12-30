package io.github.uni404x64.synthkit404.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import io.github.uni404x64.synthkit404.engine.EngineState
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.engine.NpuCheck
import io.github.uni404x64.synthkit404.models.DeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import io.github.uni404x64.synthkit404.models.ModelVariants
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
    var showBf16 by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<java.io.File?>(null) }
    val scope = rememberCoroutineScope()
    val jobs by app.queue.jobs.collectAsStateWithLifecycle()
    val busy = jobs.any { it.state is GenState.Running || it.state is GenState.Queued }
    val npuState = NpuCheck.state
    val device = remember(npuState) { runCatching { DeviceInfo.read(context, NpuCheck.available) }.getOrNull() }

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
    // catalog.json lives in the model folder: read it again whenever the folder changes.
    LaunchedEffect(settings.sharedModelDir, refresh) {
        withContext(Dispatchers.IO) { runCatching { app.models.reloadCatalog() } }
    }
    val catLoaded by app.models.catalog.collectAsStateWithLifecycle()
    val custom = catLoaded.catalog

    val pack = ModelCatalog.pack(settings.packId)
    val local = remember(refresh, dl, settings.sharedModelDir) { app.models.localModels() }
    val localNames = local.map { it.name }.toSet()
    val usable = remember(refresh, settings.sharedModelDir) { app.models.dirUsable() }
    val free = remember(refresh, dl, settings.sharedModelDir) { app.models.freeBytes() }
    // Built-in pack files, with any catalog.json override or hide applied.
    val packFiles = remote?.let { live ->
        pack.files.mapNotNull { n ->
            val lf = live.firstOrNull { it.name == n }
            if (custom == null) lf else custom.resolve(n, lf)
        }
    }.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {

        device?.let { d ->
            item {
                Text(
                    d.pill,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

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
            CatalogPanel(remote, local.associate { it.name to it.size }, dl, device, showBf16, onBf16 = { showBf16 = it }, usable = usable,
                loaded = catLoaded)
        }

        item {
            Panel("On this phone") {
                val files = remember(refresh, dl, settings.sharedModelDir) { app.models.allModelFiles() }
                if (files.isEmpty()) Text("No model files yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy) {
                    Text("Deleting is off while a render runs.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                files.forEach { f ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name.removeSuffix(".part"), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                formatBytes(f.length()) + if (f.name.endsWith(".part")) " · unfinished download" else
                                    (if (f.name == settings.ditModel || f.name == settings.lmModel) " · selected" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { pendingDelete = f }, enabled = !busy) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete ${f.name}",
                                tint = if (busy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        remote?.let { live ->
            val other = ModelVariants.unlisted(live)
            if (other.isNotEmpty()) item {
                Panel("Other files in the repo") {
                    TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Hide" else "Show ${other.size} files") }
                    if (showAll) other.forEach { f ->
                        FileRow(f, f.name in localNames, dl.files[f.name], onGet = { app.downloader.start(listOf(f)) })
                    }
                }
            }
        }
    }

    pendingDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this model?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(f.name, style = MaterialTheme.typography.bodyMedium)
                    Text("Frees ${formatBytes(f.length())}.", style = MaterialTheme.typography.bodySmall)
                    if (f.name == settings.ditModel || f.name == settings.lmModel) {
                        Text("It's selected now; that slot goes back to auto.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = f
                    pendingDelete = null
                    scope.launch { deleteModel(context, target.name) { refresh++ } }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

/**
 * Delete one model file: refused while a render runs; a running but idle
 * engine is stopped first (it may hold the file open); a slot that pointed
 * at the file goes back to auto.
 */
internal suspend fun deleteModel(context: android.content.Context, name: String, done: () -> Unit) {
    val app = SynthKitApp.instance
    val jobs = app.queue.jobs.value
    if (jobs.any { it.state is GenState.Running || it.state is GenState.Queued }) {
        Toast.makeText(context, "A render is running. Delete it after the render.", Toast.LENGTH_LONG).show(); return
    }
    val dl = app.downloader.state.value
    if (dl.running && dl.files[name.removeSuffix(".part")].let { it is DownloadState.Running || it is DownloadState.Queued }) {
        Toast.makeText(context, "Pause the download first.", Toast.LENGTH_LONG).show(); return
    }
    if (app.engine.state.value !is EngineState.Stopped) app.engine.kill()
    val ok = withContext(Dispatchers.IO) { app.models.delete(name) }
    if (ok) {
        app.downloader.forget(name)
        app.settings.update {
            it.copy(
                ditModel = if (it.ditModel == name) "" else it.ditModel,
                lmModel = if (it.lmModel == name) "" else it.lmModel,
                flashLm = if (it.flashLm == name) "" else it.flashLm,
                flashDit = if (it.flashDit == name) "" else it.flashDit,
                flashDecoder = if (it.flashDecoder == name) "" else it.flashDecoder,
            )
        }
        app.engine.note("Deleted model $name")
    }
    Toast.makeText(context, if (ok) "Deleted ${name.removeSuffix(".part")}" else "Couldn't delete $name", Toast.LENGTH_SHORT).show()
    done()
}

/**
 * The whole MIT GGUF repo as variant chips + quant pills per group. Quants
 * come from the live file list, so a quant the repo doesn't have is never
 * offered; offline, the built-in list shows but nothing can download.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CatalogPanel(
    remote: List<RemoteFile>?, localSizes: Map<String, Long>, dl: io.github.uni404x64.synthkit404.models.DownloaderState,
    device: DeviceInfo?, showBf16: Boolean, onBf16: (Boolean) -> Unit, usable: Boolean,
    loaded: io.github.uni404x64.synthkit404.models.CustomCatalog.Loaded,
) {
    val custom = loaded.catalog
    val app = SynthKitApp.instance
    val localNames = localSizes.keys
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val ram = device?.ramGb ?: 0
    val recommended = remember(ram, custom) {
        (if (ram > 0) ModelVariants.recommended(ram) else emptySet()) +
            custom?.entries.orEmpty().filter { it.recommended && !it.disabled }.map { "${it.id}.gguf" }
    }
    Panel("Model catalog") {
        Text(
            "Every model in Serveurperso/ACE-Step-1.5-GGUF (MIT). ★ = recommended for this phone. " +
                "The engine loads one model at a time, so the size that matters is the biggest single file.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CustomCatalogBar(loaded)
        if (remote == null) {
            Text("Offline: showing the built-in list; downloads need a connection.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(Modifier.fillMaxWidth().clickable { onBf16(!showBf16) }, verticalAlignment = Alignment.CenterVertically) {
            Text("Show BF16 (desktop / high-RAM)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = showBf16, onCheckedChange = onBf16)
        }
        ModelVariants.Group.entries.forEach { group ->
            var more by rememberSaveable(group) { mutableStateOf(false) }
            val all = ModelVariants.VARIANTS.filter { it.group == group }
            fun files(v: ModelVariants.Variant) = ModelVariants.quants(v, remote)
                .filter { showBf16 || !ModelVariants.isFullPrecision(it) || v.base == "vae" }
                .map { ModelVariants.fileName(v.base, it) }
                .filter { custom?.isDisabled(it) != true }
            // A variant whose every file catalog.json hides drops out; a group with none left is skipped.
            val shown = all.filter { (!it.more || more) && (custom == null || files(it).isNotEmpty()) }
            if (shown.isEmpty()) return@forEach
            val start = shown.firstOrNull { v -> files(v).any { it in recommended || it in localNames } } ?: shown.first()
            var picked by rememberSaveable(group) { mutableStateOf(start.base) }
            val v = shown.firstOrNull { it.base == picked } ?: shown.first()
            Spacer(Modifier.height(6.dp))
            Text(group.label, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEach { x ->
                    val star = files(x).any { it in recommended }
                    FilterChip(selected = x.base == v.base, onClick = { picked = x.base },
                        label = { Text(x.label + if (star) " ★" else "") })
                }
                if (all.any { it.more }) {
                    TextButton(onClick = { more = !more }) { Text(if (more) "Fewer" else "More variants") }
                }
            }
            val names = files(v)
            if (names.isEmpty()) Text("No files for this variant in the repo.", style = MaterialTheme.typography.bodySmall)
            names.forEach { builtinName ->
                val live = remote?.firstOrNull { it.name == builtinName }
                // catalog.json can point a built-in entry at another url or file name.
                val rf = if (custom == null) live else custom.resolve(builtinName, live)?.takeIf { live != null || custom.overrideFor(builtinName) != null }
                val name = rf?.name ?: builtinName
                val quant = ModelVariants.split(builtinName)?.second ?: builtinName
                val present = name in localNames
                val st = dl.files[name]
                val label = custom?.overrideFor(builtinName)?.takeIf { "license_label" in it.given }?.licenseLabel
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val rec = builtinName in recommended
                        Text(quant + (if (rec) "  ★ Recommended" else "") + (label?.let { "  · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium,
                            color = if (rec) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        val size = rf?.size ?: 0L
                        val status = when {
                            present -> "Ready · " + formatBytes(localSizes[name] ?: size)
                            st is DownloadState.Running -> "${formatBytes(st.done)} of ${formatBytes(st.total)}"
                            st is DownloadState.Verifying -> "Checking SHA-256..."
                            st is DownloadState.Paused -> "Paused at ${formatBytes(st.done)}"
                            st is DownloadState.Failed -> "Failed: ${st.message}"
                            st is DownloadState.Queued -> "Queued"
                            size > 0 -> formatBytes(size)
                            else -> ""
                        }
                        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (size > 0 && ModelVariants.tightForRam(size, ram)) {
                            Text("May be tight for your RAM", style = MaterialTheme.typography.bodySmall, color = Color(0xFFE0A030))
                        }
                    }
                    when {
                        present && group.role != null -> {
                            val inUse = if (group.role == ModelRole.LM) settings.lmModel == name else settings.ditModel == name
                            TextButton(onClick = {
                                app.settings.update {
                                    if (group.role == ModelRole.LM) it.copy(lmModel = if (inUse) "" else name)
                                    else it.copy(ditModel = if (inUse) "" else name)
                                }
                            }) { Text(if (inUse) "In use" else "Use") }
                        }
                        present -> Text("Ready", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        rf != null && st !is DownloadState.Running && st !is DownloadState.Queued ->
                            TextButton(onClick = { app.downloader.start(listOf(rf)) }, enabled = usable && !dl.running) { Text("Get") }
                    }
                }
                if (st is DownloadState.Running) {
                    LinearProgressIndicator(progress = { st.fraction }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        custom?.let { CustomEntriesSection(it, remote, localSizes, dl, usable) }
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
