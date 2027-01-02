package io.github.uni404x64.synthkit404.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.CrashLog
import io.github.uni404x64.synthkit404.engine.Hybrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * The hybrid renderer's files: the person's own YuE2 GGUFs (acoustic renderer and VAE) and
 * the sidecars audio.cpp reads, brought in by import or by a URL they paste. Nothing is
 * bundled, mirrored or linked by the app.
 */
object HybridFiles {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()
    @Volatile private var cancel = false
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followRedirects(true).build()
    }

    fun models() = SynthKitApp.instance.queue.hybridModels

    /** The first bytes of a GGUF. */
    private fun isGguf(f: File) = runCatching { f.inputStream().use { val b = ByteArray(4); it.read(b) == 4 && String(b) == "GGUF" } }.getOrDefault(false)

    suspend fun import(context: Context, uris: List<Uri>, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val m = models()
        val lines = ArrayList<String>()
        for ((i, uri) in uris.withIndex()) {
            val name = displayName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            withContext(Dispatchers.Main) { progress("Copying ${i + 1} of ${uris.size}: $name") }
            try {
                val target = m.targetFor(name)
                if (target == null) { lines += "✗ $name: not a .gguf, .json or .tiktoken file, skipped"; continue }
                target.parentFile?.mkdirs()
                val part = File(target.parentFile, target.name + ".part")
                context.contentResolver.openInputStream(uri)!!.use { inp -> part.outputStream().use { inp.copyTo(it, 1 shl 20) } }
                if (target.name.lowercase().endsWith(".gguf") && !isGguf(part)) { part.delete(); lines += "✗ $name: not a GGUF file"; continue }
                target.delete()
                if (!part.renameTo(target)) { part.delete(); error("couldn't finish the copy") }
                lines += "✓ ${target.name} (${formatBytes(target.length())})"
            } catch (t: Throwable) {
                CrashLog.nonFatal("hybrid import", t)
                lines += "✗ $name: ${t.message ?: t.javaClass.simpleName}"
            }
        }
        SynthKitApp.instance.engine.note("Hybrid import: " + lines.joinToString(" | "))
        lines.joinToString("\n")
    }

    /** A URL the person pasted; resumes a .part left by an earlier try. */
    fun download(url: String, onDone: () -> Unit) {
        if (_status.value?.startsWith("Downloading") == true) return
        cancel = false
        scope.launch {
            val clean = url.trim()
            try {
                if (!clean.startsWith("https://") && !clean.startsWith("http://")) throw IOException("That isn't a web address")
                val name = clean.substringBefore('?').substringBefore('#').substringAfterLast('/').let { java.net.URLDecoder.decode(it, "UTF-8") }
                val target = models().targetFor(name) ?: throw IOException("The address doesn't end in a .gguf, .json or .tiktoken file name")
                target.parentFile?.mkdirs()
                val part = File(target.parentFile, target.name + ".part")
                val have = if (part.isFile) part.length() else 0L
                val req = Request.Builder().url(clean).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("The server answered ${resp.code}")
                    val resumed = resp.code == 206
                    val body = resp.body ?: throw IOException("Empty answer")
                    val total = (body.contentLength().takeIf { it > 0 } ?: -1L).let { if (resumed && it > 0) it + have else it }
                    RandomAccessFile(part, "rw").use { raf ->
                        var done = if (resumed) have else 0L
                        raf.setLength(done); raf.seek(done)
                        val buf = ByteArray(1 shl 20)
                        var last = 0L
                        body.byteStream().use { inp ->
                            while (true) {
                                if (cancel) throw IOException("Stopped. Download again to pick up where it left off.")
                                val n = inp.read(buf); if (n < 0) break
                                raf.write(buf, 0, n); done += n
                                val now = System.currentTimeMillis()
                                if (now - last > 500) {
                                    last = now
                                    _status.value = "Downloading ${target.name}: ${formatBytes(done)}" + if (total > 0) " of ${formatBytes(total)}" else ""
                                }
                            }
                        }
                        if (total > 0 && done != total) throw IOException("The download was cut short at ${formatBytes(done)}. Download again to resume.")
                    }
                }
                if (target.name.lowercase().endsWith(".gguf") && !isGguf(part)) { part.delete(); throw IOException("That file isn't a GGUF") }
                target.delete()
                if (!part.renameTo(target)) throw IOException("Couldn't finish the download")
                _status.value = "✓ ${target.name} (${formatBytes(target.length())})"
            } catch (t: Throwable) {
                _status.value = "✗ ${t.message ?: t.javaClass.simpleName}"
            }
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun stop() { cancel = true }
    fun clearStatus() { _status.value = null }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()
}

