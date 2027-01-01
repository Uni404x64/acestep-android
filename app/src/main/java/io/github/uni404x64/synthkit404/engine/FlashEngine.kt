package io.github.uni404x64.synthkit404.engine

import io.github.uni404x64.synthkit404.data.EngineSettings
import io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * ACE Music Flash through acemusic.cpp's am-server: what the app sends and
 * reads, kept free of Android so it can be unit-tested.
 *
 * am-server HTTP: POST /synth (JSON) -> {"id"}; GET /job?id=N -> status;
 * POST /job?id=N&cancel=1; GET /job?id=N&stream=0 -> the audio (fetched only
 * once the job is done); GET /job?id=N&result=1 -> multipart replay JSON +
 * f32 latents per track. Field names are am-server's own: language, steps,
 * abc, timesignature as the beats-per-bar numerator.
 */
object FlashEngine {
    /** The LM writes 25 music codes per second of song (acestep.cpp: 5). */
    const val CODES_PER_SECOND = 25

    const val REPLAY_FILE = "flash-replay.json"

    /** Picked file per slot if it's on disk, else the first file of that architecture. HISSY is optional. */
    fun resolveSlots(local: List<Pair<String, String>>, s: EngineSettings): Map<FlashSlot, String?> {
        fun pick(slot: FlashSlot, chosen: String): String? {
            val of = local.filter { it.second == slot.arch }.map { it.first }.sorted()
            return chosen.takeIf { it in of } ?: of.firstOrNull()
        }
        return mapOf(
            FlashSlot.LM to pick(FlashSlot.LM, s.flashLm),
            FlashSlot.DIT to pick(FlashSlot.DIT, s.flashDit),
            FlashSlot.DECODER to pick(FlashSlot.DECODER, s.flashDecoder),
            FlashSlot.HISSY to pick(FlashSlot.HISSY, s.flashHissy),
        )
    }

    /** The slots Flash can't start without (the de-hiss filter is optional). */
    fun missingSlots(slots: Map<FlashSlot, String?>): List<FlashSlot> =
        slots.filter { (slot, file) -> file == null && !slot.optional }.keys.toList()

    /** hissyfilter_strength of a request: 0 to 1.5, two decimals. */
    fun hissyStrength(s: EngineSettings): Double =
        (Math.round(s.flashHissyStrength.coerceIn(0f, io.github.uni404x64.synthkit404.data.HISSY_MAX) * 100.0) / 100.0)

    /** am-server stage labels pinned to the CPU (patches-acemusic/0001, ACE_CPU_STAGES). */
    fun cpuStages(s: EngineSettings): String = buildList {
        if (s.backend == Backend.CPU) return ""
        if (s.flashLmDevice == "cpu") add("LM")
        if (s.flashDecoderDevice == "cpu") add("AudioDecoder")
    }.joinToString(",")

    /** Launch flags after the model paths. */
    fun launchArgs(s: EngineSettings, port: Int): List<String> = buildList {
        addAll(listOf("--host", "127.0.0.1", "--port", port.toString()))
        addAll(listOf("--vae-chunk", s.flashVaeChunk.toString(), "--vae-overlap", s.flashVaeOverlap.toString()))
        if (s.flashLowVram) add("--low-vram")
        s.backend.ggmlDevice?.let { addAll(listOf("--device", it)) }
        if (s.noFlashAttention) add("--no-fa")
    }

    /**
     * The /synth body for one Create request. [seed] is already resolved (>= 0).
     * Flash reads what its own app sends: a caption written as a description
     * (not ACE-Step's comma list of tags in front), lyrics where empty means an
     * instrumental, the key spelled as its plan writes it ("B♭ major"), and its
     * own step count (ACE-Step's Tune steps don't carry over; 0 = engine default).
     */
    fun request(req: CreateRequest, s: EngineSettings, seed: Long): JsonObject = buildJsonObject {
        put("caption", caption(req))
        put("lyrics", lyrics(req.lyrics))
        if (req.durationSec > 0) put("duration", req.durationSec.coerceIn(10, 600).toDouble())
        if (req.bpm > 0) put("bpm", req.bpm.coerceIn(30, 300).toDouble())
        if (req.keyScale.isNotBlank()) put("keyscale", keyScale(req.keyScale))
        if (req.timeSignature.isNotBlank()) put("timesignature", req.timeSignature.substringBefore('/').trim())
        if (req.vocalLanguage.isNotBlank() && req.vocalLanguage != "unknown") put("language", req.vocalLanguage)
        put("seed", seed)
        put("lm_seed", if (s.flashLmSeed >= 0) s.flashLmSeed else seed)
        if (s.flashSteps > 0) put("steps", s.flashSteps.coerceIn(1, 100))
        put("abc", s.flashAbc)
        put("redo", s.flashRedo)
        put("output_format", if (req.format == "wav16") "wav16" else "mp3")
        put("hissyfilter_strength", hissyStrength(s))
        musicSampling(s)?.let { put("music_sampling", it) }
    }

    /** Release recipe of the music stage (acemusic.cpp sampling.h), shown when a knob is on Auto. */
    const val MUSIC_TEMPERATURE = 1.0f
    const val MUSIC_TOP_K = 100
    const val MUSIC_TOP_P = 0.95f
    const val MUSIC_PENALTY = 1.2f
    const val MUSIC_WINDOW = 50

