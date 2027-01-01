package io.github.uni404x64.synthkit404.ui

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.CrashLog
import io.github.uni404x64.synthkit404.models.GgufInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Import GGUFs" for ACE Music Flash: each picked file is checked by its
 * GGUF header (general.architecture) before anything moves, then moved into
 * the model folder. A real move (rename) when the file is a plain path on the
 * same storage; otherwise copy, then delete the original through its
 * document provider, and say so if Android won't let us delete it.
 */
object FlashImport {
    private val UNUSED_WORDS = listOf("encoder", "tokenizer", "mert", "sheetsage")

    suspend fun import(context: Context, uris: List<Uri>, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        val app = SynthKitApp.instance
        val dir = app.models.dir().apply { mkdirs() }
        val lines = mutableListOf<String>()
        for ((i, uri) in uris.withIndex()) {
            val name = displayName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            withContext(Dispatchers.Main) { progress("Importing ${i + 1} of ${uris.size}: $name") }
            try {
                if (!name.endsWith(".gguf", ignoreCase = true) && !GgufInfo.isHissyName(name)) { lines += "✗ $name: not a GGUF, skipped"; continue }
                val arch = context.contentResolver.openInputStream(uri)?.use { GgufInfo.architecture(it.buffered()) }
                val slot = GgufInfo.slotOf(arch)
                if (slot == null) {
                    lines += if (arch in GgufInfo.FLASH_UNUSED || UNUSED_WORDS.any { name.lowercase().contains(it) }) {
                        "✗ $name: only used for covers or transcription, which this app doesn't run; skipped"
                    } else {
                        "✗ $name: not an ACE Music Flash LM, DiT, decoder or de-hiss filter (${arch ?: "no architecture"}); skipped"
                    }
                    continue
                }
                val target = File(dir, name)
                val size = size(context, uri)
                if (target.isFile && size > 0 && target.length() == size) {
                    lines += "✓ $name: already in the model folder (${slot.label})"
                    assign(slot, name); continue
                }
                val moved = tryRename(uri, target)
                if (moved) {
                    lines += "✓ $name moved (${slot.label})"
                } else {
                    val part = File(dir, "$name.part")
                    context.contentResolver.openInputStream(uri)!!.use { inp -> part.outputStream().use { inp.copyTo(it, 1 shl 20) } }
                    if (size > 0 && part.length() != size) { part.delete(); error("copy was cut short") }
                    if (!part.renameTo(target)) { part.delete(); error("couldn't finish the copy") }
                    val gone = runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)
                    lines += if (gone) "✓ $name copied, original removed (${slot.label})"
                    else "✓ $name copied (${slot.label}). Android wouldn't let me remove the original, so it's still there: delete it to free ${formatBytes(target.length())}."
                }
                assign(slot, name)
            } catch (t: Throwable) {
                CrashLog.nonFatal("flash import", t)
                lines += "✗ $name: ${t.message ?: t.javaClass.simpleName}"
            }
        }
        app.engine.note("Flash import: " + lines.joinToString(" | "))
        if (lines.any { it.startsWith("✓") }) app.engine.markModelsChanged()
        lines.joinToString("\n")
    }

    private fun assign(slot: GgufInfo.FlashSlot, name: String) {
        SynthKitApp.instance.settings.update {
            when (slot) {
                GgufInfo.FlashSlot.LM -> it.copy(flashLm = name)
                GgufInfo.FlashSlot.DIT -> it.copy(flashDit = name)
                GgufInfo.FlashSlot.DECODER -> it.copy(flashDecoder = name)
                GgufInfo.FlashSlot.HISSY -> it.copy(flashHissy = name)
            }
        }
    }

    /** A plain file path behind a document Uri, when there is one (local storage providers). */
    private fun pathOf(uri: Uri): File? {
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        return when (uri.authority) {
            "com.android.externalstorage.documents" -> {
                val colon = id.indexOf(':').takeIf { it > 0 } ?: return null
                val vol = id.substring(0, colon)
                val root = if (vol.equals("primary", true)) Environment.getExternalStorageDirectory().absolutePath else "/storage/$vol"
                File(root, id.substring(colon + 1))
            }
            "com.android.providers.downloads.documents" -> if (id.startsWith("raw:")) File(id.removePrefix("raw:")) else null
            else -> null
        }
    }

    private fun tryRename(uri: Uri, target: File): Boolean {
        val src = pathOf(uri)?.takeIf { it.isFile && it.canRead() } ?: return false
        if (src.canonicalPath == target.canonicalPath) return true
        return runCatching { src.renameTo(target) }.getOrDefault(false) && target.isFile
    }

    private fun displayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()

    private fun size(context: Context, uri: Uri): Long =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            }
        }.getOrNull() ?: -1L
}
