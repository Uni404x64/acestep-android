package io.github.uni404x64.synthkit404.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A source clip copied into app storage, so ace-server can read it by path. */
data class SourceAudio(val file: File, val name: String, val seconds: Float)

/**
 * Source audio for Cover / Repaint / Extend / Understand. The picked file is
 * copied to files/sources/ (a content Uri can't be handed to ace-server) and
 * only the newest few copies are kept.
 */
object Sources {
    private const val KEEP = 6

    fun dir(context: Context) = File(context.filesDir, "sources").apply { mkdirs() }

    suspend fun import(context: Context, uri: Uri): SourceAudio = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val display = runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "source"
        val safe = display.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(80).ifBlank { "source" }
        val out = File(dir(context), "${System.currentTimeMillis()}-$safe")
        cr.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            ?: error("Can't open that file")
        prune(context)
        SourceAudio(out, display, seconds(out) ?: 0f)
    }

    fun seconds(f: File): Float? = runCatching {
        MediaMetadataRetriever().run {
            try {
                setDataSource(f.absolutePath)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000f }
            } finally {
                release()
            }
        }
    }.getOrNull()

    private fun prune(context: Context) {
        dir(context).listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
    }
}
