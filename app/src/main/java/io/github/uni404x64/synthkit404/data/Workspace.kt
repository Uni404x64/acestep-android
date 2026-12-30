package io.github.uni404x64.synthkit404.data

import android.content.Context
import io.github.uni404x64.synthkit404.engine.CreateRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Generation settings that map 1:1 to real ace-server AceRequest fields
 * (native/acestep.cpp/src/request.h). Text fields: blank = auto, which means
 * the field is left out of the request and ace-server picks:
 * inference_steps 0 -> turbo 8 / base+sft 50, guidance_scale 0 -> 1.0,
 * shift 0 -> turbo 3.0 / base+sft 1.0 (pipeline-synth-ops.cpp).
 */
@Serializable
data class GenSettings(
    val duration: String = "30",       // duration (s)
    val bpm: String = "",              // bpm
    val seed: String = "-1",           // seed
    val steps: String = "",            // inference_steps (blank = auto)
    val guidance: String = "",         // guidance_scale (blank = auto)
    val shift: String = "",            // shift (blank = auto)
    val lmCfg: String = "2.0",         // lm_cfg_scale
    val format: String = "mp3",        // output_format: mp3 | wav16
    val vocalLanguage: String = "",    // vocal_language
    val keyScale: String = "",         // keyscale
    val timeSignature: String = "",    // timesignature (beats per bar)
    val lmTemperature: String = "0.85",// lm_temperature
    val lmTopP: String = "0.9",        // lm_top_p
    val lmTopK: String = "",           // lm_top_k (blank/0 = off)
    /** Bumped when a default changes so old saved values get migrated once. */
    val version: Int = CURRENT_VERSION,
) {
    companion object {
        const val CURRENT_VERSION = 2

        /**
         * One-time cleanup of values saved by older builds: steps "8" was a
         * hard default (wrong for base/SFT), and a guidance of 7.0 from the
         * desktop WebUI doubles DiT work and oversaturates a turbo model.
         */
        fun migrate(g: GenSettings, turboDit: Boolean): GenSettings {
            if (g.version >= CURRENT_VERSION) return g
            var m = g
            if (m.steps.trim() == "8") m = m.copy(steps = "")
            val gs = m.guidance.trim().toFloatOrNull()
            if (gs != null && (gs == 7f || (turboDit && gs > 1f))) m = m.copy(guidance = "")
            return m.copy(version = CURRENT_VERSION)
        }
    }
}

