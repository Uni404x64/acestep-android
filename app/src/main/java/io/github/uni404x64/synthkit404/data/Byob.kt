package io.github.uni404x64.synthkit404.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * BYOB (Bring Your Own Bot): a copyable prompt that teaches any chatbot the
 * parameters this app really sends to ace-server, and a forgiving parser for
 * the JSON it returns. Every documented field maps to an AceRequest field in
 * native/acestep.cpp/src/request.h; nothing else is offered.
 */
object Byob {

    private val REFERENCE = """
You are configuring an AI music generator called ACE-Step 1.5 (running on a phone). The user will describe the music they want. Reply with ONLY one JSON code block that sets the parameters below. No explanation before or after it.

PARAMETERS (all optional except prompt):
- prompt (string): the music description. Genre, style, instruments, vocals, mood, production, era. This is the main creative input, so be rich and specific.
- tags (array of strings, or one comma-separated string): short descriptors such as genre, instruments, mood, vocal type. They are added to the front of the prompt.
- lyrics (string): song lyrics with section markers on their own lines: [Verse], [Chorus], [Bridge], [Outro]. Use \n for line breaks. Use "[Instrumental]" for no vocals, or "" to let the model write lyrics.
- duration (number, 10-240): length in seconds. Use null to let the model choose.
- bpm (number, 40-240): tempo. Use null to let the model choose.
- key_scale (string): musical key, for example "A minor", "F# major". Use "" to let the model choose.
- time_signature (string): beats per bar: "2", "3", "4" or "6".
- vocal_language (string): language code of the vocals, for example "en", "es", "fr", "de", "ja", "zh", "ko", "pt", "ru".
- seed (number): -1 for random, or a fixed number to reproduce a result.
- inference_steps (number, 1-200): diffusion steps. Turbo models are tuned for 8.
- guidance_scale (number): diffusion guidance. Leave it out to use the model's own default.
- lm_cfg_scale (number, usually 1.5-3): how strictly the composer follows the prompt. Default 2.0.
- lm_temperature (number, 0.5-1.2): composer creativity. Default 0.85.
- lm_top_p (number, 0.7-1.0): composer sampling cutoff. Default 0.9.
- audio_format (string): "mp3" or "wav".

RULES:
1. Output ONLY a JSON code block. Nothing else.
2. Always include prompt, tags, lyrics and duration.
3. Leave out any other field you have no good reason to set.
4. The prompt is where the magic happens: make it vivid and specific.
""".trim()

    fun prompt(includeSettings: Boolean, ws: Workspace): String {
        if (!includeSettings) return REFERENCE + "\n\nThe user will now describe what they want:"
        val g = ws.gen
        val snapshot = buildJsonObject {
            put("prompt", ws.prompt.ifBlank { "(empty)" })
            putJsonArray("tags") { ws.activeTags.forEach { add(JsonPrimitive(it)) } }
            put("lyrics", ws.lyrics.ifBlank { "(empty)" })
            put("duration", g.duration.ifBlank { "auto" })
            put("bpm", g.bpm.ifBlank { "auto" })
            put("key_scale", g.keyScale)
            put("time_signature", g.timeSignature)
            put("vocal_language", g.vocalLanguage)
            put("seed", g.seed)
            put("inference_steps", g.steps)
            put("guidance_scale", g.guidance.ifBlank { "model default" })
            put("lm_cfg_scale", g.lmCfg)
            put("lm_temperature", g.lmTemperature)
            put("lm_top_p", g.lmTopP)
            put("audio_format", if (g.format.startsWith("wav")) "wav" else "mp3")
        }
        val pretty = Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), snapshot)
        return REFERENCE +
            "\n\nCURRENT SETTINGS (the user's starting point; keep what fits, change what the request needs):\n" +
            pretty + "\n\nThe user will now describe what they want:"
    }

    class Applied(val workspace: Workspace, val count: Int)

    /** Strip code fences and extra prose, then parse. Throws on bad JSON. */
    fun parse(raw: String): JsonObject {
        var s = raw.trim()
        s = s.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```\\s*$"), "").trim()
        // Tolerate chatty bots: keep the outermost {...}.
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        if (a >= 0 && b > a) s = s.substring(a, b + 1)
        return Json.parseToJsonElement(s).jsonObject
    }

    /** Map known fields onto the workspace; unknown keys are ignored. */
    fun apply(obj: JsonObject, ws: Workspace): Applied {
        var w = ws
        var g = ws.gen
        var n = 0
        fun str(vararg keys: String): String? {
            for (k in keys) {
                val v = obj[k] ?: continue
                if (v is JsonNull) return ""
                if (v is JsonPrimitive) return v.contentOrNull
            }
            return null
        }
        fun has(vararg keys: String) = keys.any { obj.containsKey(it) }
        fun numText(vararg keys: String): String? = str(*keys)?.trim()?.let { t ->
            if (t.isEmpty() || t.equals("null", true) || t.equals("auto", true)) "" else t.toDoubleOrNull()?.let { d ->
                if (d == Math.floor(d) && !t.contains('.')) d.toLong().toString() else t
            }
        }

        str("prompt", "caption")?.let { w = w.copy(prompt = it); n++ }
        if (has("lyrics")) { w = w.copy(lyrics = str("lyrics").orEmpty().replace("\\n", "\n")); n++ }
        if (has("tags")) {
            val t = obj["tags"]
            val list = when (t) {
                is JsonArray -> t.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                is JsonPrimitive -> t.contentOrNull.orEmpty().split(',')
                else -> emptyList()
            }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
            val known = w.tags.values.flatten().map { it.lowercase() }.toSet()
            val novel = list.filter { it !in known }
            var tags = w.tags
            if (novel.isNotEmpty()) {
                val existing = tags["AI Suggested"].orEmpty()
                tags = LinkedHashMap(tags).apply { put("AI Suggested", (existing + novel).distinct()) }
            }
            // Keep the casing the library uses (e.g. "EDM", "R&B").
            val canonical = w.tags.values.flatten().associateBy { it.lowercase() }
            w = w.copy(tags = tags, activeTags = list.map { canonical[it] ?: it })
            n++
        }
        numText("duration", "audio_duration")?.let { g = g.copy(duration = it); n++ }
        numText("bpm")?.let { g = g.copy(bpm = it); n++ }
        numText("seed")?.let { g = g.copy(seed = it.ifEmpty { "-1" }); n++ }
        numText("inference_steps", "steps")?.let { if (it.isNotEmpty()) { g = g.copy(steps = it); n++ } }
        numText("guidance_scale")?.let { g = g.copy(guidance = it); n++ }
        numText("lm_cfg_scale")?.let { if (it.isNotEmpty()) { g = g.copy(lmCfg = it); n++ } }
        numText("lm_temperature")?.let { if (it.isNotEmpty()) { g = g.copy(lmTemperature = it); n++ } }
        numText("lm_top_p")?.let { if (it.isNotEmpty()) { g = g.copy(lmTopP = it); n++ } }
        str("audio_format", "output_format")?.let {
            g = g.copy(format = if (it.lowercase().startsWith("wav")) "wav16" else "mp3"); n++
        }
        str("vocal_language")?.let { g = g.copy(vocalLanguage = if (it == "unknown") "" else it); n++ }
        str("key_scale", "keyscale")?.let { g = g.copy(keyScale = it); n++ }
        str("time_signature", "timesignature")?.let { g = g.copy(timeSignature = it.substringBefore('/').trim()); n++ }
        return Applied(w.copy(gen = g, mode = "text2music"), n)
    }
}
