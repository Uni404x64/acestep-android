package io.github.uni404x64.synthkit404.models

import io.github.uni404x64.synthkit404.data.CrashLog
import android.content.Context
import io.github.uni404x64.synthkit404.engine.EngineService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val done: Long, val total: Long, val bytesPerSec: Long) : DownloadState {
        val fraction: Float get() = if (total > 0) done.toFloat() / total else 0f
        val etaSec: Long get() = if (bytesPerSec > 0) (total - done) / bytesPerSec else -1
    }
    data object Verifying : DownloadState
    data class Paused(val done: Long, val total: Long) : DownloadState
    data class Failed(val message: String) : DownloadState
    data object Done : DownloadState
}

data class DownloaderState(
    val files: Map<String, DownloadState> = emptyMap(),
    val running: Boolean = false,
    val error: String? = null,
)

/**
 * Resumable, sequential Hugging Face downloader. Writes <name>.part next to
 * the final file, resumes with an HTTP Range request, checks free space before
 * starting, and verifies SHA-256 against the Hub's LFS hash before renaming.
 * Pause keeps the .part file; Resume picks up where it stopped.
 */
class ModelDownloader(private val context: Context, private val store: ModelStore) {
    /** Called on the IO thread when a file finished and landed in the model folder. */
    @Volatile var onFileReady: ((String) -> Unit)? = null


    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.coroutineHandler)
    private val _state = MutableStateFlow(DownloaderState())
    val state: StateFlow<DownloaderState> = _state.asStateFlow()
    private var job: Job? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Bytes still to fetch for these files (counts partial downloads). */
    fun remainingBytes(files: List<RemoteFile>): Long = files.sumOf { f ->
        if (store.has(f.name)) 0L else f.size - partFile(f.name).length().coerceAtMost(f.size)
    }

    fun start(files: List<RemoteFile>) {
        if (job?.isActive == true) return
        val todo = files.filter { !store.has(it.name) }
        if (todo.isEmpty()) return
        if (!store.dirUsable()) {
            _state.update { it.copy(error = "The model folder can't be written. Check storage access in Models.") }
            return
        }
        val need = remainingBytes(todo)
        val free = store.freeBytes()
        val margin = 256L * 1024 * 1024
        if (need + margin > free) {
            _state.update {
                it.copy(error = "Not enough space: need ${gb(need + margin)}, ${gb(free)} free.")
            }
            return
        }
        _state.update { s ->
            s.copy(running = true, error = null,
                files = s.files + todo.associate { it.name to DownloadState.Queued })
        }
        EngineService.acquire(context, EngineService.Reason.DOWNLOAD)
        job = scope.launch {
            try {
                for (f in todo) {
                    ensureActive()
                    download(f)
                }
            } finally {
                _state.update { it.copy(running = false) }
                EngineService.release(context, EngineService.Reason.DOWNLOAD)
            }
        }
    }

    fun pause() {
        job?.cancel()
        _state.update { s ->
            s.copy(running = false, files = s.files.mapValues { (name, st) ->
                when (st) {
                    is DownloadState.Running -> DownloadState.Paused(st.done, st.total)
                    DownloadState.Queued -> DownloadState.Paused(partFile(name).length(), 0)
                    else -> st
                }
            })
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    /** A file (or its .part) was deleted: drop its progress row. */
    fun forget(name: String) = _state.update { it.copy(files = it.files - name.removeSuffix(".part")) }

    private fun setFile(name: String, st: DownloadState) =
        _state.update { it.copy(files = it.files + (name to st)) }

    private suspend fun download(f: RemoteFile) {
        val part = partFile(f.name)
        val target = File(store.dir(), f.name)
        try {
            var have = if (part.exists()) part.length() else 0L
            if (f.size > 0 && have > f.size) { part.delete(); have = 0 }
            if (f.size == 0L || have < f.size) {
                val req = Request.Builder().url(ModelCatalog.downloadUrl(f.name))
                    .apply { if (have > 0) header("Range", "bytes=$have-") }
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.code == 416) return@use // already complete
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    // Server ignored Range: start over.
                    if (have > 0 && resp.code != 206) { have = 0 }
                    val body = resp.body ?: error("empty body")
                    val total = if (f.size > 0) f.size else have + body.contentLength()
                    RandomAccessFile(part, "rw").use { raf ->
                        raf.setLength(have)
                        raf.seek(have)
                        val buf = ByteArray(1 shl 16)
                        var done = have
                        var windowStart = System.nanoTime()
                        var windowBytes = 0L
                        var speed = 0L
                        body.byteStream().use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                raf.write(buf, 0, n)
                                done += n
                                windowBytes += n
                                val now = System.nanoTime()
                                if (now - windowStart > 500_000_000L) {
                                    speed = windowBytes * 1_000_000_000L / (now - windowStart)
                                    windowStart = now
                                    windowBytes = 0
                                    setFile(f.name, DownloadState.Running(done, total, speed))
                                }
                            }
                        }
                        setFile(f.name, DownloadState.Running(done, total, speed))
                    }
                }
            }
            if (f.size > 0 && part.length() != f.size) error("size mismatch (${part.length()} of ${f.size})")
            setFile(f.name, DownloadState.Verifying)
            f.sha256?.let { expected ->
                val actual = sha256(part)
                if (!actual.equals(expected, ignoreCase = true)) {
                    part.delete()
                    error("SHA-256 mismatch, file deleted. Try again.")
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) error("could not rename the finished file")
            setFile(f.name, DownloadState.Done)
            runCatching { onFileReady?.invoke(f.name) }
        } catch (c: kotlinx.coroutines.CancellationException) {
            setFile(f.name, DownloadState.Paused(part.length(), f.size))
            throw c
        } catch (t: Throwable) {
            setFile(f.name, DownloadState.Failed(t.message ?: t.javaClass.simpleName))
        }
    }

    private fun partFile(name: String) = File(store.dir(), "$name.part")

    companion object {
        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun gb(bytes: Long) = "%.2f GB".format(bytes / 1_073_741_824.0)
    }
}