    /**
     * The music stage's sampling overrides, only the ones set, inside the
     * bounds am-server enforces (outside them it fails the job). Null = all auto.
     */
    fun musicSampling(s: EngineSettings): JsonObject? {
        val o = buildJsonObject {
            if (s.flashTemperature > 0f) put("temperature", round2(s.flashTemperature.coerceIn(0.05f, 2f)))
            if (s.flashTopK > 0) put("top_k", s.flashTopK.coerceIn(1, 1000))
            if (s.flashTopP > 0f) put("top_p", round2(s.flashTopP.coerceIn(0.01f, 1f)))
            if (s.flashPenalty > 0f) put("repetition_penalty", Math.round(s.flashPenalty.coerceIn(1f, 2f) * 1000.0) / 1000.0)
            if (s.flashWindow >= 0) put("penalty_window", s.flashWindow.coerceIn(0, 100))
        }
        return o.takeIf { it.isNotEmpty() }
    }

    private fun round2(v: Float): Double = Math.round(v * 100.0) / 100.0

    /**
     * A replay request (from flash-replay.json) rendered again: same plan,
     * score, music codes and seeds, so the LM never runs; only [steps] (and
     * the output format) change. Steps <= 0 keeps the replay's own.
     */
    fun rerender(replay: JsonObject, steps: Int, format: String, hissyStrength: Double? = null): JsonObject = JsonObject(
        replay + buildJsonObject {
            if (steps > 0) put("steps", steps.coerceIn(1, 100))
            put("output_format", if (format == "wav16") "wav16" else "mp3")
            hissyStrength?.let { put("hissyfilter_strength", it) }
        },
    )

    /** "Bb major" -> "B♭ major" (any flat root), the spelling Flash's plan writes. Sharps stay "#". */
    fun keyScale(k: String): String =
        Regex("""^\s*([A-Ga-g])[b\u266D](?=\s|$)""").replace(k.trim()) { it.groupValues[1].uppercase() + "\u266D" }

    /** Lyrics as Flash reads them: no sung line (blank or "[Instrumental]") is sent as "", an instrumental. */
    fun lyrics(l: String): String = l.trim().let { if (it.isEmpty() || it.equals("[Instrumental]", ignoreCase = true)) "" else l }

    private val META_TAG = Regex(
        """^(\d{2,3}\s*bpm|bpm\s*\d{2,3}|[A-Ga-g][#b\u266D\u266F]?\s*(major|minor|maj|min|m)|\d{1,2}\s*/\s*\d{1,2}(\s*time)?)$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The caption Flash gets: the description first, as written, then the
     * tags it doesn't already say, as one short list. Tags that only repeat a
     * field the request already carries (tempo, key, metre) are left out.
     * Without a description the tags alone are the caption; with neither, an
     * instrumental is captioned "instrumental" as on ACE-Step.
     */
    fun caption(req: CreateRequest): String {
        if (req.uiPrompt.isBlank() && req.uiTags.isEmpty()) return req.caption.trim()
        val prompt = req.uiPrompt.trim().replace(Regex("""\s+"""), " ").trim(',', ' ')
        val said = prompt.lowercase()
        val tags = req.uiTags.map { it.trim().trim(',') }.filter { it.isNotEmpty() && !META_TAG.matches(it) }
            .distinctBy { it.lowercase() }.filterNot { saidAlready(said, it) }
        val list = tags.joinToString(", ")
        return when {
            prompt.isEmpty() && list.isEmpty() -> if (lyrics(req.lyrics).isEmpty()) "instrumental" else ""
            prompt.isEmpty() -> list
            list.isEmpty() -> prompt
            else -> prompt + (if (prompt.last() in ".!?") " " else ". ") + list.replaceFirstChar { it.uppercase() } + "."
        }
    }

    /** Whether the description already says [tag], as whole words ("vocals" is not in "vocalist"). */
    fun saidAlready(said: String, tag: String): Boolean =
        Regex("""(?<![\p{L}\p{N}])""" + Regex.escape(tag.lowercase()) + """(?![\p{L}\p{N}])""").containsMatchIn(said)

    /** Tags [caption] leaves out because the description already says them, for the log. */
    fun tagsAlreadySaid(req: CreateRequest): List<String> {
        val said = req.uiPrompt.trim().replace(Regex("""\s+"""), " ").lowercase()
        if (said.isEmpty()) return emptyList()
        return req.uiTags.map { it.trim().trim(',') }.filter { it.isNotEmpty() && !META_TAG.matches(it) }
            .distinctBy { it.lowercase() }.filter { saidAlready(said, it) }
    }

    fun str(o: JsonObject?, k: String): String = (o?.get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** Expected music codes for the progress bar; 0 when the length is left to the plan. */
    fun expectedCodes(req: CreateRequest): Int = if (req.durationSec > 0) req.durationSec * CODES_PER_SECOND else 0

    /** One "key: value" line of the plan YAML the LM wrote, quotes trimmed. */
    fun planValue(plan: String, key: String): String? =
        Regex("""(?m)^\s*$key\s*:\s*(.+?)\s*$""").find(plan)?.groupValues?.get(1)?.trim('"', '\'', ' ')?.ifEmpty { null }
}
