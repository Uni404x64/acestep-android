package io.github.uni404x64.synthkit404.engine

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the Create screen asks for. Zero / blank means "let the LM decide". */
data class CreateRequest(
    val caption: String,
    val lyrics: String,
    val durationSec: Int = 30, // 0 = auto
    val bpm: Int = 0,
    val keyScale: String = "",
    val timeSignature: String = "",
    val vocalLanguage: String = "",
    val seed: Long = -1,
    val steps: Int = 0, // 0 = auto (turbo 8, base/sft 50)
    val format: String = "mp3", // mp3 | wav16
    val guidanceScale: Float = 0f, // 0 = auto (1.0)
    val shift: Float = 0f, // 0 = auto (turbo 3.0, base/sft 1.0)
    val lmCfgScale: Float = 2.0f,
    val lmTemperature: Float = 0.85f,
    val lmTopP: Float = 0.9f,
    val lmTopK: Int = 0, // 0 = off
    /** What the user typed and which tags were on, for Library "Reapply". */
    val uiPrompt: String = "",
    /** The song's name (BYOB "title" or typed on Create); blank = named from the description. Never sent to the engine. */
    val title: String = "",
    val uiTags: List<String> = emptyList(),
    /** text2music | cover | repaint (Extend is a repaint past the source's end). */
    val taskType: String = "text2music",
    /** cover: fraction of DiT steps that follow the source (0..1). */
    val coverStrength: Float = 1f,
    /** repaint region in seconds; end -1 = source end, past the end = outpaint (Extend). */
    val repaintStart: Float = 0f,
    val repaintEnd: Float = -1f,
    /** Source audio for cover / repaint / extend, copied into app storage. Not sent as a field. */
    val sourcePath: String? = null,
    /** LoRA from the adapters folder (file or PEFT folder name); blank = none. */
    val adapter: String = "",
    val adapterScale: Float = 1f,
    /** Two-stage: stop after the LM and wait for the Stage 1 draft to be edited. */
    val pauseAfterDraft: Boolean = false,
    /** This song's own "Fresh engine for every song", for the repeat test; null = the setting. */
    val freshEngine: Boolean? = null,
    /** Flash only: keep the description as written in the plan for this song; null = the Tune setting. */
    val flashLock: Boolean? = null,
) {
    val usesSource: Boolean get() = sourcePath != null && taskType != "text2music"

    /**
     * [ditFile] is the DiT the server will actually load (the picked one, or
     * the one it will fall back to), used only for the 2B sftturbo50 fix.
     */
    fun toAceRequest(lmModel: String, ditModel: String, lmMode: String = "generate", ditFile: String = ditModel): JsonObject = buildJsonObject {
        val turboFix = io.github.uni404x64.synthkit404.models.ModelVariants.needsTurboSchedule(ditFile)
        put("caption", caption)
        put("lyrics", lyrics)
        // ace-server field names and auto conventions: request.h / request.cpp.
        // Zero / blank fields are left out so the server applies its own
        // auto value (it resolves DiT steps/guidance/shift from the model).
        if (durationSec > 0) put("duration", durationSec.coerceIn(10, 600).toDouble())
        if (bpm > 0) put("bpm", bpm.coerceIn(30, 300))
        if (keyScale.isNotBlank()) put("keyscale", keyScale)
        // ACE-Step wants beats per bar ("4"), not "4/4".
        if (timeSignature.isNotBlank()) put("timesignature", timeSignature.substringBefore('/').trim())
        if (vocalLanguage.isNotBlank()) put("vocal_language", vocalLanguage)
        put("seed", seed)
        // The server picks a random lm_seed when it isn't sent, so a typed seed alone never repeated a song.
        if (seed >= 0) put("lm_seed", seed)
        // The 2B sftturbo50 GGUF has no is_turbo flag, so on auto the server would
        // run 50 steps at shift 1.0; send the turbo schedule it was made for.
        if (steps > 0) put("inference_steps", steps.coerceAtMost(100)) else if (turboFix) put("inference_steps", 8)
        if (guidanceScale > 0f) put("guidance_scale", guidanceScale)
        if (shift > 0f) put("shift", shift) else if (turboFix) put("shift", 3.0f)
        put("lm_cfg_scale", lmCfgScale)
        put("lm_temperature", lmTemperature)
        put("lm_top_p", lmTopP)
        if (lmTopK > 0) put("lm_top_k", lmTopK)
        put("output_format", format)
        put("lm_mode", lmMode)
        if (lmModel.isNotBlank()) put("lm_model", lmModel)
        if (ditModel.isNotBlank()) put("synth_model", ditModel)
        if (usesSource) {
            put("task_type", taskType)
            if (taskType == "cover") put("audio_cover_strength", coverStrength.coerceIn(0f, 1f))
            if (taskType == "repaint") {
                put("repainting_start", repaintStart)
                put("repainting_end", repaintEnd)
            }
        }
        if (adapter.isNotBlank()) {
            put("adapter", adapter)
            put("adapter_scale", adapterScale.coerceIn(0f, 2f))
        }
    }
}
