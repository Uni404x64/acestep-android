package io.github.uni404x64.synthkit404.engine

import io.github.uni404x64.synthkit404.data.CrashLog
import android.content.Context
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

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
    val steps: Int = 8,
    val format: String = "mp3", // mp3 | wav16
    val guidanceScale: Float = 0f, // 0 = model default
    val lmCfgScale: Float = 2.0f,
    val lmTemperature: Float = 0.85f,
    val lmTopP: Float = 0.9f,
    /** What the user typed and which tags were on, for Library "Reapply". */
    val uiPrompt: String = "",
    val uiTags: List<String> = emptyList(),
) {
    fun toAceRequest(lmModel: String, ditModel: String, lmMode: String = "generate"): JsonObject = buildJsonObject {
        put("caption", caption)
        put("lyrics", lyrics)
        if (durationSec > 0) put("duration", durationSec.toDouble())
        if (bpm > 0) put("bpm", bpm)
        if (keyScale.isNotBlank()) put("keyscale", keyScale)
        // ACE-Step wants beats per bar ("4"), not "4/4".
        if (timeSignature.isNotBlank()) put("timesignature", timeSignature.substringBefore('/').trim())
        if (vocalLanguage.isNotBlank()) put("vocal_language", vocalLanguage)
        put("seed", seed)
        put("inference_steps", steps)
        if (guidanceScale > 0f) put("guidance_scale", guidanceScale)
        put("lm_cfg_scale", lmCfgScale)
        put("lm_temperature", lmTemperature)
        put("lm_top_p", lmTopP)
        put("output_format", format)
        put("lm_mode", lmMode)
        if (lmModel.isNotBlank()) put("lm_model", lmModel)
        if (ditModel.isNotBlank()) put("synth_model", ditModel)
    }
}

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
    data object Cancelled : GenState
}

data class GenJob(val id: Long, val request: CreateRequest, val state: GenState, val backend: Backend)

/**
 * Single-worker, sequential render queue: never two renders at once.
 * One-shot flow: POST /lm (generate) -> feed its enriched request to
 * POST /synth -> save the track. Each finished track is a folder with the
 * audio, the request, and the Stage 1 LM output (Phase 3 re-renders from it).
 * State is persisted only by writing those files on completion.
 */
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

    init {
        worker = scope.launch {
            for (id in channel) runJob(id)
        }
    }

    fun submit(request: CreateRequest, backendOverride: Backend? = null): Long {
        val id = ids.incrementAndGet()
        val backend = backendOverride ?: settings.value.backend
        _jobs.update { it + GenJob(id, request, GenState.Queued, backend) }
        channel.trySend(id)
        return id
    }

    /** Retry a failed job, optionally on CPU (after a GPU driver crash or OOM). */
    fun retry(job: GenJob, onCpu: Boolean) {
        if (onCpu) settings.update { it.copy(backend = Backend.CPU) }
        submit(job.request, if (onCpu) Backend.CPU else null)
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
        list.filter { it.state is GenState.Queued || it.state is GenState.Running }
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
        val progressWatcher = scope.launch {
            engine.progress.collect { p ->
                if (p != null) {
                    val cur = _jobs.value.firstOrNull { it.id == id }?.state
                    if (cur is GenState.Running) setState(id, GenState.Running(p.stage, p.fraction, started))
                }
            }
        }
        try {
            if (job.backend != settings.value.backend) settings.update { it.copy(backend = job.backend) }
            setState(id, GenState.Running("Starting engine", null, started))
            val client = engine.ensureRunning()
            val s = settings.value
            val ace = job.request.toAceRequest(s.lmModel, s.ditModel)
            engine.expectedCodes = job.request.durationSec * 5 // 0 when duration is auto

            // Stage 1: LM composes metadata, lyrics and audio codes.
            setState(id, GenState.Running("Composing", null, started))
            val lmBytes = runRemote(client) { client.submitLm(ace) }.body
            val stage1 = AceStepNativeClient.parseLmResult(lmBytes).firstOrNull()
                ?: throw IOException("LM returned no result")
            checkCancel()

            // Stage 2: DiT + VAE render the audio from the enriched request.
            setState(id, GenState.Running("Synthesizing", null, started))
            val synth = runRemote(client) { client.submitSynth(stage1) }
            val parts = Multipart.parse(synth.contentType, synth.body)
            val audio = parts.firstOrNull { it.contentType.startsWith("audio/") }
                ?: throw IOException("Synth returned no audio")
            val latent = parts.firstOrNull { it.name == "latent" }

            val track = saveTrack(job.request, ace, stage1, audio, latent, job.backend, System.currentTimeMillis() - started)
            setState(id, GenState.Done(track, System.currentTimeMillis() - started))
        } catch (c: CancellationException) {
            setState(id, GenState.Cancelled)
            throw c
        } catch (t: Throwable) {
            if (cancelRequested) {
                setState(id, GenState.Cancelled)
            } else {
                val crashed = engine.state.value is EngineState.Crashed ||
                    (t is IOException && t !is EngineHttpException)
                val msg = when {
                    crashed -> "The engine stopped mid-render (likely out of memory or a GPU driver crash)."
                    else -> t.message ?: t.javaClass.simpleName
                }
                setState(id, GenState.Failed(msg, engine.tail(20), crashed))
            }
        } finally {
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
            val res = runRemote(client) { client.submitLm(request.toAceRequest(s.lmModel, s.ditModel, lmMode = "format")) }
            AceStepNativeClient.parseLmResult(res.body).firstOrNull() ?: throw IOException("LM returned no result")
        } finally {
            currentRemoteId = null
            engine.resetProgress()
            maybeReleaseService()
        }
    }

    /**
     * Keep the foreground service across back-to-back queued jobs: once it
     * stops, Android won't let a background app start it again.
     */
    private fun maybeReleaseService() {
        if (_jobs.value.none { it.state is GenState.Queued }) {
            EngineService.release(context, EngineService.Reason.RENDER)
        }
    }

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

    private fun saveTrack(
        req: CreateRequest, ace: JsonObject, stage1: JsonObject,
        audio: Part, latent: Part?, backend: Backend, tookMs: Long,
    ): Track {
        val now = System.currentTimeMillis()
        val dir = File(libraryDir, now.toString()).apply { mkdirs() }
        val ext = if (audio.contentType.contains("wav")) "wav" else "mp3"
        val audioFile = File(dir, "track.$ext").apply { writeBytes(audio.body) }
        File(dir, "request.json").writeText(ace.toString())
        File(dir, "stage1.json").writeText(stage1.toString())
        latent?.let { File(dir, "latent.vae").writeBytes(it.body) }
        val title = req.caption.trim().ifEmpty { "Untitled" }.take(80)
        val bpm = stage1["bpm"]?.jsonPrimitive?.intOrNull ?: req.bpm
        val key = stage1["keyscale"]?.jsonPrimitive?.contentOrNull ?: req.keyScale
        val secs = stage1["duration"]?.jsonPrimitive?.doubleOrNull ?: req.durationSec.toDouble()
        val meta = buildJsonObject {
            put("title", title)
            put("created_at", now)
            put("took_ms", tookMs)
            put("backend", backend.id)
            put("seed", stage1["seed"] ?: JsonPrimitive(req.seed))
            put("duration", secs)
            put("bpm", bpm)
            put("keyscale", key)
            put("ui_prompt", req.uiPrompt)
            put("ui_tags", JsonArray(req.uiTags.map { JsonPrimitive(it) }))
        }
        File(dir, "meta.json").writeText(meta.toString())
        return Track(dir, audioFile, title, now, secs, bpm, key, tookMs, backend.id)
    }
}
