package io.github.uni404x64.synthkit404.engine

import io.github.uni404x64.synthkit404.data.CrashLog
import android.content.Context
import io.github.uni404x64.synthkit404.data.AppSettings
import io.github.uni404x64.synthkit404.data.EngineSettings
import io.github.uni404x64.synthkit404.models.ModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

sealed interface EngineState {
    data object Stopped : EngineState
    data object Starting : EngineState
    data class Ready(val port: Int, val backend: Backend) : EngineState
    /** The process died on its own (low-memory kill, driver crash, ...). */
    data class Crashed(val exitCode: Int?, val tail: String) : EngineState
    data class Failed(val message: String) : EngineState
}

/** Progress parsed from ace-server's log lines. */
data class EngineProgress(val stage: String, val step: Int = 0, val total: Int = 0) {
    val fraction: Float? get() = if (total > 0) (step.toFloat() / total).coerceIn(0f, 1f) else null
}

/**
 * Owns the local ace-server process: picks a free loopback port, launches the
 * bundled binary with mobile-safe flags and only the chosen backend loadable,
 * keeps a ring buffer of its output for the diagnostics console, and notices
 * when it dies.
 *
 * Flags: --vae-chunk/--vae-overlap from settings (default 256/16), never
 * --keep-loaded (ace-server then loads one model at a time and frees it, which
 * keeps peak RAM phone-sized), optional --no-fa and --clamp-fp16.
 */