@Serializable
data class Workspace(
    val mode: String = "text2music", // text2music | repaint | cover | extend
    /** The song's name; blank = the saved song is named from the description and tags. */
    val title: String = "",
    val prompt: String = "",
    val lyrics: String = "",
    val activeTags: List<String> = emptyList(),
    val gen: GenSettings = GenSettings(),
    /** Tag library: category -> tags, in display order. */
    val tags: Map<String, List<String>> = DEFAULT_TAGS,
    val favoriteTags: Set<String> = emptySet(),
    /** Source audio for cover / repaint / extend: a copy in app storage. */
    val sourcePath: String? = null,
    val sourceName: String = "",
    val sourceSec: Float = 0f,
    /** cover: how closely the result follows the source (0..1). */
    val coverStrength: Float = 0.7f,
    /** repaint region (seconds into the source); end blank = to the end. */
    val repaintStart: String = "0",
    val repaintEnd: String = "",
    /** extend: seconds of new music after the source's end. */
    val extendSec: String = "30",
    /** LoRA adapter name from the adapters folder; blank = none. */
    val adapter: String = "",
    val adapterScale: Float = 1f,
    /** Two-stage: pause after the LM so the Stage 1 draft can be edited before the DiT runs. */
    val pauseAfterDraft: Boolean = false,
) {
    /** Why this workspace can't render yet, or null when it can. */
    fun sourceProblem(): String? = when {
        mode == "text2music" -> null
        sourcePath == null -> "Pick a source audio file first"
        mode == "repaint" && (repaintEnd.trim().toFloatOrNull()?.let { it <= (repaintStart.trim().toFloatOrNull() ?: 0f) } == true) ->
            "Repaint end has to be after the start"
        mode == "extend" && (extendSec.trim().toFloatOrNull() ?: 0f) < 1f -> "Set how many seconds to add"
        else -> null
    }

    fun caption(): String = (activeTags + prompt.trim()).filter { it.isNotBlank() }.joinToString(", ")

    fun toRequest(): CreateRequest = CreateRequest(
        // An empty caption is sent as "instrumental" only when the song has no vocals to sing.
        caption = caption().ifBlank { if (lyrics.isBlank() || lyrics.trim() == "[Instrumental]") "instrumental" else "" },
        lyrics = lyrics,
        durationSec = gen.duration.trim().toFloatOrNull()?.toInt()?.coerceIn(0, 600) ?: 0,
        bpm = gen.bpm.trim().toFloatOrNull()?.toInt()?.coerceIn(0, 300) ?: 0,
        keyScale = gen.keyScale.trim(),
        timeSignature = gen.timeSignature.trim(),
        vocalLanguage = gen.vocalLanguage.trim(),
        seed = gen.seed.trim().toLongOrNull() ?: -1,
        steps = gen.steps.trim().toFloatOrNull()?.toInt()?.coerceIn(0, 100) ?: 0,
        format = gen.format,
        guidanceScale = gen.guidance.trim().toFloatOrNull()?.coerceIn(0f, 30f) ?: 0f,
        shift = gen.shift.trim().toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
        lmCfgScale = gen.lmCfg.trim().toFloatOrNull() ?: 2.0f,
        lmTemperature = gen.lmTemperature.trim().toFloatOrNull() ?: 0.85f,
        lmTopP = gen.lmTopP.trim().toFloatOrNull() ?: 0.9f,
        lmTopK = gen.lmTopK.trim().toFloatOrNull()?.toInt()?.coerceIn(0, 1000) ?: 0,
        uiPrompt = prompt,
        title = title.trim().take(80),
        uiTags = activeTags,
        taskType = when (mode) {
            "cover" -> "cover"
            "repaint", "extend" -> "repaint"
            else -> "text2music"
        },
        coverStrength = coverStrength,
        repaintStart = when (mode) {
            "extend" -> sourceSec
            else -> repaintStart.trim().toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
        },
        repaintEnd = when (mode) {
            "extend" -> sourceSec + (extendSec.trim().toFloatOrNull()?.coerceIn(1f, 240f) ?: 30f)
            else -> repaintEnd.trim().toFloatOrNull() ?: -1f
        },
        sourcePath = sourcePath.takeIf { mode != "text2music" },
        adapter = adapter,
        adapterScale = adapterScale,
        pauseAfterDraft = pauseAfterDraft && mode == "text2music",
    )

    companion object {
        val DEFAULT_TAGS: Map<String, List<String>> = linkedMapOf(
            "Genre" to listOf("hip-hop", "rap", "lo-fi", "house", "EDM", "rock", "blues", "jazz", "classical",
                "R&B", "pop", "metal", "country", "folk", "ambient", "synthwave", "trap", "soul", "reggae", "punk"),
            "Instruments" to listOf("piano", "guitar", "bass", "drums", "808", "synth", "strings", "horns",
                "saxophone", "violin", "flute", "organ", "harp", "ukulele"),
            "Mood" to listOf("uplifting", "dark", "chill", "energetic", "melancholic", "aggressive", "dreamy",
                "romantic", "epic", "mysterious", "nostalgic", "triumphant", "haunting"),
            "Vocal" to listOf("female vocals", "male vocals", "duet", "choir", "rap vocals", "whispered",
                "powerful", "soft", "no vocals"),
        )
    }
}

/**
 * The Create workspace, persisted with a short debounce so typing never
 * hammers storage but nothing is lost if Android kills the process.
 */
class WorkspaceStore(context: Context) {
    private val prefs = context.getSharedPreferences("workspace", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.coroutineHandler)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Workspace> = _state.asStateFlow()
    val value: Workspace get() = _state.value

    init {
        scope.launch {
            _state.drop(1).collectLatest { ws ->
                delay(400)
                prefs.edit().putString("state", json.encodeToString(ws)).apply()
            }
        }
    }

    fun update(block: (Workspace) -> Workspace) {
        _state.value = block(_state.value)
    }

    fun updateGen(block: (GenSettings) -> GenSettings) = update { it.copy(gen = block(it.gen)) }

    /** Run once at startup, when the selected DiT is known. */
    fun migrate(turboDit: Boolean) = updateGen { GenSettings.migrate(it, turboDit) }

    private fun load(): Workspace = prefs.getString("state", null)
        ?.let { raw ->
            runCatching {
                val ws = json.decodeFromString<Workspace>(raw)
                // Saved before GenSettings had a version: mark it for migration.
                if (!raw.contains("\"version\"")) ws.copy(gen = ws.gen.copy(version = 1)) else ws
            }.getOrNull()
        }
        ?: Workspace()
}
