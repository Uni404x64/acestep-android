package io.github.uni404x64.synthkit404.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class JobStatus { RUNNING, DONE, FAILED, CANCELLED, UNKNOWN }

class JobResult(val contentType: String, val body: ByteArray)

/** One part of a multipart/mixed result: audio, a latent, or JSON. */
class Part(val contentType: String, val name: String?, val body: ByteArray)

class EngineHttpException(val code: Int, message: String) : IOException(message)

/**
 * Every generation call goes through this interface, so Phase 4 can add a
 * Custom / Remote server next to the local engine without touching the UI.
 */
interface MusicEngineClient {
    suspend fun health(): Boolean
    suspend fun props(): JsonObject
    /** POST /lm with one AceRequest. Returns the job id. */
    suspend fun submitLm(request: JsonObject): String
    /**
     * POST /synth with one AceRequest. With [source], sends multipart with the
     * source audio (cover / repaint / extend). Returns the job id.
     */
    suspend fun submitSynth(request: JsonObject, source: File? = null): String
    /** POST /understand: audio -> caption, lyrics, metadata (multipart JSON + latent result). */
    suspend fun submitUnderstand(audio: File, request: JsonObject): String
    suspend fun jobStatus(id: String): JobStatus
    suspend fun jobResult(id: String): JobResult
    suspend fun cancel(id: String)
    /** am-server (Flash): the finished audio of one track, GET /job?id=N&stream=T. Call only after DONE. */
    suspend fun trackAudio(id: String, track: Int = 0): JobResult
}

/**
 * acestep.cpp ace-server native API (docs/api-notes.md). Compute calls are
 * async: submit returns {"id"}, then poll GET /job and fetch with result=1.
 * Read and write timeouts are 0 (none): a long render must never be cut off
 * by the client.
 */
class AceStepNativeClient(baseUrl: String) : MusicEngineClient {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private suspend fun call(req: Request): Pair<String, ByteArray> = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    json.parseToJsonElement(String(bytes)).jsonObject["error"]?.jsonPrimitive?.content
                }.getOrNull() ?: String(bytes).take(200)
                throw EngineHttpException(resp.code, "HTTP ${resp.code}: $msg")
            }
            (resp.header("Content-Type") ?: "application/octet-stream") to bytes
        }
    }

    private fun get(path: String) = Request.Builder().url(base + path).get().build()
    private fun post(path: String, body: String) =
        Request.Builder().url(base + path).post(body.toRequestBody(jsonType)).build()

    override suspend fun health(): Boolean = runCatching {
        val (_, b) = call(get("/health"))
        String(b).contains("ok")
    }.getOrDefault(false)

    override suspend fun props(): JsonObject =
        json.parseToJsonElement(String(call(get("/props")).second)).jsonObject

    private fun idOf(bytes: ByteArray): String =
        json.parseToJsonElement(String(bytes)).jsonObject["id"]?.jsonPrimitive?.content
            ?: throw IOException("server returned no job id")

    override suspend fun submitLm(request: JsonObject): String =
        idOf(call(post("/lm", request.toString())).second)

    override suspend fun submitSynth(request: JsonObject, source: File?): String =
        if (source == null) {
            idOf(call(post("/synth", request.toString())).second)
        } else {
            idOf(call(multipart("/synth", request, source)).second)
        }

    override suspend fun submitUnderstand(audio: File, request: JsonObject): String =
        idOf(call(multipart("/understand", request, audio)).second)

    /** multipart/form-data: "request" JSON field + "audio" file (WAV or MP3, ace-server decodes both). */
    private fun multipart(path: String, request: JsonObject, audio: File): Request {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("request", request.toString())
            .addFormDataPart("audio", audio.name, audio.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        return Request.Builder().url(base + path).post(body).build()
    }

    override suspend fun jobStatus(id: String): JobStatus {
        val o = json.parseToJsonElement(String(call(get("/job?id=$id")).second)).jsonObject
        return when (o["status"]?.jsonPrimitive?.content) {
            "running" -> JobStatus.RUNNING
            "done" -> JobStatus.DONE
            "failed" -> JobStatus.FAILED
            "cancelled" -> JobStatus.CANCELLED
            else -> JobStatus.UNKNOWN
        }
    }

    override suspend fun jobResult(id: String): JobResult {
        val (type, body) = call(get("/job?id=$id&result=1"))
        return JobResult(type, body)
    }

    override suspend fun trackAudio(id: String, track: Int): JobResult {
        val (type, body) = call(get("/job?id=$id&stream=$track"))
        if (body.isEmpty()) throw IOException("The engine returned no audio")
        return JobResult(type, body)
    }

    override suspend fun cancel(id: String) {
        runCatching {
            call(Request.Builder().url("$base/job?id=$id&cancel=1").post(ByteArray(0).toRequestBody()).build())
        }
    }

    companion object {
        fun parseLmResult(bytes: ByteArray): List<JsonObject> =
            when (val el: JsonElement = Json.parseToJsonElement(String(bytes))) {
                is JsonArray -> el.map { it.jsonObject }
                is JsonObject -> listOf(el)
                else -> emptyList()
            }
    }
}

/**
 * Minimal multipart/mixed decoder for ace-server results. Works on bytes
 * (audio and latents are binary), splitting on "--boundary" lines.
 */
object Multipart {
    fun boundaryOf(contentType: String): String? =
        Regex("boundary=\"?([^\";]+)\"?").find(contentType)?.groupValues?.get(1)

    fun parse(contentType: String, body: ByteArray): List<Part> {
        val boundary = boundaryOf(contentType) ?: return listOf(Part(contentType, null, body))
        val delim = "--$boundary".toByteArray()
        val parts = mutableListOf<Part>()
        var pos = indexOf(body, delim, 0)
        while (pos >= 0) {
            var start = pos + delim.size
            // closing delimiter "--boundary--"
            if (start + 1 < body.size && body[start] == '-'.code.toByte() && body[start + 1] == '-'.code.toByte()) break
            if (start + 1 < body.size && body[start] == '\r'.code.toByte() && body[start + 1] == '\n'.code.toByte()) start += 2
            val next = indexOf(body, delim, start)
            if (next < 0) break
            // part = headers CRLF CRLF payload CRLF
            val headerEnd = indexOf(body, "\r\n\r\n".toByteArray(), start)
            if (headerEnd < 0 || headerEnd > next) { pos = next; continue }
            val headers = String(body, start, headerEnd - start)
            var payloadEnd = next
            if (payloadEnd - 2 >= headerEnd + 4 &&
                body[payloadEnd - 2] == '\r'.code.toByte() && body[payloadEnd - 1] == '\n'.code.toByte()
            ) payloadEnd -= 2
            val payload = body.copyOfRange(headerEnd + 4, payloadEnd)
            var type = "application/octet-stream"
            var name: String? = null
            headers.split("\r\n").forEach { line ->
                val l = line.lowercase()
                if (l.startsWith("content-type:")) type = line.substringAfter(':').trim()
                if (l.startsWith("content-disposition:")) {
                    name = Regex("name=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                }
            }
            parts += Part(type, name, payload)
            pos = next
        }
        return parts
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return from
        val first = needle[0]
        var i = from
        val last = hay.size - needle.size
        while (i <= last) {
            if (hay[i] == first) {
                var j = 1
                while (j < needle.size && hay[i + j] == needle[j]) j++
                if (j == needle.size) return i
            }
            i++
        }
        return -1
    }
}
