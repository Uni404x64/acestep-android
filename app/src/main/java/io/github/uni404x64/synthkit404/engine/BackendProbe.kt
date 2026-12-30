package io.github.uni404x64.synthkit404.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class ProbeResult(
    val backend: Backend,
    val bundled: Boolean,
    val modules: List<String> = emptyList(),
    val launched: Boolean = false,
    val exitCode: Int? = null,
    val crashed: Boolean = false,
    val version: String? = null,
    /** Every device ggml reported, e.g. [CPU, GPUOpenCL]. */
    val devices: List<String> = emptyList(),
    val output: String = "",
    val error: String? = null,
) {
    /** True when this backend contributed a device beyond CPU (or is CPU and works). */
    val works: Boolean
        get() = launched && !crashed && when (backend) {
            Backend.CPU -> devices.any { it.equals("CPU", ignoreCase = true) }
            else -> devices.any { !it.equals("CPU", ignoreCase = true) }
        }
}

/**
 * One-shot, isolated backend probe. Each backend is tried in its own short
 * ace-server process with only CPU + that backend loadable, so a bad GPU or
 * NPU driver can kill the probe subprocess but never the app.
 *
 * `--device <bogus> --models <empty dir>` makes ace-server list the devices
 * ggml found and exit, then print its usage banner (which carries the
 * version). No model files, no port.
 */
object BackendProbe {

    suspend fun probe(context: Context, backend: Backend): ProbeResult = withContext(Dispatchers.IO) {
        val bin = EngineEnv.serverBinary(context)
        val modules = EngineEnv.bundledModules(context, backend).map { it.name }
        if (!bin.exists() || modules.isEmpty()) {
            return@withContext ProbeResult(backend, bundled = false, modules = modules)
        }
        val emptyModels = File(context.cacheDir, "probe-empty-models").apply { mkdirs() }
        try {
            val dir = EngineEnv.backendDir(context, setOf(backend))
            val pb = ProcessBuilder(
                bin.absolutePath, "--device", "__probe__", "--models", emptyModels.absolutePath,
            ).redirectErrorStream(true)
            pb.environment().putAll(EngineEnv.environment(context, dir))
            val (code, out) = run(pb)
            val devices = Regex("Available:(.*)").find(out)
                ?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))?.filter { it.isNotBlank() }
                .orEmpty()
            val version = Regex("acestep\\.cpp\\s+(.+)").find(out)?.groupValues?.get(1)?.trim()
            // ace-server exits 1 here by design; anything >= 128 is a signal (crash).
            ProbeResult(
                backend = backend,
                bundled = true,
                modules = modules,
                launched = true,
                exitCode = code,
                crashed = code == null || code >= 128,
                version = version,
                devices = devices,
                output = out.lineSequence().filter { it.isNotBlank() && !it.startsWith("  ") }
                    .take(40).joinToString("\n"),
            )
        } catch (t: Throwable) {
            ProbeResult(backend, bundled = true, modules = modules, error = "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun run(pb: ProcessBuilder): Pair<Int?, String> {
        val proc = pb.start()
        val out = StringBuilder()
        val reader = Thread {
            proc.inputStream.bufferedReader().forEachLine { line ->
                if (out.length < 64_000) out.appendLine(line)
            }
        }.apply { start() }
        val finished = proc.waitFor(30, TimeUnit.SECONDS)
        if (!finished) proc.destroyForcibly()
        reader.join(2000)
        return (if (finished) proc.exitValue() else null) to out.toString()
    }
}
