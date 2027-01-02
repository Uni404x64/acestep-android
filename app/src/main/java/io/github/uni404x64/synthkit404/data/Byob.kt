package io.github.uni404x64.synthkit404.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * BYOB (Bring Your Own Bot): a copyable system prompt that teaches any
 * chatbot how ACE-Step 1.5 reads its input, and a forgiving extractor and
 * applier for the JSON it sends back.
 *
 * Field formats were checked against native/acestep.cpp (metadata-fsm.h,
 * request.cpp), which is what ace-server feeds the 5Hz LM:
 * - timesignature is the beats-per-bar numerator only: "2" "3" "4" "6".
 * - keyscale is "<Note><accidental> <major|minor>", note upper case, mode
 *   lower case, e.g. "C# minor", "Bb major".
 * - vocal_language is a lower-case ISO code; "" and "unknown" both mean auto.
 * - bpm 30..300 and duration 10..600 are the LM's value ranges.
 * The chatbot is shown the friendlier "4/4" form; the applier converts it.
 */
object Byob {

    const val AI_SUGGESTED = "AI Suggested"
    const val AI_SUGGESTED_CAP = 25

    // Tool description only (Uni's 2026-12-29 spec, checked against the code). Raw string, so
    // the bot sees the literal text.
    private val SYSTEM_PROMPT = """
ACE-Step 1.5 input. One json code block (default: 1 track). Only output multiple blocks (up to 5) if I explicitly ask for a batch or multiple tracks.

"title": the song's name, a few words; required on every new track
"test_label": name shown in the Batch list and the paste report
"tags": [strings], put in front of prompt with ", "
"prompt": the sound
"lyrics": [Section] markers; "[Instrumental]" = no vocals; "" = the planner writes them
"audio_duration": 15-240 seconds
"bpm": 30-300
"key_scale": "<A-G, optional # or b> <major|minor>"
"time_signature": "2/4", "3/4", "4/4", "6/8"
"vocal_language": en, ja, ko, es, fr, de, zh, pt, ru (51 codes in all)

New track: all fields. Edit: changed fields only. The last five accept null = engine picks.
""".trim()

    private const val STATE_HEADER = "\n\nCurrent track:\n"

    /**
     * Small talk to send a bot before the prompt, so it writes as if mid-chat. In a blind read of 32
     * songs by a 4B model, the best lyrics came from a chat that had one silly exchange and then a
     * dare to make the song good. Nothing here names a sound, a mood or a song.
     */
    val WARM_UPS = listOf(
        "random question before we start: what's the dumbest thing you've ever heard of somebody setting on fire by accident?",
        "quick one first: what's the pettiest reason two neighbors ever ended up in court?",
        "before the real stuff: what's the worst excuse anybody ever gave for being late to work?",
        "okay weird one first: what's something completely normal that would be terrifying if it was twice as big?",
    )

    private const val FINAL_LINE = ""

    private val pretty = Json { prettyPrint = true }

    /** The text copied to the clipboard. */
    /**
     * The text copied to the clipboard. [engine] is the Advanced engine
     * appendix (EngineByob.appendix), present only while "Allow engine
     * overrides in BYOB" is on in Phone → Engine.
     */
    fun prompt(includeSettings: Boolean, ws: Workspace, engine: String? = null, flash: Boolean = false): String {
        val state = if (includeSettings) STATE_HEADER + pretty.encodeToString(JsonObject.serializer(), snapshot(ws)) else ""
        return (if (flash) FlashByob.systemPrompt(ws, includeSettings) else SYSTEM_PROMPT) + state + engine.orEmpty() + FINAL_LINE
    }

    /** Creative fields only, with real JSON types (null = auto). No engine fields. */
    fun snapshot(ws: Workspace): JsonObject {
        val g = ws.gen
        return buildJsonObject {
            put("title", ws.title)
            putJsonArray("tags") { ws.activeTags.forEach { add(JsonPrimitive(it)) } }
            put("prompt", ws.prompt)
            put("lyrics", ws.lyrics)
            put("audio_duration", g.duration.trim().toDoubleOrNull()?.toInt())
            put("bpm", g.bpm.trim().toDoubleOrNull()?.toInt()?.takeIf { it > 0 })
            put("key_scale", g.keyScale.trim().ifEmpty { null })
            put("time_signature", displayTimeSig(g.timeSignature))
            put("vocal_language", g.vocalLanguage.trim().lowercase().takeUnless { it.isEmpty() || it == "unknown" })
        }
    }

