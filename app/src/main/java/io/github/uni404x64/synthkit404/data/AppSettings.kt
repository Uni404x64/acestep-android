package io.github.uni404x64.synthkit404.data

import android.content.Context
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    /** int8 (upstream default) | fp16 | fp32: NPU matmul / attention / activation precision. */
    val hexagonPrecision: String = EngineDefaults.HEXAGON_PRECISION,
    /** GGML_HEXAGON_OPFILTER regex: ops matching it stay on the CPU. Blank = none. */
    val hexagonOpFilter: String = "",
    /** Run the audio decoder (VAE) on the CPU when a GPU/NPU backend is picked. */
    val vaeOnCpu: Boolean = EngineDefaults.VAE_ON_CPU,
)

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
            vaeOnCpu = prefs.getBoolean("vae_on_cpu", d.vaeOnCpu),
        )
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
            .putBoolean("vae_on_cpu", s.vaeOnCpu)
            .apply()
    }
}
