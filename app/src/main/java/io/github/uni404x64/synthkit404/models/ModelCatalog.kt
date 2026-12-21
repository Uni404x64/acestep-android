package io.github.uni404x64.synthkit404.models

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** The four model roles ace-server needs, told apart by file name. */
enum class ModelRole(val label: String) {
    TEXT_ENCODER("Text encoder"),
    LM("Language model"),
    DIT("DiT (music)"),
    VAE("VAE (audio decoder)");

    companion object {
        fun of(fileName: String): ModelRole? = when {
            fileName.startsWith("Qwen3-Embedding") -> TEXT_ENCODER
            fileName.startsWith("acestep-5Hz-lm") -> LM
            fileName.startsWith("acestep-v15") -> DIT
            fileName.startsWith("vae") -> VAE
            else -> null
        }
    }
}

data class RemoteFile(val name: String, val size: Long, val sha256: String?) {
    val role: ModelRole? get() = ModelRole.of(name)
}

data class ModelPack(val id: String, val label: String, val note: String, val files: List<String>)

/**
 * Default downloads come only from the MIT-licensed GGUF repo. The file list,
 * sizes and SHA-256 hashes are read live from the Hub API, so new quants show
 * up without an app update; the packs below are just preset selections.
 */
object ModelCatalog {
    const val REPO = "Serveurperso/ACE-Step-1.5-GGUF"
    private const val TREE_URL = "https://huggingface.co/api/models/$REPO/tree/main"
    fun downloadUrl(file: String) = "https://huggingface.co/$REPO/resolve/main/$file"

    val PACKS = listOf(
        ModelPack(
            id = "fast",
            label = "Mobile Fast Pack",
            note = "Default. 0.6B LM, turbo DiT Q5_K_M.",
            files = listOf(
                "Qwen3-Embedding-0.6B-Q8_0.gguf",
                "acestep-5Hz-lm-0.6B-Q8_0.gguf",
                "acestep-v15-turbo-Q5_K_M.gguf",
                "vae-BF16.gguf",
            ),
        ),
        ModelPack(
            id = "balanced",
            label = "Mobile Balanced Pack",
            note = "1.7B LM for better lyrics and structure.",
            files = listOf(
                "Qwen3-Embedding-0.6B-Q8_0.gguf",
                "acestep-5Hz-lm-1.7B-Q8_0.gguf",
                "acestep-v15-turbo-Q5_K_M.gguf",
                "vae-BF16.gguf",
            ),
        ),
    )

    /** Turbo DiT in the NPU's native Q8_0 (there is no Q4_0 DiT in the repo). */
    const val NPU_DIT = "acestep-v15-turbo-Q8_0.gguf"

    fun pack(id: String) = PACKS.firstOrNull { it.id == id } ?: PACKS.first()

    /** The DiT the next render will ask for: the picked file, else the pack's. */
    fun ditInUse(ditModel: String, packId: String): String =
        ditModel.ifBlank { pack(packId).files.firstOrNull { ModelRole.of(it) == ModelRole.DIT }.orEmpty() }

    /**
     * Name-based hint only (ace-server reads acestep.is_turbo from the GGUF).
     * Used for UI warnings and the one-time settings migration.
     */
    fun isTurbo(fileName: String): Boolean = fileName.lowercase().contains("turbo")

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile private var cache: List<RemoteFile>? = null

    /** All .gguf files in the repo. Cached for the app's lifetime once fetched. */
    suspend fun remoteFiles(refresh: Boolean = false): List<RemoteFile> = withContext(Dispatchers.IO) {
        cache?.takeIf { !refresh }?.let { return@withContext it }
        val req = Request.Builder().url(TREE_URL).header("Accept", "application/json").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Hugging Face answered HTTP ${resp.code}")
            val body = resp.body?.string() ?: error("Empty answer from Hugging Face")
            val arr = Json.parseToJsonElement(body) as JsonArray
            val files = arr.mapNotNull { el ->
                val o = el.jsonObject
                val path = o["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                if (!path.endsWith(".gguf") || o["type"]?.jsonPrimitive?.content != "file") return@mapNotNull null
                val lfs = o["lfs"]?.jsonObject
                RemoteFile(
                    name = path,
                    size = lfs?.get("size")?.jsonPrimitive?.longOrNull
                        ?: o["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    sha256 = lfs?.get("oid")?.jsonPrimitive?.content,
                )
            }.sortedBy { it.name }
            cache = files
            files
        }
    }
}
