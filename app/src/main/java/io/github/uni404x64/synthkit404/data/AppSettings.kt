package io.github.uni404x64.synthkit404.data

import android.content.Context
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import io.github.uni404x64.synthkit404.engine.VaeDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The top of the De-hiss strength range (the safe upper bound of the release). */
const val HISSY_MAX = 1.5f

/** Everything the user can change, persisted in SharedPreferences. */
data class EngineSettings(
    val backend: Backend = EngineDefaults.BACKEND,
    val threads: Int = EngineDefaults.CPU_THREADS,
    val vaeChunk: Int = EngineDefaults.VAE_CHUNK,
    val vaeOverlap: Int = EngineDefaults.VAE_OVERLAP,
    val noFlashAttention: Boolean = false,
    val clampFp16: Boolean = false,
    /** Absolute path of a user-picked shared folder, or null for app storage. */
    val sharedModelDir: String? = null,
    val packId: String = "fast",
    /** Preferred model file names; empty = let ace-server take the first it finds. */
    val lmModel: String = "",
    val ditModel: String = "",
    val hexagonPowerMode: String = EngineDefaults.HEXAGON_POWER_MODE,
    val hexagonHostBuf: Boolean = EngineDefaults.HEXAGON_HOSTBUF,
    /** int8 (upstream default) | fp16 | fp32 | hvx: NPU matmul / attention / activation precision. */
    val hexagonPrecision: String = EngineDefaults.HEXAGON_PRECISION,
    /** GGML_HEXAGON_OPFILTER regex: ops matching it stay on the CPU. Blank = none. */
    val hexagonOpFilter: String = "",
    /** Where the audio decoder (VAE) runs: same device as the engine, CPU, or Vulkan GPU. */
    val vaeDevice: VaeDevice = EngineDefaults.VAE_DEVICE,
    /** Run the 5 Hz LM on the CPU when a GPU/NPU backend is picked (ACE_CPU_STAGES=LM). */
    val lmOnCpu: Boolean = false,
    /** --no-batch-cfg: run CFG's cond and uncond passes separately (LM + DiT) instead of as a batch of 2. */
    val noBatchCfg: Boolean = false,
    /** Skip POST /lm and send the request straight to /synth (DiT only). No engine restart needed. */
    val skipLm: Boolean = false,
    /** Debug: extra KEY=VALUE env vars for ace-server (GGML_* / ACE_* only), e.g. GGML_VK_DISABLE_FUSION=1. */
    val extraEnv: String = "",
    // ---- Engine choice. "acestep" = ACE-Step 1.5 (built in, default), "acemusic" = ACE Music Flash
    // (acemusic.cpp am-server, user-supplied GGUFs). Flash keeps its own fields below, so switching
    // engines never overwrites the other one's settings.
    val engineType: String = ENGINE_ACESTEP,
    /** Flash GGUF file names in the model folder ("" = the first one found for that slot). */
    val flashLm: String = "",
    val flashDit: String = "",
    val flashDecoder: String = "",
    /** --low-vram: one model resident at a time (no streaming). */
    val flashLowVram: Boolean = true,
    val flashVaeChunk: Int = 96,
    val flashVaeOverlap: Int = 16,
    /** "same" (the backend above) or "cpu", per stage. */
    val flashLmDevice: String = "same",
    val flashDecoderDevice: String = "cpu",
    /** Have the LM write an ABC score between its plan and the music codes. */
    val flashAbc: Boolean = false,
    /** Frames a DiT window renders again: 12, 16 or 32. */
    val flashRedo: Int = 16,
    /** LM token seed; -1 = the same as the song's seed. */
    val flashLmSeed: Long = -1,
    /** Flash's own DiT step count; 0 = leave it to the engine (ACE-Step's Tune steps don't carry over). */
    val flashSteps: Int = 0,
    /** Hissyfilter weights in the model folder ("" = the first one found; none = off). */
    val flashHissy: String = "",
    /** De-hiss strength, 0 (off) to 1.5; 1 is the release's. Sent with each Flash request. */
    val flashHissyStrength: Float = 1.0f,
    /**
     * Sampling of Flash's music codes (the LM's long stage); 0, or -1 for the window,
     * leaves each to the release recipe: temperature 1.0, top_k 100, top_p 0.95,
     * repetition_penalty 1.2 over a window of 50. The plan stage keeps its own.
     */
    val flashTemperature: Float = 0f,
    val flashTopK: Int = 0,
    val flashTopP: Float = 0f,
    val flashPenalty: Float = 0f,
    val flashWindow: Int = -1,
    /** Render the next Flash songs from the newest Flash song's music codes (no LM pass). */
    val flashReuseCodes: Boolean = false,
    /** Both engines: a new engine process for every song, so nothing in memory (or on the NPU) is left from the last one. */
    val freshEngine: Boolean = true,
    /** Flash keeps the description as written in its plan, instead of rewriting it (FlashEngine.lockCaption). */
    val flashLockCaption: Boolean = true,
    /** Flash renderer: "native" (DiT + decoder) or "hybrid" (the 25 Hz codes through the person's YuE2 GGUFs). */
    val flashRenderer: String = "native",
    /** Hybrid: YuE2 NAR steps (6-32) and guidance (0.5-3.0). */
    val hybridSteps: Int = 12,
    val hybridGuidance: Float = 1.0f,
) {
    val isFlash: Boolean get() = engineType == ENGINE_ACEMUSIC

    /** VAE tiles of the engine in use. */
    val activeVaeChunk: Int get() = if (isFlash) flashVaeChunk else vaeChunk
    val activeVaeOverlap: Int get() = if (isFlash) flashVaeOverlap else vaeOverlap

    companion object {
        const val ENGINE_ACESTEP = "acestep"
        const val ENGINE_ACEMUSIC = "acemusic"
    }

    /**
     * The Hexagon setup Uni verified on the S25 (T14: a 2:30 song in 171 s):
     * everything on HTP0 incl. the VAE and the LM, flash attention on, no clamp,
     * batched CFG, HMX FP16 + F32 preset, 8 threads, VAE tiles 256/16.
     * Keeps models, packs and the debug env as they are.
     */
    fun withNpuRecommended(): EngineSettings = copy(
        backend = Backend.HEXAGON,
        vaeDevice = VaeDevice.SAME,
        lmOnCpu = false,
        skipLm = false,
        noFlashAttention = false,
        clampFp16 = false,
        noBatchCfg = false,
        hexagonPrecision = "fp32",
        threads = 8,
        vaeChunk = 256,
        vaeOverlap = 16,
    )

    val isNpuRecommended: Boolean get() = this == withNpuRecommended()
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<EngineSettings> = _state.asStateFlow()
    val value: EngineSettings get() = _state.value

    fun update(block: (EngineSettings) -> EngineSettings) {
        val next = block(_state.value)
        if (next == _state.value) return
        _state.value = next
        save(next)
    }

    private fun load(): EngineSettings {
        val d = EngineSettings()
        migrate()
        return EngineSettings(
            backend = prefs.getString("backend", null)
                ?.let { id -> Backend.entries.firstOrNull { it.id == id } } ?: d.backend,
            threads = prefs.getInt("threads", d.threads),
            vaeChunk = prefs.getInt("vae_chunk", d.vaeChunk),
            vaeOverlap = prefs.getInt("vae_overlap", d.vaeOverlap),
            noFlashAttention = prefs.getBoolean("no_fa", d.noFlashAttention),
            clampFp16 = prefs.getBoolean("clamp_fp16", d.clampFp16),
            sharedModelDir = prefs.getString("shared_model_dir", null),
            packId = prefs.getString("pack", d.packId) ?: d.packId,
            lmModel = prefs.getString("lm_model", "") ?: "",
            ditModel = prefs.getString("dit_model", "") ?: "",
            hexagonPowerMode = prefs.getString("hex_power", null)
                ?.takeIf { it in EngineDefaults.HEXAGON_POWER_MODES } ?: d.hexagonPowerMode,
            hexagonHostBuf = prefs.getBoolean("hex_hostbuf", d.hexagonHostBuf),
            hexagonPrecision = prefs.getString("hex_precision", null)
                ?.takeIf { it in EngineDefaults.HEXAGON_PRECISIONS } ?: d.hexagonPrecision,
            hexagonOpFilter = prefs.getString("hex_opfilter", "") ?: "",
            vaeDevice = VaeDevice.of(prefs.getString("vae_device", null)) ?: d.vaeDevice,
            lmOnCpu = prefs.getBoolean("lm_on_cpu", d.lmOnCpu),
            noBatchCfg = prefs.getBoolean("no_batch_cfg", d.noBatchCfg),
            skipLm = prefs.getBoolean("skip_lm", d.skipLm),
            extraEnv = prefs.getString("extra_env", "") ?: "",
            engineType = prefs.getString("engine_type", null)
                ?.takeIf { it == EngineSettings.ENGINE_ACEMUSIC } ?: EngineSettings.ENGINE_ACESTEP,
            flashLm = prefs.getString("flash_lm", "") ?: "",
            flashDit = prefs.getString("flash_dit", "") ?: "",
            flashDecoder = prefs.getString("flash_decoder", "") ?: "",
            flashLowVram = prefs.getBoolean("flash_low_vram", d.flashLowVram),
            flashVaeChunk = prefs.getInt("flash_vae_chunk", d.flashVaeChunk),
            flashVaeOverlap = prefs.getInt("flash_vae_overlap", d.flashVaeOverlap),
            flashLmDevice = prefs.getString("flash_lm_device", null)?.takeIf { it == "cpu" || it == "same" } ?: d.flashLmDevice,
            flashDecoderDevice = prefs.getString("flash_decoder_device", null)?.takeIf { it == "cpu" || it == "same" } ?: d.flashDecoderDevice,
            flashAbc = prefs.getBoolean("flash_abc", d.flashAbc),
            flashRedo = prefs.getInt("flash_redo", d.flashRedo).takeIf { it in setOf(12, 16, 32) } ?: d.flashRedo,
            flashLmSeed = prefs.getLong("flash_lm_seed", d.flashLmSeed),
            flashSteps = prefs.getInt("flash_steps", d.flashSteps).coerceIn(0, 100),
            flashHissy = prefs.getString("flash_hissy", "") ?: "",
            flashHissyStrength = prefs.getFloat("flash_hissy_strength", d.flashHissyStrength)
                .takeIf { it.isFinite() }?.coerceIn(0f, HISSY_MAX) ?: d.flashHissyStrength,
            flashTemperature = prefs.getFloat("flash_temperature", d.flashTemperature).takeIf { it.isFinite() } ?: 0f,
            flashTopK = prefs.getInt("flash_top_k", d.flashTopK),
            flashTopP = prefs.getFloat("flash_top_p", d.flashTopP).takeIf { it.isFinite() } ?: 0f,
            flashPenalty = prefs.getFloat("flash_penalty", d.flashPenalty).takeIf { it.isFinite() } ?: 0f,
            flashWindow = prefs.getInt("flash_window", d.flashWindow),
            flashReuseCodes = prefs.getBoolean("flash_reuse_codes", d.flashReuseCodes),
            freshEngine = prefs.getBoolean("fresh_engine", d.freshEngine),
            flashLockCaption = prefs.getBoolean("flash_lock_caption", d.flashLockCaption),
            flashRenderer = prefs.getString("flash_renderer", d.flashRenderer)?.takeIf { it == "native" || it == "hybrid" } ?: d.flashRenderer,
            hybridSteps = prefs.getInt("hybrid_steps", d.hybridSteps).coerceIn(6, 32),
            hybridGuidance = prefs.getFloat("hybrid_guidance", d.hybridGuidance).takeIf { it.isFinite() }?.coerceIn(0.5f, 3.0f) ?: d.hybridGuidance,
        )
    }

    /**
     * v2 (v0.1.2x): FP16 lowering rendered silence on the NPU, so a saved
     * "fp16" (the old default, written by any settings save) moves to the
     * new "fp32" default once. Picking FP16 again afterwards sticks.
     */
    private fun migrate() {
        val v = prefs.getInt("settings_version", 1)
        if (v >= SETTINGS_VERSION) return
        val e = prefs.edit()
        if (v < 2 && prefs.getString("hex_precision", null) == "fp16") e.putString("hex_precision", "fp32")
        // v4: VAE tiles 64/16 -> 256/16; only the old default moves, a custom pair stays.
        if (v < 4 && prefs.getInt("vae_chunk", 64) == 64 && prefs.getInt("vae_overlap", 16) == 16) {
            e.putInt("vae_chunk", EngineDefaults.VAE_CHUNK).putInt("vae_overlap", EngineDefaults.VAE_OVERLAP)
        }
        // v3: the VAE-on-CPU switch became a 3-way device picker.
        if (v < 3 && prefs.contains("vae_on_cpu")) {
            e.putString("vae_device", if (prefs.getBoolean("vae_on_cpu", true)) "cpu" else "same").remove("vae_on_cpu")
        }
        // v5: --clamp-fp16 clipped the LM's residual stream: no EOS, dead-air audio on CPU
        // and HTP0 alike (Uni's T12 vs T15). Turn it off once; patch 0006 drops the LM clamp anyway.
        if (v < 5) e.putBoolean("clamp_fp16", false)
        e.putInt("settings_version", SETTINGS_VERSION).apply()
    }

    private fun save(s: EngineSettings) {
        prefs.edit()
            .putString("backend", s.backend.id)
            .putInt("threads", s.threads)
            .putInt("vae_chunk", s.vaeChunk)
            .putInt("vae_overlap", s.vaeOverlap)
            .putBoolean("no_fa", s.noFlashAttention)
            .putBoolean("clamp_fp16", s.clampFp16)
            .putString("shared_model_dir", s.sharedModelDir)
            .putString("pack", s.packId)
            .putString("lm_model", s.lmModel)
            .putString("dit_model", s.ditModel)
            .putString("hex_power", s.hexagonPowerMode)
            .putBoolean("hex_hostbuf", s.hexagonHostBuf)
            .putString("hex_precision", s.hexagonPrecision)
            .putString("hex_opfilter", s.hexagonOpFilter)
            .putString("vae_device", s.vaeDevice.id)
            .putBoolean("lm_on_cpu", s.lmOnCpu)
            .putBoolean("no_batch_cfg", s.noBatchCfg)
            .putBoolean("skip_lm", s.skipLm)
            .putString("extra_env", s.extraEnv)
            .putString("engine_type", s.engineType)
            .putString("flash_lm", s.flashLm)
            .putString("flash_dit", s.flashDit)
            .putString("flash_decoder", s.flashDecoder)
            .putBoolean("flash_low_vram", s.flashLowVram)
            .putInt("flash_vae_chunk", s.flashVaeChunk)
            .putInt("flash_vae_overlap", s.flashVaeOverlap)
            .putString("flash_lm_device", s.flashLmDevice)
            .putString("flash_decoder_device", s.flashDecoderDevice)
            .putBoolean("flash_abc", s.flashAbc)
            .putInt("flash_redo", s.flashRedo)
            .putLong("flash_lm_seed", s.flashLmSeed)
            .putInt("flash_steps", s.flashSteps)
            .putString("flash_hissy", s.flashHissy)
            .putFloat("flash_hissy_strength", s.flashHissyStrength)
            .putFloat("flash_temperature", s.flashTemperature)
            .putInt("flash_top_k", s.flashTopK)
            .putFloat("flash_top_p", s.flashTopP)
            .putFloat("flash_penalty", s.flashPenalty)
            .putInt("flash_window", s.flashWindow)
            .putBoolean("flash_reuse_codes", s.flashReuseCodes)
            .putBoolean("fresh_engine", s.freshEngine)
            .putBoolean("flash_lock_caption", s.flashLockCaption)
            .putString("flash_renderer", s.flashRenderer)
            .putInt("hybrid_steps", s.hybridSteps)
            .putFloat("hybrid_guidance", s.hybridGuidance)
            .putInt("settings_version", SETTINGS_VERSION)
            .apply()
    }

    companion object {
        const val SETTINGS_VERSION = 5
    }
}
