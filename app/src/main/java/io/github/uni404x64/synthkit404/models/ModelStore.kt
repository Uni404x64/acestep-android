package io.github.uni404x64.synthkit404.models

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import io.github.uni404x64.synthkit404.data.AppSettings
import java.io.File

data class LocalModel(val file: File) {
    val name: String get() = file.name
    val size: Long get() = file.length()
    val role: ModelRole? get() = ModelRole.of(name)
}

/**
 * Where models live and what is there.
 *
 * Two locations:
 *  - App storage (default): Android/data/<pkg>/files/models. Removed on uninstall.
 *  - Shared folder: any folder the user picks, e.g. Download/SynthKit404/models.
 *    Survives reinstalls, so the 3.5 GB pack is never downloaded twice. ace-server
 *    opens models by plain file path, which on Android 11+ needs All files access
 *    for a shared folder; the app asks for it when a shared folder is chosen.
 */
class ModelStore(private val context: Context, private val settings: AppSettings) {

    val appDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "models").apply { mkdirs() }

    val adaptersDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "adapters").apply { mkdirs() }

    /**
     * LoRA adapters as ace-server names them (model-registry.h): *.safetensors
     * files and PEFT folders holding adapter_model.safetensors.
     */
    fun adapters(): List<String> = adaptersDir.listFiles().orEmpty().mapNotNull { f ->
        when {
            f.isFile && f.name.endsWith(".safetensors") -> f.name
            f.isDirectory && File(f, "adapter_model.safetensors").isFile -> f.name
            else -> null
        }
    }.sorted()

    /** The folder in use right now. */
    fun dir(): File = settings.value.sharedModelDir?.let { File(it) } ?: appDir

    val usingSharedFolder: Boolean get() = settings.value.sharedModelDir != null

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    /** True when the current folder can actually be read and written by us (and ace-server). */
    fun dirUsable(): Boolean {
        val d = dir()
        if (usingSharedFolder && !hasAllFilesAccess()) return false
        if (!d.exists() && !d.mkdirs()) return false
        return d.canRead() && d.canWrite()
    }

    fun localModels(): List<LocalModel> =
        dir().listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".gguf") }
            .map { LocalModel(it) }
            .sortedBy { it.name }

    /** Every model file in the folder, finished or not: *.gguf plus half-done *.gguf.part downloads. */
    fun allModelFiles(): List<File> =
        dir().listFiles().orEmpty()
            .filter { it.isFile && (it.name.endsWith(".gguf") || it.name.endsWith(".gguf.part")) }
            .sortedBy { it.name }

    /** Delete one model file from the model folder. Only plain files directly in it. */
    fun delete(name: String): Boolean {
        val f = File(dir(), name)
        if (f.parentFile?.canonicalPath != dir().canonicalPath || !f.isFile) return false
        if (!(name.endsWith(".gguf") || name.endsWith(".gguf.part"))) return false
        return f.delete()
    }

    fun has(name: String): Boolean = File(dir(), name).let { it.isFile && it.length() > 0 }

    /** Roles with no model present. ace-server needs all four for /lm + /synth. */
    fun missingRoles(): Set<ModelRole> {
        val have = localModels().mapNotNull { it.role }.toSet()
        return ModelRole.entries.toSet() - have
    }

    fun freeBytes(): Long = runCatching {
        val d = dir().apply { mkdirs() }
        StatFs(d.absolutePath).availableBytes
    }.getOrDefault(0L)

    /** The suggested shared location: Download/SynthKit404/models. */
    fun defaultSharedDir(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SynthKit404/models")

    companion object {
        /**
         * Turns a folder picked with ACTION_OPEN_DOCUMENT_TREE into a plain path
         * ace-server can open. Works for internal storage ("primary:") and SD
         * cards ("XXXX-XXXX:"). Returns null for providers that are not real
         * folders (cloud drives and the like).
         */
        fun treeUriToPath(uri: Uri): String? {
            if (uri.authority != "com.android.externalstorage.documents") return null
            val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
            val colon = docId.indexOf(':')
            if (colon < 0) return null
            val volume = docId.substring(0, colon)
            val rel = docId.substring(colon + 1)
            val root = if (volume.equals("primary", ignoreCase = true)) {
                Environment.getExternalStorageDirectory().absolutePath
            } else {
                "/storage/$volume"
            }
            return if (rel.isEmpty()) root else "$root/$rel"
        }
    }
}
