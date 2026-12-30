package io.github.uni404x64.synthkit404.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.uni404x64.synthkit404.data.CrashLog
import io.github.uni404x64.synthkit404.engine.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file name Android's save picker will take: the song title plus its own extension. */
internal fun saveName(t: Track): String {
    val ext = t.audio.extension.ifBlank { "mp3" }
    val base = t.title.ifBlank { "SynthKit 404 song" }
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
        .replace(Regex("\\s+"), " ").trim().take(80).trimEnd('.', ' ')
        .ifBlank { "SynthKit 404 song" }
    return "$base.$ext"
}

/**
 * "Save to…": opens Android's save picker (any folder, any name) and copies
 * the song there in its own format. The song stays in the Library; its
 * generation.log stays in the track folder. Returns the function to call.
 */
@Composable
fun rememberSaveTo(): (Track) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Path + name survive the activity being recreated while the picker is open.
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingName by rememberSaveable { mutableStateOf("") }
    // The MIME type is only a hint to the picker; "audio/*" keeps one launcher for MP3 and WAV.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/*")) { uri: Uri? ->
        val path = pendingPath
        val name = pendingName
        pendingPath = null
        if (uri == null || path == null) return@rememberLauncherForActivityResult
        val audio = java.io.File(path)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "w")!!.use { out -> audio.inputStream().use { it.copyTo(out) } }
                }.onFailure { CrashLog.nonFatal("save to", it) }.isSuccess
            }
            Toast.makeText(context, if (ok) "💾 Saved $name" else "Couldn't save the song there", Toast.LENGTH_SHORT).show()
        }
    }
    return { t ->
        pendingPath = t.audio.absolutePath
        pendingName = saveName(t)
        runCatching { launcher.launch(pendingName) }.onFailure {
            pendingPath = null
            Toast.makeText(context, "No file picker on this phone", Toast.LENGTH_LONG).show()
        }
    }
}
