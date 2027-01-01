package io.github.uni404x64.synthkit404.models

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import io.github.uni404x64.synthkit404.models.AddModel.Failure
import io.github.uni404x64.synthkit404.models.AddModel.FailureException

/**
 * The network half of + Add model: Hugging Face's API for the repo and its
 * files, and a 64 KB probe of each GGUF's header (5 at a time) to learn
 * which engine slot it fills before anything is downloaded.
 */
object AddModelFetch {
    private const val PROBE_BYTES = 65_536L
    private const val MAX_PROBES = 120

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun fail(code: Int): Nothing = throw FailureException(
        when (code) {
            401, 404 -> Failure.NotFound
            403 -> Failure.Gated
            else -> Failure.Other("Hugging Face answered HTTP $code. Try again in a bit.")
        },
    )

    private fun <T> net(block: () -> T): T = try {
        block()
    } catch (e: FailureException) {
        throw e
    } catch (e: UnknownHostException) {
        throw FailureException(Failure.Offline)
    } catch (e: ConnectException) {
        throw FailureException(Failure.Offline)
    } catch (e: SocketTimeoutException) {
        throw FailureException(Failure.Offline)
    } catch (e: IOException) {
        throw FailureException(Failure.Other("The download link didn't answer: ${e.message ?: e.javaClass.simpleName}"))
    }

    private fun getText(url: String): String = net {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (!r.isSuccessful) fail(r.code)
            r.body?.string() ?: fail(r.code)
        }
    }

    /** First 64 KB of a GGUF: its architecture and the file's full size (Content-Range / Content-Length). */
    private fun probe(url: String): Pair<String?, Long> = net {
        val req = Request.Builder().url(url).header("Range", "bytes=0-${PROBE_BYTES - 1}").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) fail(r.code)
            val total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: r.body?.contentLength()?.takeIf { r.code == 200 && it > 0 } ?: 0L
            val arch = r.body?.byteStream()?.let { input ->
                // Only the header matters: stop at 64 KB even if the server ignored Range.
                val limited = object : java.io.FilterInputStream(input) {
                    var left = PROBE_BYTES
                    override fun read(): Int = if (left <= 0) -1 else super.read().also { if (it >= 0) left-- }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (left <= 0) return -1
                        val n = super.read(b, off, minOf(len.toLong(), left).toInt())
                        if (n > 0) left -= n
                        return n
                    }
                }
                runCatching { GgufInfo.architecture(limited) }.getOrNull()
            }
            arch to total
        }
    }

    /** [strict]: a pasted link that fails is an error, not a file to skip. */
    private suspend fun probeAll(urls: List<String>, strict: Boolean = false): Map<String, Pair<String?, Long>> = coroutineScope {
        val gate = Semaphore(5)
        urls.take(MAX_PROBES).map { u ->
            async(Dispatchers.IO) { u to gate.withPermit { runCatching { probe(u) }.getOrElse { e -> if (strict || (e is FailureException && e.failure == Failure.Offline)) throw e; null to 0L } } }
        }.awaitAll().toMap()
    }

    private fun nameOf(url: String) = URLDecoder.decode(url.substringBefore('?').substringBefore('#').substringAfterLast('/'), "UTF-8")

    /** Try the answer, then the other repos the paste names, when one has no usable GGUFs. */
    suspend fun resolveFirst(
        pastes: List<AddModel.Paste>, ramGb: Int, local: Map<String, Long>, localSlots: Set<AddModel.Slot>,
    ): Result<AddModel.Plan> {
        var first: Result<AddModel.Plan>? = null
        for (p in pastes) {
            val r = resolve(p, ramGb, local, localSlots)
            if (first == null) first = r
            if (r.isSuccess) return r
            val f = (r.exceptionOrNull() as? FailureException)?.failure
            if (f != Failure.NoGguf && f != Failure.WrongEngine) return first ?: r
        }
        return first ?: Result.failure(FailureException(Failure.NothingPasted))
    }

    /**
     * Turn a paste into a plan for this phone. [local] is name -> size of the
     * GGUFs in the model folder; [localSlots] the slots they fill.
     */
    suspend fun resolve(
        paste: AddModel.Paste,
        ramGb: Int,
        local: Map<String, Long>,
        localSlots: Set<AddModel.Slot>,
    ): Result<AddModel.Plan> = withContext(Dispatchers.IO) {
        runCatching {
            when (paste) {
                AddModel.Paste.Nothing -> throw FailureException(Failure.NothingPasted)
                is AddModel.Paste.Repo -> {
                    val info = AddModel.parseRepoInfo(getText("https://huggingface.co/api/models/${paste.repo}"))
                    if (info.gated) throw FailureException(Failure.Gated)
                    val tree = AddModel.parseTree(getText("https://huggingface.co/api/models/${paste.repo}/tree/main?recursive=true"))
                    // GGUFs, plus the official Hissyfilter release (a small safetensors file)
                    val ggufs = tree.filter { it.path.lowercase().endsWith(".gguf") || GgufInfo.isHissyName(it.path.substringAfterLast('/')) }
                    if (ggufs.isEmpty()) throw FailureException(Failure.NoGguf)
                    val cands = ggufs.map { AddModel.Candidate(it.path, it.size, it.sha256, AddModel.resolveUrl(paste.repo, it.path)) }
                    val probed = probeAll(cands.map { it.url })
                    AddModel.plan(
                        title = paste.repo, repo = paste.repo, candidates = cands,
                        arch = cands.associate { it.path to probed[it.url]?.first },
                        requestedQuant = paste.quant, explicit = false, ramGb = ramGb,
                        local = local, localSlots = localSlots,
                        license = info.license, licenseUrl = AddModel.licenseUrl(paste.repo, tree),
                    ).getOrThrow()
                }
                is AddModel.Paste.Files, is AddModel.Paste.File -> {
                    val urls = if (paste is AddModel.Paste.Files) paste.urls else listOf((paste as AddModel.Paste.File).url)
                    val repo = (paste as? AddModel.Paste.Files)?.repo
                    var license = "Unknown (direct link)"
                    var licenseUrl: String? = null
                    if (repo != null) {
                        val info = AddModel.parseRepoInfo(getText("https://huggingface.co/api/models/$repo"))
                        if (info.gated) throw FailureException(Failure.Gated)
                        license = info.license
                        licenseUrl = "https://huggingface.co/$repo"
                    }
                    val probed = probeAll(urls, strict = true)
                    val cands = urls.map { u -> AddModel.Candidate(nameOf(u), probed[u]?.second ?: 0L, null, u) }
                    val title = repo ?: cands.singleOrNull()?.name ?: "${cands.size} files"
                    AddModel.plan(
                        title = title, repo = repo, candidates = cands,
                        arch = cands.associate { c -> c.path to probed[c.url]?.first },
                        requestedQuant = null, explicit = true, ramGb = ramGb,
                        local = local, localSlots = localSlots, license = license, licenseUrl = licenseUrl,
                    ).getOrThrow()
                }
            }
        }
    }
}