    /** ace-server's numerator form back to what a musician (or a bot) writes. */
    private fun displayTimeSig(ts: String): String? {
        val t = ts.trim()
        if (t.isEmpty()) return null
        if ('/' in t) return t
        return if (t == "6") "6/8" else "$t/4"
    }

    // ---------------------------------------------------------------- extract

    private val FENCE = Regex("```[ \\t]*(?:json5|json|JSON|javascript|js)?[ \\t]*\\r?\\n?([\\s\\S]*?)```")
    private val lenient = Json { isLenient = true; ignoreUnknownKeys = true }

    /**
     * Pull one JSON object out of whatever the bot pasted: a fenced block
     * anywhere, else first `{` to last `}`. Repairs the usual chatbot damage
     * (trailing commas, comments, raw newlines inside strings, curly quotes)
     * and throws only when nothing usable is left.
     */
    fun parse(raw: String): JsonObject {
        val cleaned = raw.replace("\uFEFF", "").replace("\u200B", "").replace('\u00A0', ' ')
        val fenced = FENCE.findAll(cleaned).map { it.groupValues[1] }.firstOrNull { '{' in it }
        var s = fenced ?: cleaned
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        require(a >= 0 && b > a) { "no JSON object found" }
        // An array of tracks ([{...}, {...}]): take it whole, then its first object.
        val arr = s.indexOf('[')
        val arrEnd = s.lastIndexOf(']')
        val isArray = arr in 0 until a && arrEnd > b && s.substring(arr + 1, a).isBlank()
        s = if (isArray) s.substring(arr, arrEnd + 1) else s.substring(a, b + 1)
        val repaired = repair(s)
        val el = runCatching { Json.parseToJsonElement(repaired) }
            .recoverCatching { lenient.parseToJsonElement(repaired) }
            .recoverCatching { Json.parseToJsonElement(repair(mendLyrics(s))) }
            .recoverCatching { Json.parseToJsonElement(repair(mendLyrics((fenced ?: cleaned).substring(a).trimEnd('`', ' ', '\r', '\n') + "\n}"))) }
            .getOrThrow()
        if (el is JsonArray) return el.firstOrNull { it is JsonObject }?.jsonObject ?: throw IllegalArgumentException("no JSON object found")
        return el.jsonObject
    }

    private val LYRICS_START = Regex("\"lyrics\"\\s*:\\s*\"")
    private val AFTER_LYRICS = Regex("^\\s*(,\\s*\"[a-z_]+\"\\s*:|\\}[\\s}]*$)")

    /**
     * Only for a block that doesn't parse: a bot that closes the lyrics after every
     * section, or quotes someone inside them. The string ends at the first quote with
     * another field or the end of the block behind it. Quotes before that are dropped
     * at a line's end and escaped elsewhere, and spare closing braces go.
     */
    internal fun mendLyrics(src: String): String {
        val from = (LYRICS_START.find(src) ?: return src).range.last + 1
        var end = from
        while (true) {
            end = src.indexOf('"', end)
            if (end < 0) return src
            if (src[end - 1] != '\\' && AFTER_LYRICS.containsMatchIn(src.substring(end + 1))) break
            end++
        }
        val body = src.substring(from, end)
            .replace(Regex("(?<!\\\\)\"(?=[ \\t,]*(\\r?\\n|$))"), "")
            .replace(Regex("(?<!\\\\)\""), "\\\\\"")
        val rest = src.substring(end + 1)
        return src.substring(0, from) + body + "\"" + if (rest.trim().all { it == '}' || it.isWhitespace() }) "}" else rest
    }

