package io.github.uni404x64.synthkit404.engine

import io.github.uni404x64.synthkit404.data.CrashLog
import android.content.Context
import android.media.MediaMetadataRetriever
import io.github.uni404x64.synthkit404.data.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

data class Track(
    val dir: File,
    val audio: File,
    val title: String,
    val createdAt: Long,
    val seconds: Double,
    val bpm: Int = 0,
    val keyScale: String = "",
    val tookMs: Long = 0,
    val backend: String = "",
)

sealed interface GenState {
    data object Queued : GenState
    data class Running(val stage: String, val fraction: Float?, val startedAt: Long) : GenState
    data class Done(val track: Track, val tookMs: Long) : GenState
    data class Failed(val message: String, val diagnostics: String, val engineCrashed: Boolean) : GenState
    /** Two-stage mode: the LM's Stage 1 draft, waiting for Edit & Synthesize. */
    data class Draft(val stage1: JsonObject, val tookMs: Long) : GenState
    data object Cancelled : GenState
}

/**
 * [preset]: a ready /synth request (a Library re-render or an edited Stage 1
 * draft). The LM is skipped and this goes straight to the DiT.
 */
data class GenJob(
    val id: Long,
    val request: CreateRequest,
    val state: GenState,
    val backend: Backend,
    val preset: JsonObject? = null,
    /** Engine at submit time ("acestep" | "acemusic"), so a queued job keeps its engine. */
    val engine: String = "acestep",
    /** Flash re-render: the saved replay request (no LM pass). */
    val flashReplay: JsonObject? = null,
    /** Flash re-render on another DiT file (another quant), for this job only. */
    val flashDit: String? = null,
    /** Re-render (Hybrid): the Library folder of a Flash song whose codes YuE2 renders (no Flash run). */
    val hybridOf: String? = null,
)

/**
 * Single-worker, sequential render queue: never two renders at once.
 * One-shot flow: POST /lm (generate) -> feed its enriched request to
 * POST /synth -> save the track. Each finished track is a folder with the
 * audio, the request, and the Stage 1 LM output (Phase 3 re-renders from it).
 * State is persisted only by writing those files on completion.
 */
const val GENERATION_LOG = "generation.log"

/** meta.json "status" of an entry without a song: "running" while it renders, then "cancelled" or "failed". */
const val STATUS = "status"
const val STATUS_RUNNING = "running"
const val STATUS_CANCELLED = "cancelled"
const val STATUS_FAILED = "failed"
const val ERROR = "error"

