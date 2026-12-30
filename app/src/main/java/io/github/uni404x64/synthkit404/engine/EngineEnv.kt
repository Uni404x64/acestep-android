package io.github.uni404x64.synthkit404.engine

import android.content.Context
import android.system.Os
import java.io.File

/**
 * GGML compute backends shipped as dynamically loaded modules in
 * jniLibs/arm64-v8a. CPU is always on; the rest are opt-in.
 */
enum class Backend(val id: String, val label: String, val libPrefix: String, val ggmlDevice: String?) {
    CPU("cpu", "CPU", "libggml-cpu", null),
    OPENCL("opencl", "OpenCL (Adreno)", "libggml-opencl", "GPUOpenCL"),
    VULKAN("vulkan", "Vulkan", "libggml-vulkan", "Vulkan0"),
    HEXAGON("hexagon", "Hexagon NPU (HTP0)", "libggml-hexagon", "HTP0"), // offered only where NpuCheck finds the NPU
}

/** Where the audio decoder (VAE, and its encoder) runs. */
enum class VaeDevice(val id: String, val label: String) {
    SAME("same", "Same as engine"),
    CPU("cpu", "CPU"),
    VULKAN("vulkan", "Vulkan GPU");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** Mobile-safe engine defaults (Uni's guardrails, 2026-12-20). */
object EngineDefaults {
    val BACKEND = Backend.CPU

    /** Fixed count, not core count: keeps work off efficiency cores and limits heat. */
    const val CPU_THREADS = 4

    /**
     * Overrides ace-server's desktop tiling (1024 / 64). 256 latent frames per
     * tile (~10 s of audio) keeps peak RAM phone-sized; a lean 16-frame overlap
     * means each tile keeps 224 of its 256 frames instead of throwing half away.
     */
    const val VAE_CHUNK = 256
    const val VAE_OVERLAP = 16

    /** One of ggml-hexagon's GGML_HEXAGON_POWER_MODE names. */
    const val HEXAGON_POWER_MODE = "high_performance"
    val HEXAGON_POWER_MODES = listOf("balanced", "high_performance", "sustained_high_performance")

    /** GGML_HEXAGON_HOSTBUF: shared FastRPC host buffers; 0 for older drivers that hit IOVA limits. */
    const val HEXAGON_HOSTBUF = true

    /**
     * NPU precision. ggml-hexagon's own default is W8A8 integer HMX for
     * matmul and attention plus F32->F16 lowering of activations, which is
     * tuned for LLMs. Music diffusion is far more precision-sensitive:
     * on an S25 (8 Elite), FP16 lowering (OPLOWER=1) rendered pure silence,
     * while FP16 HMX with FP32 activations ("fp32") gave real audio. So
     * "fp32" is the default. "hvx" skips the HMX matrix unit entirely.
     */
    const val HEXAGON_PRECISION = "fp32"
    val HEXAGON_PRECISIONS = listOf("int8", "fp16", "fp32", "hvx")

    /** The VAE (snake activations, big F32 convs) is the most precision-sensitive stage, so CPU is the safe default. */
    val VAE_DEVICE = VaeDevice.CPU

    /** backend_init label of the 5 Hz LM (qwen3-lm.h), for ACE_CPU_STAGES. */
    const val LM_STAGE = "LM"
}

/**
 * Builds the process environment for every ace-server launch: the long-running
 * engine (Phase 2 EngineService) and the one-shot backend probes.
 */
object EngineEnv {

    /**
     * Env for the chosen accelerator: NPU precision knobs (ggml-hexagon's
     * GGML_HEXAGON_MM_SELECT / FA_SELECT / OPLOWER / OPFILTER) and which
     * acestep stages run on another device than the engine's
     * (ACE_STAGE_DEVICES, native patch 0004).
     */
    fun acceleratorEnv(s: io.github.uni404x64.synthkit404.data.EngineSettings): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        stageDevices(s).takeIf { it.isNotEmpty() }?.let { m ->
            env["ACE_STAGE_DEVICES"] = m.entries.joinToString(",") { "${it.key}=${it.value}" }
        }
        if (s.backend == Backend.HEXAGON) {
            // 3 = INT8 W8A8 HMX, 2 = FP16 HMX, 1 = HVX only (each falls back HVX -> CPU per op).
            val (mm, fa, lower) = when (s.hexagonPrecision) {
                "int8" -> Triple("3", "3", "1")
                "fp16" -> Triple("2", "2", "1")
                "hvx" -> Triple("1", "1", "0")
                else -> Triple("2", "2", "0") // fp32
            }
            env["GGML_HEXAGON_MM_SELECT"] = mm
            env["GGML_HEXAGON_FA_SELECT"] = fa
            env["GGML_HEXAGON_OPLOWER"] = lower
            if (s.hexagonOpFilter.isNotBlank()) env["GGML_HEXAGON_OPFILTER"] = s.hexagonOpFilter.trim()
        }
        // Debug field last, so it can override anything above.
        env.putAll(parseExtraEnv(s.extraEnv).vars)
        return env
    }

    class ExtraEnv(val vars: Map<String, String>, val rejected: List<String>)

    private val ENV_KEY = Regex("^(GGML|ACE)_[A-Z0-9_]+$")

    /**
     * The Engine settings debug field: KEY=VALUE pairs separated by spaces,
     * newlines or semicolons (commas stay inside a value, as in
     * ACE_STAGE_DEVICES=VAE=CPU,LM=CPU). A bare KEY means KEY=1. Only
     * GGML_* and ACE_* names pass, so the field can't clobber
     * LD_LIBRARY_PATH or the like.
     */
    fun parseExtraEnv(text: String): ExtraEnv {
        val vars = LinkedHashMap<String, String>()
        val rejected = mutableListOf<String>()
        text.split(Regex("[\\s;]+")).map { it.trim() }.filter { it.isNotEmpty() }.forEach { tok ->
            val key = tok.substringBefore('=').trim()
            val value = if ('=' in tok) tok.substringAfter('=').trim() else "1"
            if (ENV_KEY.matches(key)) vars[key] = value else rejected += tok
        }
        return ExtraEnv(vars, rejected)
    }

    /** Stage label -> ggml device for the stages that leave the engine's device. */
    fun stageDevices(s: io.github.uni404x64.synthkit404.data.EngineSettings): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        if (s.lmOnCpu && s.backend != Backend.CPU) m[EngineDefaults.LM_STAGE] = "CPU"
        val vae = when (s.vaeDevice) {
            VaeDevice.CPU -> if (s.backend != Backend.CPU) "CPU" else null
            VaeDevice.VULKAN -> if (s.backend != Backend.VULKAN) Backend.VULKAN.ggmlDevice else null
            VaeDevice.SAME -> null
        }
        if (vae != null) { m["VAE"] = vae; m["VAE-Enc"] = vae }
        return m
    }

