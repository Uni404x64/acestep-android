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
 * (native/acestep.cpp/src/request.h). Text fields: blank = auto.
 */
@Serializable
data class GenSettings(
    val duration: String = "30",       // duration (s)
    val bpm: String = "",              // bpm
    val seed: String = "-1",           // seed
    val steps: String = "8",           // inference_steps
    val guidance: String = "",         // guidance_scale (blank = model default)
    val lmCfg: String = "2.0",         // lm_cfg_scale
    val format: String = "mp3",        // output_format: mp3 | wav16
    val vocalLanguage: String = "",    // vocal_language
    val keyScale: String = "",         // keyscale
    val timeSignature: String = "",    // timesignature (beats per bar)
    val lmTemperature: String = "0.85",// lm_temperature
    val lmTopP: String = "0.9",        // lm_top_p
)

@Serializable
data class Workspace(
    val mode: String = "text2music", // text2music | repaint | cover | extend
    val prompt: String = "",
    val lyrics: String = "",
    val activeTags: List<String> = emptyList(),
    val gen: GenSettings = GenSettings(),
    /** Tag library: category -> tags, in display order. */
    val tags: Map<String, List<String>> = DEFAULT_TAGS,
    val favoriteTags: Set<String> = emptySet(),
) {
    fun caption(): String = (activeTags + prompt.trim()).filter { it.isNotBlank() }.joinToString(", ")

    fun toRequest(): CreateRequest = CreateRequest(
        caption = caption().ifBlank { "instrumental" },
        lyrics = lyrics,
        durationSec = gen.duration.trim().toFloatOrNull()?.toInt()?.coerceIn(0, 600) ?: 0,
        bpm = gen.bpm.trim().toIntOrNull()?.coerceIn(0, 300) ?: 0,
        keyScale = gen.keyScale.trim(),
        timeSignature = gen.timeSignature.trim(),
        vocalLanguage = gen.vocalLanguage.trim(),
        seed = gen.seed.trim().toLongOrNull() ?: -1,
        steps = gen.steps.trim().toIntOrNull()?.coerceIn(1, 200) ?: 8,
        format = gen.format,
        guidanceScale = gen.guidance.trim().toFloatOrNull() ?: 0f,
        lmCfgScale = gen.lmCfg.trim().toFloatOrNull() ?: 2.0f,
        lmTemperature = gen.lmTemperature.trim().toFloatOrNull() ?: 0.85f,
        lmTopP = gen.lmTopP.trim().toFloatOrNull() ?: 0.9f,
        uiPrompt = prompt,
        uiTags = activeTags,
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

    private fun load(): Workspace = prefs.getString("state", null)
        ?.let { runCatching { json.decodeFromString<Workspace>(it) }.getOrNull() }
        ?: Workspace()
}
