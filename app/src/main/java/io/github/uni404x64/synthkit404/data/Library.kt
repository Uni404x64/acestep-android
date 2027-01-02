package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/** One finished render on disk (files/library/<id>/). */
data class LibraryItem(
    val id: String,
    val track: Track,
    val seed: Long,
    val uiPrompt: String,
    val uiTags: List<String>,
    /** The request we sent (caption, lyrics, gen settings). */
    val request: JsonObject,
    /** The LM's Stage 1 output: enriched caption, lyrics, metadata, codes. */
    val stage1: JsonObject?,
    /** ACE Music Flash: the replay request (plan, score, music codes, both seeds). */
    val flashReplay: JsonObject? = null,
    val engine: String = "acestep",
    /** Flash: the DiT file the song was rendered with. */
    val flashDit: String = "",
    /** The name BYOB gave it or the person typed or set with Rename; blank = named from the description. */
    val songTitle: String = "",
    /** "done", or "cancelled" / "failed" for a render that ended without a song (it keeps its log). */
    val status: String = "done",
    /** Why it stopped, for a cancelled or failed render. */
    val error: String = "",
    /** Short hash of the audio: two songs with the same one are identical (Batch, Repeat test). */
    val fingerprint: String = "",
) {
    val stopped: Boolean get() = status != "done"
    val isFlash: Boolean get() = engine == "acemusic"
    val flashPlan: String get() = flashReplay?.str("plan").orEmpty()
    val flashScore: String get() = flashReplay?.str("score").orEmpty()

    /** Flash: render the saved song again (no LM: same plan, score, codes and seeds), with other steps. */
    val canFlashRerender: Boolean get() = isFlash && flashReplay?.str("music_tokens").orEmpty().isNotBlank()

    val lyrics: String get() = stage1?.str("lyrics") ?: request.str("lyrics") ?: ""
    val taskType: String get() = request.str("task_type") ?: "text2music"

    /** One-tap Re-render: Stage 2 again from the saved Stage 1 (or the DiT-only request), with a new seed. */
    val canRerender: Boolean get() = !isFlash && taskType == "text2music" && (stage1 != null || request.isNotEmpty())

    fun rerenderJob(): Pair<io.github.uni404x64.synthkit404.engine.CreateRequest, JsonObject> {
        val base = stage1 ?: request
        val preset = JsonObject(base + ("seed" to kotlinx.serialization.json.JsonPrimitive(-1)))
        return io.github.uni404x64.synthkit404.engine.CreateRequest(
            caption = caption,
            lyrics = lyrics,
            durationSec = base["duration"]?.jsonPrimitive?.doubleOrNull?.toInt() ?: 0,
            bpm = base["bpm"]?.jsonPrimitive?.intOrNull ?: 0,
            keyScale = base.str("keyscale").orEmpty(),
            format = request.str("output_format") ?: "mp3",
            uiPrompt = uiPrompt,
            uiTags = uiTags,
            title = songTitle,
            adapter = request.str("adapter").orEmpty(),
        ) to preset
    }

    /** Request + Stage 1 + render facts in one JSON file, for Share recipe. */
    fun recipe(): JsonObject = kotlinx.serialization.json.buildJsonObject {
        put("app", kotlinx.serialization.json.JsonPrimitive("SynthKit 404"))
        put("title", kotlinx.serialization.json.JsonPrimitive(track.title))
        put("seed", kotlinx.serialization.json.JsonPrimitive(seed))
        put("backend", kotlinx.serialization.json.JsonPrimitive(track.backend))
        put("request", request)
        stage1?.let { put("stage1", it) }
    }
    val caption: String get() = request.str("caption") ?: track.title

    /** Workspace fields to load back for "Reapply Settings". */
    fun toWorkspace(current: Workspace): Workspace {
        val r = request
        fun num(k: String) = r[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        val gen = current.gen.copy(
            duration = r[ "duration"]?.jsonPrimitive?.doubleOrNull?.toInt()?.toString() ?: "",
            bpm = r["bpm"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.toString() ?: "",
            seed = seed.toString(),
            // Left out of the request = it was on auto.
            steps = (r["inference_steps"] ?: r["steps"])?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.toString() ?: "",
            guidance = r["guidance_scale"]?.jsonPrimitive?.floatOrNull?.takeIf { it > 0f }?.toString() ?: "",
            shift = r["shift"]?.jsonPrimitive?.floatOrNull?.takeIf { it > 0f }?.toString() ?: "",
            lmTopK = r["lm_top_k"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.toString() ?: "",
            lmCfg = num("lm_cfg_scale").ifBlank { current.gen.lmCfg },
            format = r.str("output_format") ?: current.gen.format,
            vocalLanguage = (r.str("vocal_language") ?: r.str("language")).orEmpty(),
            keyScale = r.str("keyscale").orEmpty(),
            timeSignature = r.str("timesignature").orEmpty(),
            lmTemperature = num("lm_temperature").ifBlank { current.gen.lmTemperature },
            lmTopP = num("lm_top_p").ifBlank { current.gen.lmTopP },
        )
        val hasUi = uiPrompt.isNotBlank() || uiTags.isNotEmpty()
        return current.copy(
            mode = "text2music",
            title = songTitle,
            prompt = if (hasUi) uiPrompt else caption,
            activeTags = if (hasUi) uiTags else emptyList(),
            lyrics = r.str("lyrics").orEmpty(),
            gen = gen,
        )
    }
}

private fun JsonObject.str(k: String): String? = this[k]?.jsonPrimitive?.contentOrNull

/** Reads the library folder. Cheap enough to rescan on demand. */
class LibraryStore(private val dir: () -> File) {
    private val _items = MutableStateFlow<List<LibraryItem>>(emptyList())
    val items: StateFlow<List<LibraryItem>> = _items.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _items.value = dir().listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { runCatching { read(it) }.getOrNull() }
            .sortedByDescending { it.track.createdAt }
    }

    suspend fun delete(item: LibraryItem) = withContext(Dispatchers.IO) {
        item.track.dir.deleteRecursively()
        _items.value = _items.value.filterNot { it.id == item.id }
    }

    private fun trashDir() = File(dir(), ".trash").apply { mkdirs() }

    /** Swipe-to-delete: moved aside so Undo can bring it back; [purgeTrash] makes it final. */
    suspend fun softDelete(item: LibraryItem) = withContext(Dispatchers.IO) {
        val dest = File(trashDir(), item.id)
        dest.deleteRecursively()
        if (!item.track.dir.renameTo(dest)) item.track.dir.deleteRecursively()
        _items.value = _items.value.filterNot { it.id == item.id }
    }

    /** Rename a saved song: meta.json gets the new name; blank goes back to the description. */
    suspend fun rename(item: LibraryItem, name: String) = withContext(Dispatchers.IO) {
        val f = File(item.track.dir, "meta.json")
        val meta = runCatching { Json.parseToJsonElement(f.readText()).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
        val clean = name.trim().take(80)
        val title = clean.ifEmpty { item.caption.trim().ifEmpty { "Untitled" }.take(80) }
        val next = JsonObject(meta + mapOf(
            "title" to kotlinx.serialization.json.JsonPrimitive(title),
            "song_title" to kotlinx.serialization.json.JsonPrimitive(clean),
        ))
        f.writeText(next.toString())
        refresh()
    }

    suspend fun undoDelete(id: String) = withContext(Dispatchers.IO) {
        val src = File(trashDir(), id)
        if (src.isDirectory) src.renameTo(File(dir(), id))
        refresh()
    }

    suspend fun purgeTrash() = withContext(Dispatchers.IO) { trashDir().deleteRecursively() }

    private fun read(d: File): LibraryItem? {
        fun obj(name: String): JsonObject? = File(d, name).takeIf { it.exists() }
            ?.let { runCatching { Json.parseToJsonElement(it.readText()).jsonObject }.getOrNull() }
        val meta = obj("meta.json") ?: JsonObject(emptyMap())
        val found = d.listFiles().orEmpty().firstOrNull { it.name.startsWith("track.") && !it.name.endsWith(".tmp") }
        // No song: keep only a cancelled or failed render (its log). A running one shows in the queue card.
        val status = if (found != null) "done" else meta.str(io.github.uni404x64.synthkit404.engine.STATUS)
            ?.takeIf { it == io.github.uni404x64.synthkit404.engine.STATUS_CANCELLED || it == io.github.uni404x64.synthkit404.engine.STATUS_FAILED }
            ?: return null
        val audio = found ?: File(d, "track.none")
        val request = obj("request.json") ?: JsonObject(emptyMap())
        val stage1 = obj("stage1.json")
        val replay = obj(io.github.uni404x64.synthkit404.engine.FlashEngine.REPLAY_FILE)
        val created = meta["created_at"]?.jsonPrimitive?.longOrNull ?: d.name.toLongOrNull() ?: d.lastModified()
        val track = Track(
            dir = d,
            audio = audio,
            title = meta.str("title") ?: request.str("caption") ?: "Untitled",
            createdAt = created,
            seconds = meta["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            bpm = meta["bpm"]?.jsonPrimitive?.intOrNull ?: 0,
            keyScale = meta.str("keyscale").orEmpty(),
            tookMs = meta["took_ms"]?.jsonPrimitive?.longOrNull ?: 0,
            backend = meta.str("backend").orEmpty(),
        )
        val tags = (meta["ui_tags"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        return LibraryItem(
            id = d.name,
            track = track,
            seed = meta["seed"]?.jsonPrimitive?.longOrNull ?: -1,
            uiPrompt = meta.str("ui_prompt").orEmpty(),
            uiTags = tags,
            request = request,
            stage1 = stage1,
            flashReplay = replay,
            engine = meta.str("engine") ?: "acestep",
            flashDit = meta.str("flash_dit").orEmpty(),
            songTitle = meta.str("song_title").orEmpty(),
            status = status,
            error = meta.str(io.github.uni404x64.synthkit404.engine.ERROR).orEmpty(),
            fingerprint = meta.str("fingerprint").orEmpty(),
        )
    }
}
