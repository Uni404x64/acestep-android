package io.github.uni404x64.synthkit404.engine

import android.content.Context
import android.system.Os
import java.io.File

/**
 * GGML compute backends shipped as dynamically loaded modules in
 * jniLibs/arm64-v8a. CPU is always on; the rest are opt-in.
 */
enum class Backend(val id: String, val label: String, val libPrefix: String) {
    CPU("cpu", "CPU", "libggml-cpu"),
    OPENCL("opencl", "OpenCL (Adreno)", "libggml-opencl"),
    VULKAN("vulkan", "Vulkan", "libggml-vulkan"),
    HEXAGON("hexagon", "Hexagon NPU", "libggml-hexagon"), // Phase 4.5, not bundled yet
}

/** Mobile-safe engine defaults (Uni's guardrails, 2026-12-20). */
object EngineDefaults {
    val BACKEND = Backend.CPU

    /** Fixed count, not core count: keeps work off efficiency cores and limits heat. */
    const val CPU_THREADS = 4

    /** Overrides ace-server's desktop tiling (1024 / 64). */
    const val VAE_CHUNK = 64
    const val VAE_OVERLAP = 16

    /** One of ggml-hexagon's names: balanced, high_performance, burst, ... */
    const val HEXAGON_POWER_MODE = "balanced"
}

/**
 * Builds the process environment for every ace-server launch: the long-running
 * engine (Phase 2 EngineService) and the one-shot backend probes.
 */
object EngineEnv {

    fun nativeDir(context: Context) = File(context.applicationInfo.nativeLibraryDir)

    fun serverBinary(context: Context) = File(nativeDir(context), "libace_server.so")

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
    ): Map<String, String> {
        val native = nativeDir(context).absolutePath
        return mapOf(
            // ggml core + libc++_shared live next to the executable; the
            // vendor dir is where Snapdragon keeps libOpenCL.so.
            "LD_LIBRARY_PATH" to "$native:/vendor/lib64",
            "ACE_BACKEND_DIR" to backendDir.absolutePath,
            "ACE_THREADS" to threads.toString(),
            // FastRPC looks for the Hexagon HTP skeleton libs here (Phase 4.5).
            "ADSP_LIBRARY_PATH" to native,
            "CDSP_LIBRARY_PATH" to native,
            "GGML_HEXAGON_POWER_MODE" to hexagonPowerMode,
        )
    }
}