    /** Backends whose modules the engine needs: its own, plus Vulkan for a Vulkan VAE. */
    fun launchBackends(s: io.github.uni404x64.synthkit404.data.EngineSettings): Set<Backend> =
        buildSet {
            add(s.backend)
            if (s.vaeDevice == VaeDevice.VULKAN) add(Backend.VULKAN)
        }

    fun nativeDir(context: Context) = File(context.applicationInfo.nativeLibraryDir)

    fun serverBinary(context: Context) = File(nativeDir(context), "libace_server.so")

    /** acemusic.cpp's am-server (ACE Music Flash), same packaging trick. */
    fun flashBinary(context: Context) = File(nativeDir(context), "libam_server.so")

    /** Backend module files present in this APK, e.g. libggml-cpu-android_armv8.6_1.so. */
    fun bundledModules(context: Context, backend: Backend): List<File> =
        nativeDir(context).listFiles().orEmpty()
            .filter { f ->
                val n = f.name
                n.endsWith(".so") && (n == "${backend.libPrefix}.so" || n.startsWith("${backend.libPrefix}-"))
            }
            .sortedBy { it.name }

    /**
     * A private folder of symlinks to just the chosen backend modules (CPU is
     * always included). ace-server loads backends only from here via the
     * ACE_BACKEND_DIR patch, so a GPU or NPU driver the user did not enable is
     * never dlopen'd.
     */
    fun backendDir(context: Context, backends: Set<Backend>): File {
        val chosen = (backends + Backend.CPU).sortedBy { it.ordinal }
        val dir = File(context.filesDir, "backends/" + chosen.joinToString("+") { it.id })
        dir.deleteRecursively()
        dir.mkdirs()
        for (b in chosen) {
            for (f in bundledModules(context, b)) {
                Os.symlink(f.absolutePath, File(dir, f.name).absolutePath)
            }
        }
        return dir
    }

    fun environment(
        context: Context,
        backendDir: File,
        threads: Int = EngineDefaults.CPU_THREADS,
        hexagonPowerMode: String = EngineDefaults.HEXAGON_POWER_MODE,
        hexagonHostBuf: Boolean = EngineDefaults.HEXAGON_HOSTBUF,
    ): Map<String, String> {
        val native = nativeDir(context).absolutePath
        // FastRPC searches these (';'-separated) for the libggml-htp-v*.so skel.
        val dsp = listOf(native, "/vendor/dsp/cdsp", "/system/lib/rfsa/adsp", "/system/vendor/lib/rfsa/adsp", "/dsp")
            .joinToString(";")
        return mapOf(
            // ggml core + libc++_shared live next to the executable; the
            // vendor dir is where Snapdragon keeps libOpenCL.so.
            "LD_LIBRARY_PATH" to "$native:/vendor/lib64",
            "ACE_BACKEND_DIR" to backendDir.absolutePath,
            "ACE_THREADS" to threads.toString(),
            "ADSP_LIBRARY_PATH" to dsp,
            "CDSP_LIBRARY_PATH" to dsp,
            "GGML_HEXAGON_POWER_MODE" to hexagonPowerMode,
            "GGML_HEXAGON_HOSTBUF" to if (hexagonHostBuf) "1" else "0",
        )
    }
}