class EngineController(
    private val context: Context,
    private val settings: AppSettings,
    private val models: ModelStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.coroutineHandler)
    private val lock = Mutex()

    private val _state = MutableStateFlow<EngineState>(EngineState.Stopped)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _progress = MutableStateFlow<EngineProgress?>(null)
    val progress: StateFlow<EngineProgress?> = _progress.asStateFlow()

    private val ring = ArrayDeque<String>()
    private val LOG_LINES = 3000 // a full render log fits, so Copy logs gets all of it
    private val _log = MutableStateFlow<List<String>>(emptyList())
    /** Last lines of ace-server output (sanitized: no app paths). */
    val log: StateFlow<List<String>> = _log.asStateFlow()

    /**
     * Every log line also goes to files/logs/engine.log (rotated at 3 MB), and
     * the ring is refilled from it at start-up, so switching apps or Android
     * killing the process doesn't lose the log. Only Clear empties it.
     */
    private val logFile = java.io.File(context.filesDir, "logs/engine.log")
    private var logOut: java.io.Writer? = null

    /** Lines of the render in progress, for its generation.log sidecar (capped at 20k lines). */
    private var capture: ArrayList<String>? = null

    init {
        runCatching {
            if (logFile.isFile) {
                val old = logFile.readLines().takeLast(LOG_LINES - 1)
                if (old.isNotEmpty()) {
                    synchronized(ring) {
                        ring.addAll(old)
                        ring.addLast("[app] --- earlier lines above are from before the app restarted ---")
                        _log.value = ring.toList()
                    }
                }
            }
        }
    }

    private fun writeToFile(line: String) {
        runCatching {
            val out = logOut ?: run {
                logFile.parentFile?.mkdirs()
                if (logFile.length() > 3_000_000) {
                    logFile.renameTo(java.io.File(logFile.parentFile, "engine.log.1"))
                }
                java.io.OutputStreamWriter(java.io.FileOutputStream(logFile, true), Charsets.UTF_8).also { logOut = it }
            }
            out.write(line)
            out.write("\n")
            out.flush()
            if (logFile.length() > 3_000_000) { out.close(); logOut = null }
        }
    }

    /** Last BYOB paste's one-line summary; logged at the next render's start, then cleared. */
    @Volatile var byobSummary: String? = null

    /** Start collecting this render's lines (GenerationQueue, at job start). */
    fun startCapture() = synchronized(ring) { capture = ArrayList() }

    /** Stop collecting and return the render's lines as one text. */
    fun stopCapture(): String = synchronized(ring) {
        val c = capture
        capture = null
        c?.joinToString("\n").orEmpty()
    }

    @Volatile private var process: Process? = null
    @Volatile private var startedWith: EngineSettings? = null
    @Volatile private var expectedExit = false
    private var client: MusicEngineClient? = null

    /** Returns a client for a running engine, starting or restarting it if needed. */
    suspend fun ensureRunning(): MusicEngineClient = lock.withLock {
        val s = settings.value
        val st = _state.value
        val p = process
        if (st is EngineState.Ready && p != null && p.isAlive && sameLaunch(startedWith, s)) {
            return@withLock client!!
        }
        stopLocked()
        startLocked(s)
    }

    suspend fun stop() = lock.withLock { stopLocked() }

    /** Kill now (used by Cancel when the server does not let go, and to reclaim RAM). */
    suspend fun kill() = lock.withLock { stopLocked(force = true) }

    fun resetProgress() { _progress.value = null }

    private fun sameLaunch(a: EngineSettings?, b: EngineSettings): Boolean =
        a != null && a.backend == b.backend && a.threads == b.threads && a.vaeChunk == b.vaeChunk &&
            a.vaeOverlap == b.vaeOverlap && a.noFlashAttention == b.noFlashAttention &&
            a.clampFp16 == b.clampFp16 && a.sharedModelDir == b.sharedModelDir &&
            a.hexagonPowerMode == b.hexagonPowerMode && a.hexagonHostBuf == b.hexagonHostBuf &&
            a.hexagonPrecision == b.hexagonPrecision && a.hexagonOpFilter == b.hexagonOpFilter &&
            a.vaeDevice == b.vaeDevice && a.lmOnCpu == b.lmOnCpu && a.extraEnv.trim() == b.extraEnv.trim() && a.noBatchCfg == b.noBatchCfg

    private suspend fun startLocked(s: EngineSettings): MusicEngineClient = withContext(Dispatchers.IO) {
        _state.value = EngineState.Starting
        val bin = EngineEnv.serverBinary(context)
        if (!bin.exists()) fail("ace-server is missing from this build")
        val modelDir = models.dir()
        if (!models.dirUsable()) fail("The model folder can't be read. Fix it in Models.")
        val missing = models.missingRoles()
        if (missing.isNotEmpty()) fail("Missing models: ${missing.joinToString { it.label }}. Download them in Models.")

        val port = freePort()
        val backendDir = EngineEnv.backendDir(context, EngineEnv.launchBackends(s))
        val args = mutableListOf(
            bin.absolutePath,
            "--models", modelDir.absolutePath,
            "--adapters", models.adaptersDir.absolutePath,
            "--host", "127.0.0.1",
            "--port", port.toString(),
            "--vae-chunk", s.vaeChunk.toString(),
            "--vae-overlap", s.vaeOverlap.toString(),
        )
        // With two accelerators in the backend dir, pick the engine's own explicitly.
        s.backend.ggmlDevice?.let { args += listOf("--device", it) }
        if (s.noFlashAttention) args += "--no-fa"
        if (s.clampFp16) args += "--clamp-fp16"
        if (s.noBatchCfg) args += "--no-batch-cfg"

        appendLog(
            "[app] starting engine: backend=${s.backend.id} threads=${s.threads} vae=${s.vaeChunk}/${s.vaeOverlap} vae_device=${s.vaeDevice.id} port=$port" +
                (if (s.backend == Backend.HEXAGON) " hexagon_power=${s.hexagonPowerMode} hostbuf=${if (s.hexagonHostBuf) 1 else 0} precision=${s.hexagonPrecision}" else "") +
                (args.filter { it.startsWith("--no-") || it == "--clamp-fp16" }.takeIf { it.isNotEmpty() }?.joinToString(" ", prefix = " flags=") ?: ""),
        )
        val pb = ProcessBuilder(args).redirectErrorStream(true).directory(context.cacheDir)
        pb.environment().putAll(
            EngineEnv.environment(
                context, backendDir, threads = s.threads,
                hexagonPowerMode = s.hexagonPowerMode, hexagonHostBuf = s.hexagonHostBuf,
            ),
        )
        val accel = EngineEnv.acceleratorEnv(s)
        pb.environment().putAll(accel)
        if (accel.isNotEmpty()) appendLog("[app] accelerator env: " + accel.entries.joinToString(" ") { "${it.key}=${it.value}" })
        val proc = try { pb.start() } catch (t: Throwable) { fail("Could not launch ace-server: ${t.message}") }
        process = proc
        expectedExit = false
        startedWith = s
        startReader(proc)

        val c = AceStepNativeClient("http://127.0.0.1:$port")
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive) {
                val tail = _log.value.takeLast(15).joinToString("\n")
                process = null
                _state.value = EngineState.Crashed(runCatching { proc.exitValue() }.getOrNull(), tail)
                throw EngineHttpException(-1, "Engine exited during startup")
            }
            if (c.health()) {
                client = c
                _state.value = EngineState.Ready(port, s.backend)
                return@withContext c
            }
            delay(250)
        }
        stopLocked(force = true)
        fail("Engine did not answer within 60 s")
    }

    private fun fail(msg: String): Nothing {
        _state.value = EngineState.Failed(msg)
        throw IllegalStateException(msg)
    }

    private fun stopLocked(force: Boolean = false) {
        val p = process ?: run { if (_state.value !is EngineState.Crashed) _state.value = EngineState.Stopped; return }
        expectedExit = true
        process = null
        client = null
        if (force) {
            p.destroyForcibly()
        } else {
            p.destroy() // SIGTERM: ace-server finishes cleanly
            if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly()
        }
        runCatching { p.waitFor(2, TimeUnit.SECONDS) }
        appendLog("[app] engine stopped")
        _state.value = EngineState.Stopped
    }

    private fun startReader(proc: Process) {
        Thread({
            runCatching {
                proc.inputStream.bufferedReader().forEachLine { line -> onLine(line) }
            }
            val code = runCatching { proc.waitFor() }.getOrNull()
            if (!expectedExit && process === proc) {
                process = null
                client = null
                val tail = _log.value.takeLast(15).joinToString("\n")
                appendLog("[app] engine exited unexpectedly (code $code)")
                _state.value = EngineState.Crashed(code, tail)
            }
        }, "ace-server-reader").apply { isDaemon = true; start() }
    }

    private val lmStep = Regex("""\[LM-Phase2\] Step (\d+).*?(\d+) total codes""")
    private val lm1Step = Regex("""\[LM-Phase1\] Step (\d+)""")
    private val ditStep = Regex("""\[DiT\] Step (\d+)/(\d+)""")

    private fun onLine(raw: String) {
        appendLog(raw)
        ditStep.find(raw)?.let {
            _progress.value = EngineProgress("Synthesizing", it.groupValues[1].toInt(), it.groupValues[2].toInt())
            return
        }
        lmStep.find(raw)?.let {
            // Phase 2 of the LM writes 5 audio codes per second of music.
            val expected = expectedCodes
            _progress.value = EngineProgress("Composing", it.groupValues[2].toInt(), expected)
            return
        }
        lm1Step.find(raw)?.let { _progress.value = EngineProgress("Writing lyrics and metadata"); return }
        when {
            raw.contains("[VAE]") -> _progress.value = EngineProgress("Decoding audio")
            raw.contains("[Load]") && _progress.value == null -> _progress.value = EngineProgress("Loading model")
        }
    }

    /** Set by the queue so LM progress can show a fraction (duration x 5 Hz). */
    @Volatile var expectedCodes: Int = 0

    private fun appendLog(line: String) {
        val clean = sanitize(line)
        synchronized(ring) {
            ring.addLast(clean)
            while (ring.size > LOG_LINES) ring.removeFirst()
            _log.value = ring.toList()
            capture?.let { if (it.size < 20_000) it.add(clean) }
            writeToFile(clean)
        }
    }

    private val appPaths = listOfNotNull(
        context.applicationInfo.nativeLibraryDir,
        context.filesDir.absolutePath,
        context.cacheDir.absolutePath,
        context.getExternalFilesDir(null)?.absolutePath,
    )

    private fun sanitize(line: String): String {
        var out = line
        for (p in appPaths) out = out.replace(p, "<app>")
        return out
    }

    private fun freePort(): Int =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    /** App-side line in the console (outgoing payloads, client errors). */
    fun note(line: String) = appendLog("[App] $line")

    /** Diagnostics -> Clear: empty the log ring. */
    fun clearLogs() {
        synchronized(ring) {
            ring.clear()
            _log.value = emptyList()
            runCatching { logOut?.close() }
            logOut = null
            runCatching { logFile.delete(); java.io.File(logFile.parentFile, "engine.log.1").delete() }
        }
    }

    /** Last lines for an error report. */
    fun tail(n: Int = 15): String = _log.value.takeLast(n).joinToString("\n")
}