/** Engine and models → Hybrid renderer: the YuE2 files, how they got here and what's missing. */
@Composable
internal fun HybridPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<File?>(null) }
    val dl by HybridFiles.status.collectAsStateWithLifecycle()
    val m = remember(tick, dl) { HybridFiles.models() }
    val main = remember(tick, dl) { m.main() }
    val vae = remember(tick, dl) { m.vae() }
    val sidecars = remember(tick, dl) { Hybrid.SIDECARS.map { File(m.sidecarDir, it) } }
    val standalone = remember(tick, dl) { m.standalone() }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = "Copying ${uris.size} file(s)..."
        scope.launch { report = HybridFiles.import(context, uris) { busy = it }; busy = null; tick++ }
    }
    Panel("Hybrid renderer (YuE2 GGUFs)") {
        Text(
            "Bring your own YuE2 files in audio.cpp's layout: the acoustic renderer GGUF (Q4_0, Q8_0 or BF16), " +
                "the VAE GGUF (F32 is cleanest, F16 uses less memory) and the four sidecars (three .json and the .tiktoken). " +
                "A single-file export like RS-FTW carries its VAE and sidecars inside. Then pick Hybrid under Renderer in Tune.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        @Composable
        fun fileRow(label: String, f: File?, note: String? = null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (f != null || note != null) "✓ " else "✗ ") + label +
                        (f?.let { if (it.name == label) " (${formatBytes(it.length())})" else ": ${it.name} (${formatBytes(it.length())})" } ?: ": ${note ?: "missing"}"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (f != null || note != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                if (f != null) IconButton(onClick = { pendingDelete = f }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete ${f.name}", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        fileRow("Acoustic renderer", main)
        fileRow("VAE", vae, if (standalone) "inside the single file" else null)
        if (standalone) fileRow("Sidecars", null, "inside the single file")
        else sidecars.forEach { f -> fileRow(f.name, f.takeIf { it.isFile }) }
        Text(if (m.ready) "Ready for the hybrid renderer." else "Still needed: ${m.missing().joinToString()}.",
            style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { importer.launch(arrayOf("*/*")) }, enabled = busy == null, modifier = Modifier.fillMaxWidth()) {
            Text(busy ?: "Import files")
        }
        OutlinedTextField(url, { url = it.trim() }, label = { Text("Or paste a direct file URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val downloading = dl?.startsWith("Downloading") == true
        Row(Modifier.fillMaxWidth()) {
            Button(onClick = { HybridFiles.download(url) { tick++ } }, enabled = url.isNotBlank() && !downloading, modifier = Modifier.weight(1f)) { Text("Download") }
            if (downloading) TextButton(onClick = { HybridFiles.stop() }) { Text("Stop") }
        }
        dl?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        report?.let { r ->
            Text(r, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { report = null }) { Text("Dismiss") }
        }
        Text(
            "SynthKit 404 ships no model weights and links to none. Weights you add keep their own upstream licenses, " +
                "which are separate from the app's MIT license. Getting them lawfully and following their terms is up to you.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    pendingDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this file?") },
            text = { Text("${f.name}\nFrees ${formatBytes(f.length())}.") },
            confirmButton = {
                TextButton(onClick = { pendingDelete = null; HybridFiles.models().delete(f); tick++ }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}
