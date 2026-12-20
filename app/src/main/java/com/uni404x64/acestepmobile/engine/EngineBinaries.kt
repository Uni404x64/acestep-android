package com.uni404x64.acestepmobile.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The ace-server builds bundled in the APK. Both are PIE executables packaged
 * as lib*.so so Android extracts them to nativeLibraryDir, the only app
 * location SELinux lets us exec() from on API 29+.
 */
enum class EngineVariant(val fileName: String, val label: String) {
    CPU("libace_server.so", "CPU (default)"),
    VULKAN("libace_server_vk.so", "Vulkan (experimental)"),
}

data class ProbeResult(
    val variant: EngineVariant,
    val present: Boolean,
    val sizeBytes: Long = 0,
    val launched: Boolean = false,
    val version: String? = null,
    val devices: List<String> = emptyList(),
    val exitCode: Int? = null,
    val output: String = "",
    val error: String? = null,
)

object EngineBinaries {

    fun file(context: Context, variant: EngineVariant): File =
        File(context.applicationInfo.nativeLibraryDir, variant.fileName)

    /**
     * Launch the binary twice with arguments that make it exit right away:
     *  1. `--device <bogus> --models <empty>` lists the compute devices ggml
     *     found (proves the binary runs and, for Vulkan, that the driver loads).
     *  2. no arguments prints the usage banner, which carries the version.
     * No model files are needed and nothing binds a port.
     */
    suspend fun probe(context: Context, variant: EngineVariant): ProbeResult =
        withContext(Dispatchers.IO) {
            val bin = file(context, variant)
            if (!bin.exists()) {
                return@withContext ProbeResult(variant, present = false)
            }
            val emptyModels = File(context.cacheDir, "probe-empty-models").apply { mkdirs() }
            try {
                val devRun = run(bin, listOf("--device", "__probe__", "--models", emptyModels.absolutePath))
                val usageRun = run(bin, emptyList())
                val devices = Regex("Available:(.*)").find(devRun.second)
                    ?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))?.filter { it.isNotBlank() }
                    ?: emptyList()
                val version = Regex("acestep\\.cpp\\s+(.+)").find(usageRun.second)
                    ?.groupValues?.get(1)?.trim()
                ProbeResult(
                    variant = variant,
                    present = true,
                    sizeBytes = bin.length(),
                    launched = true,
                    version = version,
                    devices = devices,
                    exitCode = devRun.first,
                    output = devRun.second.trim(),
                )
            } catch (t: Throwable) {
                ProbeResult(
                    variant = variant,
                    present = true,
                    sizeBytes = bin.length(),
                    launched = false,
                    error = "${t.javaClass.simpleName}: ${t.message}",
                )
            }
        }

    private fun run(bin: File, args: List<String>): Pair<Int?, String> {
        val proc = ProcessBuilder(listOf(bin.absolutePath) + args)
            .redirectErrorStream(true)
            .start()
        val out = StringBuilder()
        val reader = Thread {
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.take(200).forEach { out.appendLine(it) }
            }
        }.apply { start() }
        val finished = proc.waitFor(20, TimeUnit.SECONDS)
        if (!finished) proc.destroyForcibly()
        reader.join(2000)
        return (if (finished) proc.exitValue() else null) to out.toString()
    }
}