    /**
     * One pass that knows where string literals are: drops // and block
     * comments, drops a comma that only precedes } or ], and escapes raw
     * newlines and tabs inside strings (bots love multi-line lyrics).
     */
    internal fun repair(src: String): String {
        val s = src.replace('\u201C', '"').replace('\u201D', '"')
        val out = StringBuilder(s.length)
        var i = 0
        var inStr = false
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                when {
                    c == '\\' && i + 1 < s.length -> { out.append(c).append(s[i + 1]); i += 2; continue }
                    c == '"' -> inStr = false
                    c == '\n' -> { out.append("\\n"); i++; continue }
                    c == '\r' -> { i++; continue }
                    c == '\t' -> { out.append("\\t"); i++; continue }
                }
                out.append(c); i++; continue
            }
            when {
                c == '"' -> { inStr = true; out.append(c); i++ }
                c == '/' && i + 1 < s.length && s[i + 1] == '/' -> {
                    while (i < s.length && s[i] != '\n') i++
                }
                c == '/' && i + 1 < s.length && s[i + 1] == '*' -> {
                    val end = s.indexOf("*/", i + 2)
                    i = if (end < 0) s.length else end + 2
                }
                c == ',' -> {
                    var j = i + 1
                    while (j < s.length && s[j].isWhitespace()) j++
                    if (j < s.length && (s[j] == '}' || s[j] == ']')) i++ else { out.append(c); i++ }
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ apply

    /**
     * [applied] names every field the block set (one entry per field, so the
     * count is exact); [rejected] is field -> reason for values that couldn't
     * be used. Unknown keys are checked by the caller, which also knows the
     * engine keys.
     */
    class Applied(val workspace: Workspace, val applied: List<String>, val rejected: List<Pair<String, String>>) {
        val count: Int get() = applied.size
    }

    /** Every key normal BYOB reads, normalized (lower case, letters and digits only). */
    val SONG_KEYS: Set<String> = listOf(
        "title", "song_title", "song_name",
        "prompt", "caption", "style", "description", "lyrics", "lyric", "tags", "tag",
        "audio_duration", "duration", "length", "duration_sec", "duration_seconds", "bpm", "tempo",
        "key_scale", "key", "keyscale", "scale", "musical_key",
        "time_signature", "time_sig", "timesignature", "timesig", "meter",
        "vocal_language", "language", "lang", "vocal_lang",
        "inference_steps", "steps", "shift", "timestep_shift", "lm_top_k", "top_k", "guidance_scale", "guidance",
        "lm_cfg_scale", "lm_cfg", "seed", "audio_format", "output_format", "format",
        "lm_temperature", "temperature", "lm_top_p", "top_p",
    ).map { k -> k.lowercase().filter { it.isLetterOrDigit() } }.toSet()

    /** Labels and notes a bot adds around the fields: never reported as unknown. */
    val META_KEYS: Set<String> = setOf("testlabel", "label", "testname", "test", "name", "notes", "note",
        "comment", "comments", "explanation", "why", "reason", "engine")

    fun normField(k: String) = normKeyName(k)

    /** One key read from the bot's JSON: absent, explicit auto (null/""/"auto"), or a value. */
    private sealed interface Field {
        data object Absent : Field
        data object Auto : Field
        data class Value(val el: JsonElement, val text: String) : Field
    }

    private val AUTO_WORDS = setOf("", "auto", "null", "none", "default", "n/a")

    private fun normKeyName(k: String) = k.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Map the bot's JSON onto the workspace.
     *
     * - Explicit null / "" / "auto" on bpm, key, time signature or language
     *   clears that field to auto.
     * - [includeSettings] ON = iteration: omitted keys are left alone, so a
     *   lyrics-only patch keeps BPM, key and tags.
     * - OFF = blank slate: when the JSON carries a prompt, omitted bpm, key,
     *   time signature, language (and tags) are cleared so the last song's
     *   settings don't bleed into the new one.
     * - Engine fields change only when the JSON names them.
     */
    fun apply(obj: JsonObject, ws: Workspace, includeSettings: Boolean): Applied {
        val keys = obj.keys.associateBy(::normKeyName)
        fun field(vararg names: String): Field {
            for (n in names) {
                val k = keys[normKeyName(n)] ?: continue
                val el = obj[k] ?: continue
                if (el is JsonNull) return Field.Auto
                val text = if (el is JsonPrimitive) el.contentOrNull.orEmpty() else el.toString()
                return if (el is JsonPrimitive && text.trim().lowercase() in AUTO_WORDS) Field.Auto
                else Field.Value(el, text.trim())
            }
            return Field.Absent
        }
        fun rawString(f: Field.Value) = (f.el as? JsonPrimitive)?.contentOrNull ?: f.text

        var w = ws
        var g = ws.gen
        val applied = mutableListOf<String>()
        val rejected = mutableListOf<Pair<String, String>>()
        fun ok(name: String) { if (name !in applied) applied += name }
        fun bad(name: String, why: String) { rejected += name to why }

        // Creative fields --------------------------------------------------
        val promptF = field("prompt", "caption", "style", "description")
        val newPrompt: String? = when (promptF) {
            is Field.Value -> rawString(promptF).trim()
            Field.Auto -> ""
            Field.Absent -> null
        }
        if (newPrompt != null) ok("prompt")
        val blankSlate = !includeSettings && promptF !is Field.Absent

        // The song's name. Required on a new track: a block without one still applies,
        // the report says it's missing, and the song is named from its description.
        when (val f = field("title", "song_title", "song_name")) {
            is Field.Value -> { w = w.copy(title = unescape(rawString(f)).replace(Regex("\\s+"), " ").trim().take(80)); ok("title") }
            Field.Auto -> { w = w.copy(title = ""); ok("title") }
            Field.Absent -> when {
                blankSlate -> { w = w.copy(title = ""); bad("title", "missing, so the song is named from its description") }
                newPrompt != null && w.title.isBlank() -> bad("title", "missing, so the song is named from its description")
            }
        }

        when (val f = field("lyrics", "lyric")) {
            is Field.Value -> { w = w.copy(lyrics = unescape(rawString(f))); ok("lyrics") }
            // null or "" really means "let ACE-Step's LM write the lyrics".
            Field.Auto -> { w = w.copy(lyrics = ""); ok("lyrics") }
            // A new song on a blank slate doesn't inherit the last song's lyrics.
            Field.Absent -> if (blankSlate) w = w.copy(lyrics = "")
        }

        val incomingTags: List<String>? = when (val f = field("tags", "tag")) {
            is Field.Value -> tagList(f.el)
            Field.Auto -> emptyList()
            Field.Absent -> null
        }
        if (incomingTags != null) {
            w = withTags(w, incomingTags); ok("tags")
        } else if (blankSlate) {
            w = w.copy(activeTags = emptyList())
        }

        // Tags are prepended onto the prompt, so don't say them twice.
        val promptNow = newPrompt ?: if (incomingTags != null) w.prompt else null
        if (promptNow != null) w = w.copy(prompt = stripTagTokens(promptNow, w.activeTags))

        when (val f = field("audio_duration", "duration", "length", "duration_sec", "duration_seconds")) {
            is Field.Value -> parseDuration(f.text)?.let { g = g.copy(duration = it.coerceIn(15, 240).toString()); ok("audio_duration") }
                ?: bad("audio_duration", "\"${f.text.take(30)}\" isn't a length in seconds")
            Field.Auto -> { g = g.copy(duration = ""); ok("audio_duration") }
            Field.Absent -> if (blankSlate) g = g.copy(duration = "")
        }

        fun creative(names: Array<String>, current: String, norm: (String) -> String?, set: (String) -> Unit) {
            when (val f = field(*names)) {
                is Field.Value -> {
                    val v = norm(f.text)
                    if (v != null) { set(v); ok(names[0]) } else {
                        bad(names[0], "\"${f.text.take(30)}\" isn't a valid value")
                        if (blankSlate) set("")
                    }
                }
                Field.Auto -> { set(""); ok(names[0]) }
                Field.Absent -> if (blankSlate && current.isNotEmpty()) set("")
            }
        }
        creative(arrayOf("bpm", "tempo"), g.bpm, ::normBpm) { g = g.copy(bpm = it) }
        creative(arrayOf("key_scale", "key", "keyscale", "scale", "musical_key"), g.keyScale, ::normKey) {
            g = g.copy(keyScale = it)
        }
        creative(arrayOf("time_signature", "time_sig", "timesignature", "timesig", "meter"), g.timeSignature, ::normTimeSig) {
            g = g.copy(timeSignature = it)
        }
        creative(arrayOf("vocal_language", "language", "lang", "vocal_lang"), g.vocalLanguage, ::normLang) {
            g = g.copy(vocalLanguage = it)
        }

        // Engine overrides: only when the JSON names them -------------------
        // 0 / null / "auto" = let ace-server pick from the model (turbo 8, base/sft 50); it caps at 100.
        when (val f = field("inference_steps", "steps")) {
            is Field.Value -> f.text.toDoubleOrNull().also { if (it == null) bad("inference_steps", "\"${f.text.take(30)}\" isn't a number") }?.let {
                val v = it.toInt()
                g = g.copy(steps = if (v <= 0) "" else v.coerceAtMost(100).toString()); ok("inference_steps")
            }
            Field.Auto -> { g = g.copy(steps = ""); ok("inference_steps") }
            Field.Absent -> {}
        }
        when (val f = field("shift", "timestep_shift")) {
            is Field.Value -> f.text.toDoubleOrNull().also { if (it == null) bad("shift", "\"${f.text.take(30)}\" isn't a number") }?.let {
                g = g.copy(shift = if (it <= 0.0) "" else fmt(it.coerceAtMost(10.0))); ok("shift")
            }
            Field.Auto -> { g = g.copy(shift = ""); ok("shift") }
            Field.Absent -> {}
        }
        when (val f = field("lm_top_k", "top_k")) {
            is Field.Value -> f.text.toDoubleOrNull().also { if (it == null) bad("lm_top_k", "\"${f.text.take(30)}\" isn't a number") }?.let {
                val v = it.toInt()
                g = g.copy(lmTopK = if (v <= 0) "" else v.coerceAtMost(1000).toString()); ok("lm_top_k")
            }
            Field.Auto -> { g = g.copy(lmTopK = ""); ok("lm_top_k") }
            Field.Absent -> {}
        }
        when (val f = field("guidance_scale", "guidance")) {
            is Field.Value -> f.text.toDoubleOrNull().also { if (it == null) bad("guidance_scale", "\"${f.text.take(30)}\" isn't a number") }?.let {
                g = g.copy(guidance = if (it <= 0.0) "" else fmt(it.coerceAtMost(30.0))); ok("guidance_scale")
            }
            Field.Auto -> { g = g.copy(guidance = ""); ok("guidance_scale") }
            Field.Absent -> {}
        }
        (field("lm_cfg_scale", "lm_cfg") as? Field.Value)?.text?.let { t -> t.toDoubleOrNull() ?: run { bad("lm_cfg_scale", "\"${t.take(30)}\" isn't a number"); null } }?.let {
            g = g.copy(lmCfg = fmt(it.coerceIn(0.0, 10.0))); ok("lm_cfg_scale")
        }
        when (val f = field("seed")) {
            is Field.Value -> {
                if (f.text.equals("random", true)) { g = g.copy(seed = "-1"); ok("seed") }
                else f.text.toDoubleOrNull()?.let { g = g.copy(seed = it.toLong().coerceAtLeast(-1).toString()); ok("seed") }
                    ?: bad("seed", "\"${f.text.take(30)}\" isn't a number")
            }
            Field.Auto -> { g = g.copy(seed = "-1"); ok("seed") }
            Field.Absent -> {}
        }
        (field("audio_format", "output_format", "format") as? Field.Value)?.text?.lowercase()?.let { v ->
            if (v.startsWith("wav") || v.startsWith("mp3")) {
                g = g.copy(format = if (v.startsWith("wav")) "wav16" else "mp3"); ok("audio_format")
            } else bad("audio_format", "\"${v.take(20)}\" (wav or mp3)")
        }
        (field("lm_temperature", "temperature") as? Field.Value)?.text?.let { t -> t.toDoubleOrNull() ?: run { bad("lm_temperature", "\"${t.take(30)}\" isn't a number"); null } }?.let {
            g = g.copy(lmTemperature = fmt(it.coerceIn(0.0, 2.0))); ok("lm_temperature")
        }
        (field("lm_top_p", "top_p") as? Field.Value)?.text?.let { t -> t.toDoubleOrNull() ?: run { bad("lm_top_p", "\"${t.take(30)}\" isn't a number"); null } }?.let {
            g = g.copy(lmTopP = fmt(it.coerceIn(0.0, 1.0))); ok("lm_top_p")
        }

        return Applied(w.copy(gen = g), applied, rejected)
    }

    // ---------------------------------------------------------------- helpers

    /** Literal backslash-n left by double-escaping bots becomes a real newline. */
    private fun unescape(s: String) = s.replace("\\r\\n", "\n").replace("\\n", "\n")

    internal fun tagList(el: JsonElement): List<String> {
        val raw = when (el) {
            is JsonArray -> el.flatMap { e -> (e as? JsonPrimitive)?.contentOrNull?.split(',').orEmpty() }
            is JsonPrimitive -> el.contentOrNull.orEmpty().split(',')
            else -> emptyList()
        }
        val seen = HashSet<String>()
        return raw.map { it.trim().trim('#').trim().lowercase() }
            .filter { it.isNotEmpty() && seen.add(it) }
    }

    /**
     * Activate [incoming]; tags the library doesn't know go to AI Suggested,
     * capped at [AI_SUGGESTED_CAP] non-favorites (oldest non-active evicted
     * first, favorites never).
     */
    internal fun withTags(ws: Workspace, incoming: List<String>): Workspace {
        val canonical = HashMap<String, String>()
        ws.tags.values.flatten().forEach { canonical.putIfAbsent(it.lowercase(), it) }
        val active = incoming.map { canonical[it] ?: it }
        val novel = active.filter { it.lowercase() !in canonical }
        var tags = ws.tags
        if (novel.isNotEmpty()) {
            val merged = capSuggested(tags[AI_SUGGESTED].orEmpty() + novel, ws.favoriteTags, active.toSet())
            tags = LinkedHashMap(tags).apply { put(AI_SUGGESTED, merged) }
        }
        return ws.copy(tags = tags, activeTags = active)
    }

    internal fun capSuggested(list: List<String>, favorites: Set<String>, active: Set<String>): List<String> {
        val out = list.distinctBy { it.lowercase() }.toMutableList()
        while (out.count { it !in favorites } > AI_SUGGESTED_CAP) {
            val victim = out.indexOfFirst { it !in favorites && it !in active }
            if (victim < 0) break
            out.removeAt(victim)
        }
        return out
    }

    /** Drop comma-separated prompt tokens that exactly repeat an active tag. */
    internal fun stripTagTokens(prompt: String, tags: List<String>): String {
        if (tags.isEmpty() || prompt.isBlank()) return prompt
        val set = tags.map { it.trim().lowercase() }.toSet()
        val parts = prompt.split(',')
        val kept = parts.filter { it.trim().lowercase() !in set }
        return if (kept.size == parts.size) prompt
        else kept.joinToString(",").trim().trimStart(',').trim()
    }

    private fun fmt(d: Double): String =
        if (d == Math.floor(d) && d < 1e9) d.toLong().toString()
        else "%.3f".format(java.util.Locale.US, d).trimEnd('0').trimEnd('.')

    /** 60, 60.0, "60", "60s", "90 sec", "1:30" -> seconds. */
    internal fun parseDuration(t: String): Int? {
        val s = t.trim().lowercase()
        Regex("^(\\d+):(\\d{1,2})$").find(s)?.let { m ->
            return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        }
        val num = Regex("^(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|secs|seconds?)?$").find(s)?.groupValues?.get(1) ?: return null
        return Math.round(num.toDouble()).toInt()
    }

    /** 0 = auto; otherwise clamped to the LM's 30..300 range. */
    internal fun normBpm(t: String): String? {
        val d = t.trim().lowercase().removeSuffix("bpm").trim().toDoubleOrNull() ?: return null
        val v = Math.round(d).toInt()
        return if (v <= 0) "" else v.coerceIn(30, 300).toString()
    }

    private val MINOR_MODES = setOf("minor", "min", "m", "aeolian", "dorian", "phrygian", "locrian", "moll")
    private val MAJOR_MODES = setOf("major", "maj", "ionian", "lydian", "mixolydian", "dur")
    private val KEY_RX = Regex("^([A-Ga-g])\\s*(sharp|flat|#|b|♯|♭)?\\s*-?\\s*(.*)$", RegexOption.IGNORE_CASE)

    /** "am", "F#m", "c Major", "Bb Minor", "E flat major", "D dorian" -> ace-server's "A minor" form. */
    internal fun normKey(t: String): String? {
        val s = t.trim().removePrefix("key of ").removePrefix("Key of ").trim()
        if (s.isEmpty()) return null
        val m = KEY_RX.find(s) ?: return null
        val note = m.groupValues[1].uppercase()
        val accRaw = m.groupValues[2]
        val rest = m.groupValues[3].trim()
        // "B" + "b" could be a flat; "Bm" never reaches here as accidental.
        val acc = when (accRaw.lowercase()) {
            "#", "♯", "sharp" -> "#"
            "b", "♭", "flat" -> "b"
            else -> ""
        }
        val r = rest.lowercase()
        val mode = when {
            rest.isEmpty() -> "major"
            rest == "M" -> "major"
            r in MINOR_MODES || r.startsWith("min") -> "minor"
            r in MAJOR_MODES || r.startsWith("maj") -> "major"
            // The engine knows major and minor only; anything else is rejected, not passed on.
            else -> return null
        }
        return "$note$acc $mode"
    }

    /** "4/4" -> "4", "6/8" -> "6", "3" -> "3", "common time" -> "4". */
    internal fun normTimeSig(t: String): String? {
        val s = t.trim().lowercase()
        if (s.startsWith("common") || s == "c") return "4"
        if (s.startsWith("cut")) return "2"
        val num = Regex("^(\\d{1,2})\\s*(?:/\\s*\\d{1,2})?$").find(s)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        // The planner only knows 2, 3, 4 and 6 beats per bar (metadata-fsm.h).
        return num.takeIf { it in TIME_SIGS }?.toString()
    }

    private val TIME_SIGS = setOf(2, 3, 4, 6)

    /** The 51 language codes the engine's planner knows (metadata-fsm.h), without "unknown". */
    val LANG_CODES: Set<String> = setOf(
        "ar", "az", "bg", "bn", "ca", "cs", "da", "de", "el", "en", "es", "fa", "fi",
        "fr", "he", "hi", "hr", "ht", "hu", "id", "is", "it", "ja", "ko", "la", "lt",
        "ms", "ne", "nl", "no", "pa", "pl", "pt", "ro", "ru", "sa", "sk", "sr", "sv",
        "sw", "ta", "te", "th", "tl", "tr", "uk", "ur", "vi", "yue", "zh",
    )

    private val LANG_NAMES = mapOf(
        "english" to "en", "japanese" to "ja", "korean" to "ko", "spanish" to "es", "french" to "fr",
        "german" to "de", "chinese" to "zh", "mandarin" to "zh", "cantonese" to "yue", "portuguese" to "pt",
        "russian" to "ru", "italian" to "it", "dutch" to "nl", "arabic" to "ar", "hindi" to "hi",
        "turkish" to "tr", "polish" to "pl", "swedish" to "sv", "vietnamese" to "vi", "thai" to "th",
        "indonesian" to "id", "ukrainian" to "uk", "greek" to "el", "hebrew" to "he", "latin" to "la",
        "instrumental" to "",
    )

    /** "EN", "en-US", "English" -> "en"; "unknown" -> "" (auto). */
    internal fun normLang(t: String): String? {
        val s = t.trim().lowercase()
        if (s == "unknown") return ""
        LANG_NAMES[s]?.let { return it }
        val code = s.substringBefore('-').substringBefore('_')
        return code.takeIf { it in LANG_CODES }
    }
}
