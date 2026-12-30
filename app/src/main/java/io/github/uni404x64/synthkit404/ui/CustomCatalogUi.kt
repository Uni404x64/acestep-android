package io.github.uni404x64.synthkit404.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.models.CustomCatalog
import io.github.uni404x64.synthkit404.models.DownloadState
import io.github.uni404x64.synthkit404.models.DownloaderState
import io.github.uni404x64.synthkit404.models.RemoteFile
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * The Custom catalog bar inside the Model catalog card: what catalog.json
 * holds (or its error), then Edit JSON, Import, Copy and Reset.
 */
@Composable
internal fun CustomCatalogBar(loaded: CustomCatalog.Loaded) {
    val app = SynthKitApp.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<String?>(null) }
    var askUrl by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_SHORT).show()

    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().take(MAX_BYTES).toByteArray().decodeToString() }
                }.getOrNull()
            }
            if (text == null) toast("Couldn't read that file") else editing = text
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Custom catalog", style = MaterialTheme.typography.titleSmall)
        val c = loaded.catalog
        val line = when {
            loaded.error != null -> "catalog.json has an error, so the built-in catalog is in use: ${loaded.error}"
            c != null -> "catalog.json: ${c.entries.count { !it.disabled }} entries" +
                (if (c.entries.any { it.disabled }) ", ${c.entries.count { it.disabled }} hidden" else "") +
                (if (c.packs.isNotEmpty()) ", ${c.packs.size} packs" else "")
            else -> "No catalog.json in the model folder. Add your own GGUF sources here."
        }
        Text(line, style = MaterialTheme.typography.bodySmall,
            color = if (loaded.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { editing = loaded.text ?: CustomCatalog.TEMPLATE }, modifier = Modifier.weight(1f)) { Text("Edit JSON") }
            OutlinedButton(onClick = { askUrl = true }, modifier = Modifier.weight(1f)) { Text("Import") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                copyPlain(context, loaded.text ?: CustomCatalog.TEMPLATE)
                toast(if (loaded.text != null) "catalog.json copied" else "Template copied")
            }, modifier = Modifier.weight(1f)) { Text(if (loaded.text != null) "Copy catalog" else "Copy template") }
            OutlinedButton(onClick = { confirmReset = true }, enabled = loaded.present, modifier = Modifier.weight(1f)) { Text("Reset") }
        }
    }

    if (askUrl) {
        ImportDialog(
            onFile = { askUrl = false; importFile.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
            onText = { askUrl = false; editing = it },
            onDismiss = { askUrl = false },
        )
    }
    editing?.let { start ->
        CatalogEditor(start, onDismiss = { editing = null }) { text ->
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { app.models.saveCatalog(text) } }
                r.onSuccess { l ->
                    editing = null
                    toast(if (l.error == null) "catalog.json saved and loaded" else "Saved, but it has an error: ${l.error}")
                }.onFailure { toast("Couldn't write catalog.json: ${it.message ?: it.javaClass.simpleName}") }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset the catalog?") },
            text = { Text("Deletes catalog.json from the model folder and goes back to the built-in catalog. Downloaded models stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { app.models.resetCatalog() } }
                        toast("Back to the built-in catalog")
                    }
                }) { Text("Reset", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/** Import from a file, or fetch from a pasted https link; either one opens the editor to check it first. */
@Composable
private fun ImportDialog(onFile: () -> Unit, onText: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a catalog") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onFile, modifier = Modifier.fillMaxWidth()) { Text("From a file") }
                Text("Or paste a link to a catalog.json:", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = url, onValueChange = { url = it.trim(); error = null },
                    placeholder = { Text("https://…/catalog.json") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Text("You'll see it in the editor and can check it before anything is saved.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = url.startsWith("https://") && !busy, onClick = {
                busy = true
                scope.launch {
                    runCatching { fetchText(url) }
                        .onSuccess { onText(it) }
                        .onFailure { error = "Couldn't fetch it: ${it.message ?: it.javaClass.simpleName}" }
                    busy = false
                }
            }) { Text("Fetch") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Monospace editor with live checking. Save & Reload only when the JSON checks out. */
@Composable
private fun CatalogEditor(start: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    val check = remember(text) { CustomCatalog.parse(text) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize().imePadding(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("catalog.json", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { text = CustomCatalog.TEMPLATE }) { Text("Template") }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 15.sp),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                )
                when (check) {
                    is CustomCatalog.Result.Ok -> Text(
                        "✓ Valid: ${check.catalog.entries.size} entries, ${check.catalog.packs.size} packs",
                        color = Color(0xFF3DDC84), style = MaterialTheme.typography.bodySmall,
                    )
                    is CustomCatalog.Result.Bad -> Text("✗ ${check.message}", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(onClick = { onSave(text) }, enabled = check is CustomCatalog.Result.Ok, modifier = Modifier.weight(1f)) {
                        Text("Save & Reload")
                    }
                }
            }
        }
    }
}

/**
 * The entries catalog.json adds, grouped by engine, then group, then
 * variant, plus its packs. Get downloads from the entry's url; Use routes the
 * file to its engine's slot.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomEntriesSection(
    catalog: CustomCatalog.Catalog,
    live: List<RemoteFile>?,
    localSizes: Map<String, Long>,
    dl: DownloaderState,
    usable: Boolean,
) {
    val app = SynthKitApp.instance
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val added = remember(catalog, live) { catalog.added(CustomCatalog.builtinIds(live)) }
    if (added.isEmpty() && catalog.packs.isEmpty()) return
    Spacer(Modifier.height(6.dp))
    added.groupBy { it.engine }.forEach { (engine, list) ->
        Text(if (engine == "acemusic") "ACE Music Flash" else "ACE-Step 1.5", style = MaterialTheme.typography.titleSmall)
        list.groupBy { it.group }.forEach { (group, inGroup) ->
            Text(group, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            inGroup.sortedWith(compareBy({ it.variant }, { it.quant })).forEach { e ->
                val present = e.filename in localSizes
                val st = dl.files[e.filename]
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(listOf(e.variant, e.quant).filter { it.isNotBlank() }.joinToString(" · ") +
                            (if (e.recommended) "  ★" else ""), style = MaterialTheme.typography.bodyMedium)
                        val status = when {
                            present -> "Ready · " + formatBytes(localSizes[e.filename] ?: 0L)
                            st is DownloadState.Running -> "${formatBytes(st.done)} of ${formatBytes(st.total)}"
                            st is DownloadState.Verifying -> "Checking SHA-256..."
                            st is DownloadState.Paused -> "Paused at ${formatBytes(st.done)}"
                            st is DownloadState.Failed -> "Failed: ${st.message}"
                            st is DownloadState.Queued -> "Queued"
                            e.url == null -> "Not on this phone: copy ${e.filename} into the model folder"
                            e.sizeBytes != null -> formatBytes(e.sizeBytes)
                            else -> "Size shown when the download starts"
                        }
                        Text("${e.role} · ${e.licenseLabel} · $status", style = MaterialTheme.typography.bodySmall,
                            color = if (st is DownloadState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val slot = slotFor(e, settings)
                    when {
                        present && slot != null -> TextButton(onClick = { app.settings.update { slot.toggle(it) } }) {
                            Text(if (slot.inUse) "In use" else "Use")
                        }
                        present -> Text("Ready", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        e.url != null && st !is DownloadState.Running && st !is DownloadState.Queued ->
                            TextButton(onClick = { app.downloader.start(listOf(e.toRemote())) }, enabled = usable && !dl.running) { Text("Get") }
                    }
                }
                if (st is DownloadState.Running) LinearProgressIndicator(progress = { st.fraction }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (catalog.packs.isNotEmpty()) {
        Text("Custom packs", style = MaterialTheme.typography.titleSmall)
        catalog.packs.forEach { p ->
            val files = catalog.packFiles(p, live)
            val left = app.downloader.remainingBytes(files.filter { it.size > 0 })
            val missing = files.count { it.name !in localSizes }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        listOfNotNull(p.note.ifBlank { null }, "${files.size} files",
                            if (missing == 0) "all on this phone" else "$missing to get" + (if (left > 0) ", ${formatBytes(left)}" else ""),
                            if (files.size < p.entryIds.size) "${p.entryIds.size - files.size} sideload-only" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (missing > 0) TextButton(onClick = { app.downloader.start(files) }, enabled = usable && !dl.running) { Text("Get pack") }
            }
        }
    }
}

/** Which engine slot an entry fills, and whether it's the one in use. Text encoder and VAE are found automatically. */
private class Slot(val inUse: Boolean, val toggle: (io.github.uni404x64.synthkit404.data.EngineSettings) -> io.github.uni404x64.synthkit404.data.EngineSettings)

private fun slotFor(e: CustomCatalog.Entry, s: io.github.uni404x64.synthkit404.data.EngineSettings): Slot? {
    val f = e.filename
    return when (e.engine to e.role) {
        "acestep" to "lm" -> Slot(s.lmModel == f) { it.copy(lmModel = if (it.lmModel == f) "" else f) }
        "acestep" to "dit" -> Slot(s.ditModel == f) { it.copy(ditModel = if (it.ditModel == f) "" else f) }
        "acemusic" to "lm" -> Slot(s.flashLm == f) { it.copy(flashLm = if (it.flashLm == f) "" else f) }
        "acemusic" to "dit" -> Slot(s.flashDit == f) { it.copy(flashDit = if (it.flashDit == f) "" else f) }
        "acemusic" to "decoder" -> Slot(s.flashDecoder == f) { it.copy(flashDecoder = if (it.flashDecoder == f) "" else f) }
        else -> null
    }
}

private const val MAX_BYTES = 1 shl 20

private val fetcher by lazy {
    OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(true).build()
}

/** GET a catalog over https, at most 1 MB. */
private suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
    require(url.startsWith("https://")) { "only https links" }
    fetcher.newCall(Request.Builder().url(url).build()).execute().use { r ->
        if (!r.isSuccessful) error("HTTP ${r.code}")
        val body = r.body ?: error("empty answer")
        val bytes = body.byteStream().use { input ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                buf.write(chunk, 0, n)
                if (buf.size() > MAX_BYTES) error("bigger than 1 MB")
            }
            buf.toByteArray()
        }
        bytes.decodeToString()
    }
}