class GenerationQueue(
    private val context: Context,
    private val engine: EngineController,
    private val settings: AppSettings,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.coroutineHandler)
    private val channel = Channel<Long>(Channel.UNLIMITED)
    private val ids = AtomicLong(0)
    /** One engine job at a time: renders and Format share it. */
    private val workLock = Mutex()

    private val _jobs = MutableStateFlow<List<GenJob>>(emptyList())
    val jobs: StateFlow<List<GenJob>> = _jobs.asStateFlow()

    @Volatile private var currentRemoteId: String? = null
    @Volatile private var currentLocalId: Long = -1
    private var worker: Job? = null
    @Volatile private var cancelRequested = false

    val libraryDir: File get() = File(context.filesDir, "library").apply { mkdirs() }

    /** The library folder of the render in progress: made at its start, so a cancel or failure keeps an entry. */
    @Volatile private var currentDir: File? = null

    init {
        // A render that was still running when the app last closed can't finish now: mark it failed.
        runCatching {
            libraryDir.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.forEach { d ->
                val meta = readMeta(d) ?: return@forEach
                if (meta[STATUS]?.jsonPrimitive?.contentOrNull == STATUS_RUNNING) {
                    writeMeta(d, JsonObject(meta + mapOf(
                        STATUS to JsonPrimitive(STATUS_FAILED),
                        ERROR to JsonPrimitive("The app closed before this render finished."),
                    )))
                }
            }
        }
        worker = scope.launch {
            for (id in channel) runJob(id)
        }
    }

    fun submit(
        request: CreateRequest, backendOverride: Backend? = null, preset: JsonObject? = null,
        flashReplay: JsonObject? = null, engineOverride: String? = null, flashDit: String? = null,
    ): Long {
        val id = ids.incrementAndGet()
        val backend = backendOverride ?: settings.value.backend
        val eng = engineOverride ?: if (flashReplay != null) io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC else settings.value.engineType
        _jobs.update { it + GenJob(id, request, GenState.Queued, backend, preset, eng, flashReplay, flashDit?.ifBlank { null }) }
        channel.trySend(id)
        return id
    }

    /**
     * Re-render (Hybrid): a saved Flash song's 25 Hz codes through the person's YuE2 GGUFs,
     * as a new Library entry "Title (Hybrid)". Flash doesn't run; the original stays.
     */
    fun submitHybrid(songDir: File, title: String, caption: String, lyrics: String, seed: Long): Long {
        val id = ids.incrementAndGet()
        val name = Hybrid.title(title)
        val req = CreateRequest(caption = caption, lyrics = lyrics, title = name, seed = seed)
        _jobs.update { it + GenJob(id, req, GenState.Queued, settings.value.backend, engine = io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC, hybridOf = songDir.absolutePath) }
        channel.trySend(id)
        return id
    }

    /** Edit & Synthesize on a Stage 1 draft: the same job goes back in the queue with the edited JSON. */
    fun synthesizeDraft(id: Long, edited: JsonObject) {
        _jobs.update { list ->
            list.map { if (it.id == id && it.state is GenState.Draft) it.copy(state = GenState.Queued, preset = edited) else it }
        }
        channel.trySend(id)
    }

    fun discardDraft(id: Long) {
        if (_jobs.value.firstOrNull { it.id == id }?.state is GenState.Draft) setState(id, GenState.Cancelled)
    }

    /** Retry a failed job, optionally on CPU (after a GPU driver crash or OOM). */
    /** Retry on a specific backend (e.g. OpenCL after an NPU failure) and make it the default. */
    fun retryOn(job: GenJob, backend: Backend) {
        settings.update { it.copy(backend = backend) }
        submit(job.request, backend, job.preset, job.flashReplay, job.engine, job.flashDit)
    }

    fun retry(job: GenJob, onCpu: Boolean) {
        if (onCpu) settings.update { it.copy(backend = Backend.CPU) }
        submit(job.request, if (onCpu) Backend.CPU else null, job.preset, job.flashReplay, job.engine, job.flashDit)
    }

    /**
     * Cancel the running job: ask ace-server first, and if it doesn't let go
     * within a few seconds, kill the process to get the RAM back at once.
     * Queued jobs are simply dropped.
     */
    fun cancel(id: Long) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        if (job.state is GenState.Queued) { setState(id, GenState.Cancelled); return }
        if (id != currentLocalId) return
        cancelRequested = true
        scope.launch {
            val rid = currentRemoteId
            val client = (engine.state.value as? EngineState.Ready)?.let { AceStepNativeClient("http://127.0.0.1:${it.port}") }
            if (rid != null && client != null) {
                client.cancel(rid)
                val stopped = withTimeoutOrNull(5_000) {
                    while (true) {
                        val st = runCatching { client.jobStatus(rid) }.getOrNull()
                        if (st != JobStatus.RUNNING) break
                        delay(250)
                    }
                    true
                }
                if (stopped == null) engine.kill()
            } else {
                engine.kill()
            }
        }
    }

    fun clearFinished() = _jobs.update { list ->
        list.filter { it.state is GenState.Queued || it.state is GenState.Running || it.state is GenState.Draft }
    }

    private fun setState(id: Long, st: GenState) =
        _jobs.update { list -> list.map { if (it.id == id) it.copy(state = st) else it } }

    private suspend fun runJob(id: Long) {
        val job = _jobs.value.firstOrNull { it.id == id }
        if (job == null || job.state !is GenState.Queued) { maybeReleaseService(); return }
        workLock.withLock { runJobLocked(job) }
    }

    private suspend fun runJobLocked(job: GenJob) {
        val id = job.id
        // It may have been cancelled while Format held the engine.
        if (_jobs.value.firstOrNull { it.id == id }?.state !is GenState.Queued) { maybeReleaseService(); return }
        currentLocalId = id
        cancelRequested = false
        val started = System.currentTimeMillis()
        EngineService.acquire(context, EngineService.Reason.RENDER)
        engine.resetProgress()
        // The entry exists from the first second: its log is written line by line as the render goes.
        val dir = runCatching { startEntry(job, started) }.getOrNull()
        currentDir = dir
        engine.startCapture(dir?.let { File(it, GENERATION_LOG) })
        engine.note("Render ${job.id} start: " + renderSummary() + " | " + schedInfo())
        engine.byobSummary?.let { engine.note("BYOB before this render: $it"); engine.byobSummary = null }
        val progressWatcher = scope.launch {
            var lastStage = ""
            var stageAt = started
            engine.progress.collect { p ->
                if (p != null && p.stage != lastStage) {
                    val now = System.currentTimeMillis()
                    if (lastStage.isNotEmpty()) engine.note("Stage done: $lastStage in ${clock(now - stageAt)}")
                    lastStage = p.stage
                    stageAt = now
                    engine.note("Stage ${p.stage} | " + schedInfo())
                }
                if (p != null) {
                    val cur = _jobs.value.firstOrNull { it.id == id }?.state
                    if (cur is GenState.Running) setState(id, GenState.Running(p.stage, p.fraction, started))
                }
            }
        }
        try {
            if (job.backend != settings.value.backend) settings.update { it.copy(backend = job.backend) }
            if (job.engine != settings.value.engineType) settings.update { it.copy(engineType = job.engine) }
            if (job.hybridOf != null) { runHybridRerender(job, started); return }
            setState(id, GenState.Running("Starting engine", null, started))
            if (job.engine == io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC) {
                // A re-render on another DiT quant swaps the file for this job only.
                val keep = settings.value.flashDit
                val swap = job.flashDit != null && job.flashDit != keep
                if (swap) settings.update { it.copy(flashDit = job.flashDit!!) }
                try {
                    runFlash(job, engine.ensureRunning(job.request.freshEngine), started)
                } finally {
                    if (swap) settings.update { it.copy(flashDit = keep) }
                }
                return
            }
            val client = modelsVisible(engine.ensureRunning(job.request.freshEngine))
            val s = settings.value
            // DiT only: the Skip-LM switch, or a source-audio task (cover /
            // repaint / extend), which conditions on the source, not LM codes.
            // /synth doesn't echo a server-picked seed, so pick it here and the
            // real seed lands in the request and meta.json.
            val preset = job.preset
            val direct = preset != null || s.skipLm || job.request.usesSource
            val presetSeed = preset?.get("seed")?.jsonPrimitive?.longOrNull
            val request = when {
                preset != null -> job.request.copy(
                    seed = presetSeed?.takeIf { it >= 0 } ?: Random.nextLong(0, Int.MAX_VALUE.toLong()),
                    pauseAfterDraft = false,
                )
                direct && job.request.seed < 0 -> job.request.copy(seed = Random.nextLong(0, Int.MAX_VALUE.toLong()))
                else -> job.request
            }
            val ace = if (preset != null) {
                // Keep the draft or saved Stage 1 as-is; only the seed and
                // the models picked right now are set.
                val dit = effectiveDit(s)
                fun auto(k: String) = (preset[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.let { it <= 0.0 } ?: true
                JsonObject(
                    preset + buildJsonObject {
                        put("seed", request.seed)
                        if (dit.isNotBlank()) put("synth_model", dit)
                        // Same 2B sftturbo50 fix as toAceRequest, for saved Stage 1s on auto.
                        if (io.github.uni404x64.synthkit404.models.ModelVariants.needsTurboSchedule(dit)) {
                            if (auto("inference_steps")) put("inference_steps", 8)
                            if (auto("shift")) put("shift", 3.0f)
                        }
                    },
                )
            } else {
                request.toAceRequest(s.lmModel, effectiveDit(s))
            }

            val stage1: JsonObject?
            if (preset != null) {
                engine.expectedCodes = 0
                engine.note("Synthesizing a saved Stage 1 (no /lm)")
                stage1 = ace
            } else if (direct) {
                engine.expectedCodes = 0
                engine.note(
                    if (request.usesSource) "${request.taskType}: source audio goes straight to the DiT (no /lm)"
                    else "Skip song planner is on: no /lm, straight to the DiT",
                )
                stage1 = null
            } else {
                engine.expectedCodes = request.durationSec * 5 // 0 when duration is auto
                // Stage 1: LM composes metadata, lyrics and audio codes.
                setState(id, GenState.Running("Composing", null, started))
                engine.note("POST /lm ${logJson(ace)}")
                val lmBytes = runRemote(client) { client.submitLm(ace) }.body
                stage1 = AceStepNativeClient.parseLmResult(lmBytes).firstOrNull()
                    ?: throw IOException("LM returned no result")
                checkCancel()
                if (request.pauseAfterDraft) {
                    engine.note("Two-stage: Stage 1 draft is ready to edit")
                    setState(id, GenState.Draft(stage1, System.currentTimeMillis() - started))
                    return
                }
            }

            // Stage 2: DiT + VAE render the audio from the enriched request
            // (or straight from the user's request when the LM is skipped).
            val synthReq = if (preset != null) ace else stage1 ?: ace
            setState(id, GenState.Running("Synthesizing", null, started))
            engine.note("POST /synth ${logJson(synthReq)}")
            val source = request.sourcePath?.takeIf { request.usesSource }?.let { File(it) }
            if (source != null && !source.exists()) throw IOException("The source audio file is gone. Pick it again.")
            val synth = runRemote(client) { client.submitSynth(synthReq, source) }
            val parts = Multipart.parse(synth.contentType, synth.body)
            val audio = parts.firstOrNull { it.contentType.startsWith("audio/") }
                ?: throw IOException("Synth returned no audio")
            val latent = parts.firstOrNull { it.name == "latent" }

            val track = saveTrack(request, ace, stage1, audio, latent, job.backend, System.currentTimeMillis() - started)
            val took = System.currentTimeMillis() - started
            engine.note("Render ${job.id} done in ${took / 1000}s | " + schedInfo())
            // Per-song log sidecar: lives in the track's folder, so deleting the song deletes it too.
            engine.stopCapture().let { log -> if (track.dir != currentDir || !File(track.dir, GENERATION_LOG).isFile) runCatching { File(track.dir, GENERATION_LOG).writeText(log) } }
            setState(id, GenState.Done(track, took))
            if (!io.github.uni404x64.synthkit404.SynthKitApp.instance.inForeground) {
                ResultNotifier.trackReady(context, track, took)
            }
        } catch (c: CancellationException) {
            engine.note("Render ${job.id} cancelled after ${clock(System.currentTimeMillis() - started)}")
            endEntry(dir, STATUS_CANCELLED, "Cancelled", started)
            setState(id, GenState.Cancelled)
            throw c
        } catch (t: Throwable) {
            if (cancelRequested) {
                engine.note("Render ${job.id} cancelled after ${clock(System.currentTimeMillis() - started)}")
                endEntry(dir, STATUS_CANCELLED, "Cancelled", started)
                setState(id, GenState.Cancelled)
            } else {
                val crashed = engine.state.value is EngineState.Crashed ||
                    (t is IOException && t !is EngineHttpException)
                val msg = when {
                    crashed -> "The engine stopped mid-render (likely out of memory or a GPU driver crash)."
                    else -> t.message ?: t.javaClass.simpleName
                }
                engine.note("Render failed: ${t.javaClass.simpleName}: ${t.message}")
                endEntry(dir, STATUS_FAILED, msg, started)
                setState(id, GenState.Failed(msg, engine.tail(20), crashed))
            }
        } finally {
            engine.stopCapture()   // closes this render's generation.log
            // A two-stage draft is not a song yet: its entry goes (Edit & Synthesize makes a new one).
            val st = _jobs.value.firstOrNull { it.id == id }?.state
            if (dir != null && (st is GenState.Draft || st is GenState.Running || st is GenState.Queued)) {
                if (st is GenState.Draft) runCatching { dir.deleteRecursively() }
                else endEntry(dir, STATUS_FAILED, "The render stopped without a result.", started)
            }
            currentDir = null
            progressWatcher.cancel()
            currentRemoteId = null
            currentLocalId = -1
            engine.resetProgress()
            maybeReleaseService()
        }
    }

    /** True while a render runs or waits; Format is refused then. */
    val busy: Boolean
        get() = _jobs.value.any { it.state is GenState.Queued || it.state is GenState.Running }

    /**
     * Format: the LM's "format" mode (caption + lyrics -> metadata + tidied
     * lyrics, no audio codes). Real ace-server feature, used by the Format button.
     */
    suspend fun format(request: CreateRequest): JsonObject = workLock.withLock {
        EngineService.acquire(context, EngineService.Reason.RENDER)
        try {
            val client = engine.ensureRunning()
            val s = settings.value
            engine.resetProgress()
            engine.expectedCodes = 0
            val req = request.toAceRequest(s.lmModel, s.ditModel, lmMode = "format")
            engine.note("POST /lm ${logJson(req)}")
            val res = try {
                runRemote(client) { client.submitLm(req) }
            } catch (t: Throwable) {
                engine.note("Format failed: ${t.javaClass.simpleName}: ${t.message}"); throw t
            }
            AceStepNativeClient.parseLmResult(res.body).firstOrNull() ?: throw IOException("LM returned no result")
        } finally {
            currentRemoteId = null
            engine.resetProgress()
            maybeReleaseService()
        }
    }

    /**
     * Understand: POST /understand with an audio file. Returns the LM's read
     * of it (caption, lyrics, bpm, key, time signature, language, duration).
     */
    suspend fun understand(audio: File): JsonObject = workLock.withLock {
        EngineService.acquire(context, EngineService.Reason.RENDER)
        try {
            val client = engine.ensureRunning()
            val s = settings.value
            engine.resetProgress()
            engine.expectedCodes = 0
            val req = buildJsonObject {
                if (s.lmModel.isNotBlank()) put("lm_model", s.lmModel)
                if (s.ditModel.isNotBlank()) put("synth_model", s.ditModel)
            }
            engine.note("POST /understand ${audio.name} ${logJson(req)}")
            val res = try {
                runRemote(client) { client.submitUnderstand(audio, req) }
            } catch (t: Throwable) {
                engine.note("Understand failed: ${t.javaClass.simpleName}: ${t.message}"); throw t
            }
            val parts = Multipart.parse(res.contentType, res.body)
            val jsonPart = parts.firstOrNull { it.contentType.contains("json") } ?: parts.firstOrNull()
                ?: throw IOException("Understand returned nothing")
            AceStepNativeClient.parseLmResult(jsonPart.body).firstOrNull() ?: throw IOException("Understand returned no result")
        } finally {
            currentRemoteId = null
            engine.resetProgress()
            maybeReleaseService()
        }
    }

    /** Short hash of a render, to tell at a glance whether two songs are the same to the last bit. */
    private fun fingerprint(b: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(b).take(4).joinToString("") { "%02x".format(it) }

    private fun audioSeconds(f: File): Double? = runCatching {
        MediaMetadataRetriever().run {
            try {
                setDataSource(f.absolutePath)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }
            } finally {
                release()
            }
        }
    }.getOrNull()

    /**
     * Keep the foreground service across back-to-back queued jobs: once it
     * stops, Android won't let a background app start it again.
     */
    private fun maybeReleaseService() {
        if (_jobs.value.none { it.state is GenState.Queued }) {
            EngineService.release(context, EngineService.Reason.RENDER)
        }
    }

    /** Payload for the console: long strings (codes, lyrics) cut short. */
    private fun logJson(o: JsonObject): String = buildJsonObject {
        for ((k, v) in o) {
            val c = (v as? JsonPrimitive)?.takeIf { it.isString }?.content
            when {
                c == null -> put(k, v)
                k == "audio_codes" && c.isNotEmpty() -> put(k, "<${c.count { it == ',' } + 1} codes>")
                c.length > 120 -> put(k, c.take(120).replace("\n", " / ") + "… (${c.length} chars)")
                else -> put(k, c.replace("\n", " / "))
            }
        }
    }.toString()

    private fun checkCancel() { if (cancelRequested) throw IOException("cancelled") }

    /** Submit, then poll /job until it finishes, then fetch the result. */
    private suspend fun runRemote(client: MusicEngineClient, submit: suspend () -> String): JobResult {
        val rid = submit()
        currentRemoteId = rid
        while (true) {
            when (client.jobStatus(rid)) {
                JobStatus.DONE -> return client.jobResult(rid)
                JobStatus.FAILED -> throw EngineHttpException(500, "The engine reported the job failed. See the log.")
                JobStatus.CANCELLED -> throw IOException("cancelled")
                JobStatus.UNKNOWN -> throw EngineHttpException(500, "Unknown job status")
                JobStatus.RUNNING -> delay(500)
            }
        }
    }

    /**
     * Belt and braces for a model that landed after ace-server started: its
     * registry is read only at start. If the LM or DiT this job asks for is
     * on disk but missing from GET /props, restart before /lm so the job
     * doesn't burn a whole LM pass and then fail on "DiT not found".
     */
    private suspend fun modelsVisible(client: MusicEngineClient): MusicEngineClient {
        val s = settings.value
        val props = runCatching { client.props() }.getOrNull() ?: return client
        val models = props["models"] as? JsonObject ?: return client
        fun names(k: String) = (models[k] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.toSet().orEmpty()
        val onDisk = io.github.uni404x64.synthkit404.SynthKitApp.instance.models.localModels().map { it.name }.toSet()
        val want = listOf(s.lmModel to names("lm"), effectiveDit(s) to names("dit"))
        val missing = want.filter { (n, seen) -> n.isNotBlank() && n in onDisk && n !in seen }.map { it.first }
        if (missing.isEmpty()) return client
        engine.note("The engine can't see ${missing.joinToString()} yet (added after it started); restarting it first")
        return engine.restart()
    }

    /**
     * The DiT to ask ace-server for (sent as synth_model, so it is the one it loads):
     * the picked file, else the pack's DiT if
     * it's on disk, else the only DiT there. Blank when it can't be told.
     */
    private fun effectiveDit(s: io.github.uni404x64.synthkit404.data.EngineSettings): String {
        if (s.ditModel.isNotBlank()) return s.ditModel
        val local = io.github.uni404x64.synthkit404.SynthKitApp.instance.models.localModels()
            .filter { it.role == io.github.uni404x64.synthkit404.models.ModelRole.DIT }.map { it.name }
        val pack = io.github.uni404x64.synthkit404.models.ModelCatalog.ditInUse("", s.packId)
        return when {
            pack in local -> pack
            local.size == 1 -> local.first()
            else -> ""
        }
    }

    private fun renderSummary(): String {
        val s = settings.value
        return "backend=${s.backend.id} threads=${s.threads} vae=${s.vaeDevice.id} ${s.vaeChunk}/${s.vaeOverlap}" +
            (if (s.backend == Backend.HEXAGON) " precision=${s.hexagonPrecision} power=${s.hexagonPowerMode}" else "") +
            " lm_on_cpu=${s.lmOnCpu} skip_lm=${s.skipLm} no_fa=${s.noFlashAttention} clamp_fp16=${s.clampFp16}" +
            " no_batch_cfg=${s.noBatchCfg}" + (if (s.extraEnv.isNotBlank()) " env=\"${s.extraEnv}\"" else "")
    }

    /**
     * Whether the app is on screen and which CPUs Android lets it use right
     * now, logged at render start and end: a backgrounded render that crawls
     * shows here if One UI moved the app to a smaller CPU set.
     */
    private fun schedInfo(): String {
        val fg = io.github.uni404x64.synthkit404.SynthKitApp.instance.inForeground
        val cpus = runCatching {
            File("/proc/self/status").readLines().firstOrNull { it.startsWith("Cpus_allowed_list") }
                ?.substringAfter(':')?.trim()
        }.getOrNull() ?: "?"
        val cpuset = runCatching { File("/proc/self/cpuset").readText().trim() }.getOrNull() ?: "?"
        return "app ${if (fg) "on screen" else "in background"}, cpus $cpus, cpuset $cpuset"
    }

    /**
     * ACE Music Flash (am-server): one POST /synth runs plan -> score -> codes
     * -> DiT -> decoder. Poll /job until done, then fetch the audio and the
     * replay multipart (never the audio of a failed job).
     */
    private suspend fun runFlash(job: GenJob, client: MusicEngineClient, started: Long) {
        val id = job.id
        val s = settings.value
        if (job.request.usesSource) throw IOException("Flash can't do Cover, Repaint or Extend. Switch to ACE-Step in Settings → Engine and models.")
        // Reuse music codes (Tune, or reuse_music_codes in BYOB): a new Create renders the codes of the
        // newest Flash song again, so only the engine side changes between A/B takes.
        val reused = if (job.flashReplay == null && job.preset == null && s.flashReuseCodes) lastFlashReplay() else null
        if (job.flashReplay == null && job.preset == null && s.flashReuseCodes && reused == null) {
            engine.note("Reuse music codes is on, but no Flash song in the Library has codes yet: running the LM")
        }
        val replayIn = job.flashReplay ?: reused?.second
        val seed = (replayIn?.get("seed")?.jsonPrimitive?.longOrNull)?.takeIf { it >= 0 }
            ?: job.request.seed.takeIf { it >= 0 } ?: Random.nextLong(0, Int.MAX_VALUE.toLong())
        val req = job.request.copy(seed = seed, pauseAfterDraft = false)
        // Not an IOException of its own: that would read as an engine crash.
        if (replayIn == null) FlashEngine.problem(req)?.let { throw EngineHttpException(400, it) }
        val steps = if (reused != null) s.flashSteps else req.steps
        if (s.flashRenderer == Hybrid.RENDERER_HYBRID) { runFlashHybrid(job, client, started, req, seed, replayIn, reused?.first); return }
        val body = replayIn?.let { FlashEngine.rerender(it, steps, req.format, FlashEngine.hissyStrength(s)) } ?: FlashEngine.request(req, s, seed)
        engine.expectedCodes = replayIn
            ?.let { r -> FlashEngine.str(r, "music_tokens").count { it == ',' } + 1 }
            ?: FlashEngine.expectedCodes(req)
        engine.note(when {
            reused != null -> "Flash: reusing the music codes of ${reused.first} (no LM), same plan and seeds"
            job.flashReplay != null -> "Flash re-render from the saved replay (no LM)"
            else -> "Flash: plan, score and music codes, then DiT and decoder"
        })
        if (replayIn == null) {
            FlashEngine.tagsAlreadySaid(req).takeIf { it.isNotEmpty() }?.let {
                engine.note("Flash caption: tags the description already says, not added again: ${it.joinToString(", ")}")
            }
        }
        setState(id, GenState.Running(if (replayIn != null) "Synthesizing" else "Composing", null, started))
        engine.note("POST /synth (Flash) ${logJson(body)}")
        val rid = client.submitSynth(body)
        currentRemoteId = rid
        while (true) {
            when (client.jobStatus(rid)) {
                JobStatus.DONE -> break
                JobStatus.FAILED -> throw EngineHttpException(500, "The Flash engine reported the job failed. See the log.")
                JobStatus.CANCELLED -> throw IOException("cancelled")
                JobStatus.UNKNOWN -> throw EngineHttpException(500, "Unknown job status")
                JobStatus.RUNNING -> delay(500)
            }
        }
        checkCancel()
        val audio = client.trackAudio(rid, 0)
        val parts = runCatching { client.jobResult(rid) }.getOrNull()?.let { Multipart.parse(it.contentType, it.body) }.orEmpty()
        val replay = parts.firstOrNull { it.contentType.startsWith("application/json") }
            ?.let { runCatching { Json.parseToJsonElement(String(it.body)).jsonObject }.getOrNull() }
        val latent = parts.firstOrNull { it.name == "latent" }
        val took = System.currentTimeMillis() - started
        val plan = FlashEngine.str(replay, "plan")
        val locked = replayIn == null && FlashEngine.lockCaption(req, s)
        if (replayIn == null && plan.isNotBlank()) engine.note(FlashEngine.planNote(plan, locked))
        val extra = buildJsonObject {
            put("engine", io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC)
            FlashEngine.planValue(plan, "bpm")?.toDoubleOrNull()?.let { put("bpm", it.toInt()) }
            FlashEngine.planValue(plan, "keyscale")?.let { put("keyscale", it) }
            FlashEngine.planValue(plan, "duration")?.toDoubleOrNull()?.let { put("duration", it) }
            put("seed", seed)
            if (s.flashDit.isNotBlank()) put("flash_dit", s.flashDit)
            // 0 = the engine's default; ACE-Step's Tune steps don't apply here.
            put("steps", (body["steps"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0)
            if (replayIn == null) put("caption_locked", locked)
        }
        val track = saveTrack(req, body, null, Part(audio.contentType, "audio", audio.body), latent, job.backend, took, extra)
        replay?.let { runCatching { File(track.dir, FlashEngine.REPLAY_FILE).writeText(it.toString()) } }
        // semantic.json beside every Flash song: its 25 Hz codes, for Re-render (Hybrid)
        replay?.let { Hybrid.semanticJson(FlashEngine.str(it, "music_tokens")) }?.let { runCatching { File(track.dir, Hybrid.SEMANTIC_FILE).writeText(it) } }
        engine.note("Render ${job.id} done in ${took / 1000}s (Flash) | " + schedInfo())
        engine.stopCapture().let { log -> if (track.dir != currentDir || !File(track.dir, GENERATION_LOG).isFile) runCatching { File(track.dir, GENERATION_LOG).writeText(log) } }
        setState(id, GenState.Done(track, took))
        if (!io.github.uni404x64.synthkit404.SynthKitApp.instance.inForeground) {
            ResultNotifier.trackReady(context, track, took)
        }
    }

    val hybridModels: Hybrid.Models get() = Hybrid.Models(File(context.filesDir, "yue2"))

    /**
     * Flash with the hybrid renderer. Stage A: Flash writes the plan and the 25 Hz codes and
     * stops (render = false, patch 0014), or the codes come from a replay. The Flash engine is
     * then stopped so its memory is free, and Stage B renders the codes with YuE2.
     */
    private suspend fun runFlashHybrid(
        job: GenJob, client: MusicEngineClient, started: Long, req: CreateRequest, seed: Long,
        replayIn: JsonObject?, reusedFrom: String?,
    ) {
        val id = job.id
        val s = settings.value
        val models = hybridModels
        if (!models.ready) throw EngineHttpException(400, "The hybrid renderer needs ${models.missing().joinToString()}. Add them in Settings → Engine and models, or switch Renderer back to Native Flash in Tune.")
        var replay: JsonObject? = replayIn
        if (replayIn == null) {
            val body = JsonObject(FlashEngine.request(req, s, seed) + ("render" to JsonPrimitive(false)))
            engine.expectedCodes = FlashEngine.expectedCodes(req)
            FlashEngine.tagsAlreadySaid(req).takeIf { it.isNotEmpty() }?.let {
                engine.note("Flash caption: tags the description already says, not added again: ${it.joinToString(", ")}")
            }
            engine.note("Hybrid: Flash writes the plan and the 25 Hz codes only (no DiT, no decoder)")
            setState(id, GenState.Running(Hybrid.COMPOSING, null, started))
            engine.note("POST /synth (Flash, codes only) ${logJson(body)}")
            val rid = client.submitSynth(body)
            currentRemoteId = rid
            while (true) {
                when (client.jobStatus(rid)) {
                    JobStatus.DONE -> break
                    JobStatus.FAILED -> throw EngineHttpException(500, "The Flash engine reported the job failed. See the log.")
                    JobStatus.CANCELLED -> throw IOException("cancelled")
                    JobStatus.UNKNOWN -> throw EngineHttpException(500, "Unknown job status")
                    JobStatus.RUNNING -> delay(500)
                }
            }
            checkCancel()
            val res = client.jobResult(rid)
            val parts = Multipart.parse(res.contentType, res.body)
            replay = parts.firstOrNull { it.contentType.startsWith("application/json") }
                ?.let { runCatching { Json.parseToJsonElement(String(it.body)).jsonObject }.getOrNull() }
            currentRemoteId = null
        } else {
            engine.note(if (reusedFrom != null) "Hybrid: reusing the music codes of $reusedFrom" else "Hybrid: the codes of the saved replay (no Flash run)")
        }
        val tokens = FlashEngine.str(replay, "music_tokens")
        val semantic = Hybrid.semanticJson(tokens) ?: throw EngineHttpException(500, "Flash returned no music codes for the hybrid renderer")
        // Free Flash's memory before YuE2 loads: its process goes.
        setState(id, GenState.Running(Hybrid.UNLOADING, null, started))
        val before = Hybrid.memAvailableMb()
        engine.stop()
        delay(300)
        val after = Hybrid.memAvailableMb()
        engine.note("Hybrid: Flash engine stopped; MemAvailable ${before ?: "?"} MB before, ${after ?: "?"} MB after")
        val plan = FlashEngine.str(replay, "plan")
        val cleanReplay = replay?.let { JsonObject(it - "render") }
        val extra = buildJsonObject {
            put("engine", io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC)
            put("renderer", Hybrid.RENDERER_HYBRID)
            FlashEngine.planValue(plan, "bpm")?.toDoubleOrNull()?.let { put("bpm", it.toInt()) }
            FlashEngine.planValue(plan, "keyscale")?.let { put("keyscale", it) }
            put("seed", seed)
            put("hybrid_steps", s.hybridSteps)
            put("hybrid_guidance", s.hybridGuidance)
            models.main()?.let { put("hybrid_model", it.name) }
        }
        val (audio, secs) = renderHybrid(job, semantic, req.caption, req.lyrics, seed, started)
        val track = saveTrack(req, JsonObject(FlashEngine.request(req, s, seed) + ("renderer" to JsonPrimitive(Hybrid.RENDERER_HYBRID))), null, audio, null, job.backend,
            System.currentTimeMillis() - started, JsonObject(extra + ("duration" to JsonPrimitive(secs))))
        cleanReplay?.let { runCatching { File(track.dir, FlashEngine.REPLAY_FILE).writeText(it.toString()) } }
        runCatching { File(track.dir, Hybrid.SEMANTIC_FILE).writeText(semantic) }
        finishHybrid(job, track, started)
    }

    /** Re-render (Hybrid) of a saved Flash song: Stage B alone, from its semantic.json or replay. */
    private suspend fun runHybridRerender(job: GenJob, started: Long) {
        val src = File(job.hybridOf!!)
        val models = hybridModels
        if (!models.ready) throw EngineHttpException(400, "The hybrid renderer needs ${models.missing().joinToString()}. Add them in Settings → Engine and models.")
        val semantic = File(src, Hybrid.SEMANTIC_FILE).takeIf { it.isFile }?.readText()
            ?: runCatching { Json.parseToJsonElement(File(src, FlashEngine.REPLAY_FILE).readText()).jsonObject }.getOrNull()
                ?.let { Hybrid.semanticJson(FlashEngine.str(it, "music_tokens")) }
            ?: throw EngineHttpException(400, "This song has no saved music codes to re-render")
        engine.note("Re-render (Hybrid) of ${src.name}: Flash doesn't run")
        // Flash may still hold memory from the last song
        if (engine.state.value is EngineState.Ready) {
            val before = Hybrid.memAvailableMb()
            engine.stop()
            engine.note("Hybrid: Flash engine stopped; MemAvailable ${before ?: "?"} MB before, ${Hybrid.memAvailableMb() ?: "?"} MB after")
        }
        val s = settings.value
        val (audio, secs) = renderHybrid(job, semantic, job.request.caption, job.request.lyrics, job.request.seed, started)
        val from = readMeta(src) ?: JsonObject(emptyMap())
        val extra = buildJsonObject {
            put("engine", io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC)
            put("renderer", Hybrid.RENDERER_HYBRID)
            from["bpm"]?.let { put("bpm", it) }
            from["keyscale"]?.let { put("keyscale", it) }
            put("seed", job.request.seed)
            put("duration", secs)
            put("hybrid_steps", s.hybridSteps)
            put("hybrid_guidance", s.hybridGuidance)
            put("rerendered_from", src.name)
            hybridModels.main()?.let { put("hybrid_model", it.name) }
        }
        val request = runCatching { Json.parseToJsonElement(File(src, "request.json").readText()).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
        val track = saveTrack(job.request, request, null, audio, null, job.backend, System.currentTimeMillis() - started, extra)
        File(src, FlashEngine.REPLAY_FILE).takeIf { it.isFile }?.let { runCatching { it.copyTo(File(track.dir, FlashEngine.REPLAY_FILE), overwrite = true) } }
        runCatching { File(track.dir, Hybrid.SEMANTIC_FILE).writeText(semantic) }
        finishHybrid(job, track, started)
    }

    private fun finishHybrid(job: GenJob, track: Track, started: Long) {
        val took = System.currentTimeMillis() - started
        engine.note("Render ${job.id} done in ${took / 1000}s (hybrid) | " + schedInfo())
        engine.stopCapture().let { log -> if (track.dir != currentDir || !File(track.dir, GENERATION_LOG).isFile) runCatching { File(track.dir, GENERATION_LOG).writeText(log) } }
        setState(job.id, GenState.Done(track, took))
        if (!io.github.uni404x64.synthkit404.SynthKitApp.instance.inForeground) ResultNotifier.trackReady(context, track, took)
    }

    /**
     * Stage B: audio.cpp's YuE2 renders [semantic] (CoT off, the codes complete), then the
     * song gets the same -16 LUFS master as Flash songs. Returns a 16-bit WAV and its length.
     */
    private suspend fun renderHybrid(job: GenJob, semantic: String, caption: String, lyrics: String, seed: Long, started: Long): Pair<Part, Double> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val id = job.id
            val s = settings.value
            val work = File(context.cacheDir, "hybrid").apply { deleteRecursively(); mkdirs() }
            val semanticFile = File(work, Hybrid.SEMANTIC_FILE).apply { writeText(semantic) }
            val out = File(work, "render.wav")
            val bin = File(EngineEnv.nativeDir(context), "libaudiocpp_cli.so")
            if (!bin.isFile) throw EngineHttpException(500, "This build has no hybrid renderer (libaudiocpp_cli.so is missing)")
            val threads = s.threads.coerceIn(1, 16)
            val cmd = Hybrid.command(bin, hybridModels, semanticFile, out, caption, lyrics, seed, s.hybridSteps, s.hybridGuidance, threads)
            engine.note("Hybrid: YuE2 renders ${"%.1f".format(Hybrid.seconds(semantic.trim('[', ']')))} s of codes, ${s.hybridSteps} steps, guidance ${s.hybridGuidance}, $threads threads, " +
                (hybridModels.main()?.name ?: "?") + (hybridModels.vae()?.let { " + ${it.name}" } ?: " (single file)"))
            engine.note("Hybrid: " + cmd.drop(1).joinToString(" ") { a -> if (a.length > 160) a.take(60) + "…" else a })
            setState(id, GenState.Running(Hybrid.LOADING, null, started))
            val pb = ProcessBuilder(cmd).redirectErrorStream(true).directory(work)
            pb.environment()["LD_LIBRARY_PATH"] = EngineEnv.nativeDir(context).absolutePath
            val proc = pb.start()
            val tail = ArrayDeque<String>()
            val reader = Thread {
                runCatching {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        engine.note("[audio.cpp] $line")
                        synchronized(tail) { tail.addLast(line); while (tail.size > 12) tail.removeFirst() }
                        Hybrid.stageOf(line)?.let { st -> setState(id, GenState.Running(st, null, started)) }
                    }
                }
            }.apply { isDaemon = true; start() }
            while (proc.isAlive) {
                if (cancelRequested) { proc.destroy(); delay(1500); if (proc.isAlive) proc.destroyForcibly(); throw IOException("cancelled") }
                delay(300)
            }
            reader.join(2000)
            val code = proc.exitValue()
            if (code != 0 || !out.isFile) {
                val why = synchronized(tail) { tail.lastOrNull { it.contains("error", true) || it.contains("missing", true) || it.contains("fail", true) } ?: tail.lastOrNull() }
                throw EngineHttpException(500, "The hybrid renderer stopped (exit $code)" + (why?.let { ": ${it.take(300)}" } ?: ""))
            }
            setState(id, GenState.Running(Hybrid.SAVING, null, started))
            val pcm = io.github.uni404x64.synthkit404.audio.Wav.read(out).let { if (it.channels.size == 1) io.github.uni404x64.synthkit404.audio.Pcm(it.rate, listOf(it.channels[0], it.channels[0].copyOf())) else it }
            if (pcm.rate == io.github.uni404x64.synthkit404.audio.Master.RATE) {
                engine.note(io.github.uni404x64.synthkit404.audio.Master.song(pcm.channels.take(2)))
            } else {
                engine.note("Hybrid: ${pcm.rate} Hz output, kept as rendered (the master is for 48 kHz)")
            }
            val done = File(work, "track.wav")
            io.github.uni404x64.synthkit404.audio.Wav.write16(done, io.github.uni404x64.synthkit404.audio.Pcm(pcm.rate, pcm.channels.take(2)))
            val bytes = done.readBytes()
            work.deleteRecursively()
            Part("audio/wav", "audio", bytes) to pcm.seconds
        }

    /** The newest Library song with Flash music codes: its folder name and replay request. */
    private fun lastFlashReplay(): Pair<String, JsonObject>? =
        libraryDir.listFiles().orEmpty().filter { it.isDirectory && it != currentDir }
            .sortedByDescending { it.name.toLongOrNull() ?: 0L }
            .firstNotNullOfOrNull { d ->
                runCatching { Json.parseToJsonElement(File(d, FlashEngine.REPLAY_FILE).readText()).jsonObject }.getOrNull()
                    ?.takeIf { FlashEngine.str(it, "music_tokens").isNotBlank() }?.let { r ->
                        val title = runCatching { Json.parseToJsonElement(File(d, "meta.json").readText()).jsonObject }.getOrNull()
                            ?.let { FlashEngine.str(it, "song_title").ifBlank { FlashEngine.str(it, "title") } }.orEmpty()
                        "\"${title.ifBlank { d.name }}\"" to r
                    }
            }

    /** The entry of a render that starts now: meta.json says "running" until it ends. */
    private fun startEntry(job: GenJob, started: Long): File {
        val dir = File(libraryDir, started.toString()).apply { mkdirs() }
        val req = job.request
        val s = settings.value
        val title = req.title.trim().ifEmpty { req.caption.trim().ifEmpty { "Untitled" } }.take(80)
        val request = job.preset ?: job.flashReplay
            ?: if (job.engine == io.github.uni404x64.synthkit404.data.EngineSettings.ENGINE_ACEMUSIC) FlashEngine.request(req, s, req.seed)
            else req.toAceRequest(s.lmModel, s.ditModel)
        File(dir, "request.json").writeText(request.toString())
        writeMeta(dir, buildJsonObject {
            put(STATUS, STATUS_RUNNING)
            put("title", title)
            if (req.title.isNotBlank()) put("song_title", req.title.trim().take(80))
            put("created_at", started)
            put("backend", job.backend.id)
            put("engine", job.engine)
            put("seed", req.seed)
            put("ui_prompt", req.uiPrompt)
            put("ui_tags", JsonArray(req.uiTags.map { JsonPrimitive(it) }))
            put("task_type", req.taskType)
            job.flashDit?.let { put("flash_dit", it) }
        })
        return dir
    }

    /** A render that ended without a song: the entry stays, marked, with its log. */
    private fun endEntry(dir: File?, status: String, message: String, started: Long) {
        dir ?: return
        runCatching {
            if (dir.listFiles().orEmpty().any { it.name.startsWith("track.") }) return
            val meta = readMeta(dir) ?: JsonObject(emptyMap())
            if (meta[STATUS]?.jsonPrimitive?.contentOrNull != STATUS_RUNNING) return
            writeMeta(dir, JsonObject(meta + mapOf(
                STATUS to JsonPrimitive(status),
                ERROR to JsonPrimitive(message.take(500)),
                "took_ms" to JsonPrimitive(System.currentTimeMillis() - started),
            )))
        }
    }

    private fun readMeta(d: File): JsonObject? = File(d, "meta.json").takeIf { it.isFile }
        ?.let { runCatching { Json.parseToJsonElement(it.readText()).jsonObject }.getOrNull() }

    private fun writeMeta(d: File, meta: JsonObject) {
        val f = File(d, "meta.json")
        val tmp = File(d, "meta.json.tmp")
        tmp.writeText(meta.toString())
        if (!tmp.renameTo(f)) { f.writeText(meta.toString()); tmp.delete() }
    }

    private fun clock(ms: Long): String = (ms / 1000).let { "${it / 60}:${"%02d".format(it % 60)}" }

    private fun saveTrack(
        req: CreateRequest, ace: JsonObject, stage1: JsonObject?,
        audio: Part, latent: Part?, backend: Backend, tookMs: Long,
        extra: JsonObject? = null,
    ): Track {
        // Never a silent finish: an empty file is a failed render, not a song.
        if (audio.body.isEmpty()) throw IOException("The engine returned an empty audio file")
        val jobDir = currentDir
        val now = jobDir?.name?.toLongOrNull() ?: System.currentTimeMillis()
        val dir = (jobDir ?: File(libraryDir, now.toString())).apply { mkdirs() }
        val ext = if (audio.contentType.contains("wav")) "wav" else "mp3"
        val audioFile = File(dir, "track.$ext").apply { writeBytes(audio.body) }
        File(dir, "request.json").writeText(ace.toString())
        stage1?.let { File(dir, "stage1.json").writeText(it.toString()) }
        latent?.let { File(dir, "latent.vae").writeBytes(it.body) }
        val title = req.title.trim().ifEmpty { req.caption.trim().ifEmpty { "Untitled" } }.take(80)
        val bpm = stage1?.get("bpm")?.jsonPrimitive?.intOrNull ?: req.bpm
        val key = stage1?.get("keyscale")?.jsonPrimitive?.contentOrNull ?: req.keyScale
        // Source tasks take their length from the source, so read the file;
        // otherwise unset duration renders 30 s (pipeline-synth-ops.cpp:235).
        val secs = (if (req.usesSource) audioSeconds(audioFile) else null)
            ?: stage1?.get("duration")?.jsonPrimitive?.doubleOrNull
            ?: ace["duration"]?.jsonPrimitive?.doubleOrNull ?: audioSeconds(audioFile) ?: 30.0
        val meta = buildJsonObject {
            put("title", title)
            if (req.title.isNotBlank()) put("song_title", req.title.trim().take(80))
            put("created_at", now)
            put("took_ms", tookMs)
            put("backend", backend.id)
            put("seed", stage1?.get("seed") ?: JsonPrimitive(req.seed))
            put("duration", secs)
            put("bpm", bpm)
            put("keyscale", key)
            put("ui_prompt", req.uiPrompt)
            put("ui_tags", JsonArray(req.uiTags.map { JsonPrimitive(it) }))
            put("task_type", req.taskType)
            req.sourcePath?.takeIf { req.usesSource }?.let { put("source_name", File(it).name.substringAfter('-')) }
            if (req.adapter.isNotBlank()) put("adapter", req.adapter)
        }
        // Flash: values its plan settled (bpm, key, length) and the engine name.
        // Same request, same seed, same fingerprint, unless the engine behaved differently.
        val print = fingerprint(audio.body)
        engine.note("Fingerprint: $print" + (latent?.let { ", latent ${fingerprint(it.body)}" }.orEmpty()))
        val metaAll = JsonObject((if (extra != null) meta + extra else meta) + ("fingerprint" to JsonPrimitive(print)))
        File(dir, "meta.json").writeText(metaAll.toString())
        val bpmOut = extra?.get("bpm")?.jsonPrimitive?.intOrNull ?: bpm
        val keyOut = extra?.get("keyscale")?.jsonPrimitive?.contentOrNull ?: key
        val secsOut = extra?.get("duration")?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 } ?: secs
        return Track(dir, audioFile, title, now, secsOut, bpmOut, keyOut, tookMs, backend.id)
    }
}
