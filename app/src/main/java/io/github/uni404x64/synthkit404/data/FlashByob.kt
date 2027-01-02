package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.FlashEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * BYOB for ACE Music Flash. Same copy-a-prompt / paste-the-JSON loop and the
 * same field parser as [Byob], with Flash's own prompt and its own checks.
 * ACE-Step 1.5 never goes through this file.
 *
 * Why Flash needs its own rules (388 plans on acemusic.cpp 53bc029, checked
 * against ACE Music's own code, 2026-12-31): Flash writes a plan first and
 * rewrites the caption in it. The rewrite kept the voice every time but
 * dropped the second instrument in 93% of plans and often swapped the genre,
 * however the caption was worded. So the app keeps the caption as written
 * (EngineSettings.flashLockCaption), which makes the bot's own wording what
 * the sound model reads, and the prompt below is about keeping that honest.
 */
object FlashByob {

    val SYSTEM_PROMPT = """
ACE Music Flash input. Answer with one json code block shaped like this (default: 1 track). Only output multiple blocks (up to 5) if I explicitly ask for a batch or multiple tracks.

{
  "title": "",
  "test_label": "",
  "sounds": [{"said": "", "english": "", "slot": ""}],
  "avoid": [],
  "vocal_language": "",
  "lyrics": ""
}

"title": the song's name, a few words; required on every new track
"test_label": name shown in the Batch list and the paste report

"sounds": what I asked to hear. The app writes Flash's description from it, so every word in it changes the song.
- One entry per thing: style, each voice, each instrument, and so on. Cover everything I named, tempo, key and length included
- "said": my words, copied exactly. "english": those same words in English, nothing added or explained. If I already wrote English, the two are identical. The one exception is an artist or song I name: say how it sounds in a few words, without the name
- "slot": one of style, voice, instrument, mood, production, change (what happens when: keep my whole phrase, with what plays), other (topic, tempo, key, length)
- No words of mine, no entry. Don't add what usually goes with a style. A short list is a right answer
- If I change my mind, only what I settled on goes in
- Only if I tell you to choose: add your own entries with "said": "your pick"
"avoid": sounds I don't want, as plain words. They never go in "sounds"

"vocal_language": code of the language the lyrics are in: en, zh, ja, ko, es, pt, fr, de, ru, it (30 in all). null = no singing
"lyrics": the words to sing, in the language I wrote to you in unless I name another. "" = instrumental (Flash doesn't write lyrics, so write them unless I want no singing)
- Each section starts with a tag on its own line: [Section] or [Section - short note, short note]. Notes say who sings, how full it is, or an instrument from "sounds"
- Use the sections this song needs, 2-8 lines each, one sung phrase per line. Write repeats out in full
- Everything outside [tags] is sung: no speaker names in front of a line, no directions in (parentheses), those are backing vocals
- If I give you lyrics, keep every word and line, and only add tags

Last, check my message for these four. Add each one it gives after "lyrics", and leave out the rest so Flash picks what fits:
"bpm": 30-300, if I give a tempo or say how fast or slow it is
"audio_duration": 15-240 seconds, if I ask for a length. About 10 sung lines fill a minute, so write enough lines for it
"key_scale": "<A-G, optional # or b> <major|minor>"
"time_signature": "2/4", "3/4", "4/4" or "6/8", if I name one or the style is built on it

New track: the whole shape above. Edit: changed fields only; "sounds" replaces the whole description, so keep the entries that stay.
""".trim()

    private const val TAGS_LINE = "\n\"tags\": extra words the app adds after the description. Send [] to clear them"

    /** The Flash half of [Byob.prompt]: tags are only explained while some are on. */
    fun systemPrompt(ws: Workspace, includeSettings: Boolean): String =
        SYSTEM_PROMPT + if (includeSettings && ws.activeTags.isNotEmpty()) TAGS_LINE else ""

    /** Keys only Flash's prompt teaches. They inform the report and never reach the engine. */
    val META_KEYS = setOf("sounds", "avoid")

    /** The 30 vocal languages Flash was trained on (its model card). */
    val LANG_CODES = setOf(
        "en", "zh", "ja", "ko", "es", "pt", "fr", "de", "ru", "it", "th", "vi", "id", "sv", "pl",
        "ms", "uk", "ro", "tl", "hu", "tr", "da", "cs", "hi", "nl", "sr", "af", "bg", "no", "el",
    )

    /** ACE-Step 1.5 generation fields: applying them here would only change the other engine's settings. */
    private val ACE_STEP_KEYS = setOf(
        "inferencesteps", "steps", "shift", "timestepshift", "lmtopk", "topk", "guidancescale", "guidance",
        "lmcfgscale", "lmcfg", "lmtemperature", "temperature", "lmtopp", "topp",
    )

    private val SLOTS = listOf("style", "voice", "instrument", "mood", "production", "change")
    /** Names bots use instead of the slots they were given, by how they start. Empty = not a sound. */
    private val SLOT_NAMES = listOf("style" to "style", "genre" to "style", "tempo" to "style", "voice" to "voice", "vocal" to "voice", "sing" to "voice",
        "instr" to "instrument", "mood" to "mood", "feel" to "mood", "prod" to "production", "mix" to "production", "change" to "change", "struct" to "change",
        "arrang" to "change", "ending" to "change", "intro" to "change", "other" to "", "topic" to "", "theme" to "", "subject" to "", "lyric" to "",
        "key" to "", "length" to "", "duration" to "", "time" to "", "language" to "", "title" to "")
    private val SAY_KEYS = setOf("english", "sound", "say")
    private val SAID_KEYS = setOf("said", "quote")
    private val BPM_PHRASE = Regex("""\b(at |around |about )?\d{2,3}\s*-?\s*bpm\b""", RegexOption.IGNORE_CASE)
    private val NEGATIVE = Regex("""^(no|not|without|never)\s.*""", RegexOption.IGNORE_CASE)
    private val KEY_ONLY = Regex("""^(in )?[A-G]([#b\u266D\u266F]| ?sharp| ?flat)?\s*(major|minor|maj|min)$""", RegexOption.IGNORE_CASE)
    private val NEGATIVE_START = Regex("""^(no|not|without|never)\s+""", RegexOption.IGNORE_CASE)
    private val METER_TEXT = Regex("""(?<!\d)[2346]/[48](?!\d)""")
    private val METER_ONLY = Regex("""^(in )?[2346]/[48]( time)?( signature)?$""", RegexOption.IGNORE_CASE)
    private val LENGTH_ONLY = Regex("""^(about |around |like )*(\d+(?:\.\d+)?|an?|one|two|three|four)\s*-?\s*(s|sec|secs|seconds?|m|min|mins|minutes?)( long)?$""", RegexOption.IGNORE_CASE)
    private val TOPIC = Regex("""^(it's |song )?(about|topic|theme|subject)\b.*""", RegexOption.IGNORE_CASE)
    private val NUMBER_ONLY = Regex("""^(about |around )?\d+(\.\d+)?\s*(bpm|s|sec|secs|seconds?|min|mins|minutes?)?$""", RegexOption.IGNORE_CASE)

    private val NOT_SOUNDS = listOf(NEGATIVE, KEY_ONLY, NUMBER_ONLY, METER_ONLY, LENGTH_ONLY)

    private val PROMPT_KEYS = setOf("prompt", "caption", "style", "description")
    private val LYRIC_KEYS = setOf("lyrics", "lyric")
    private val TITLE_KEYS = setOf("title", "songtitle", "songname")
    private val BPM_KEYS = setOf("bpm", "tempo")
    private val KEY_SCALE_KEYS = setOf("keyscale", "key", "scale", "musicalkey")
    private val METER_KEYS = setOf("timesignature", "timesig", "meter")
    private val LENGTH_KEYS = setOf("audioduration", "duration", "length", "durationsec", "durationseconds")
    private val LANG_KEYS = setOf("vocallanguage", "language", "lang", "vocallang")
    private val BPM_TEXT = Regex("""(?<!\d)(\d{2,3})\s*-?\s*bpm\b""", RegexOption.IGNORE_CASE)
    private val NEGATION = Regex("""\b(no|without)\s+([\p{L}-]+)""", RegexOption.IGNORE_CASE)
    private val LABEL = Regex("""^[ \t]*(man|woman|male|female|girl|guy|boy|both|duet|all|him|her|singer ?\d?|voice ?\d?)( voice| vocal)?:""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val VOCALS = Regex("""\b(vocals?|singing|singers?|voices?|lyrics|words)\b""", RegexOption.IGNORE_CASE)
    private val NO_SINGING = setOf("vocals", "vocal", "singing", "singer", "singers", "voice", "voices", "lyrics", "words")
    private val DIRECTION = Regex("""^\(\s*[^()]*\b(solo|instrumental|interlude|riff|breakdown)\b[^()]*\)$""", RegexOption.IGNORE_CASE)

    /** Above this many sung lines a minute the words get rushed or skipped: a fast rap ran at 23, sung plans at 7 to 12. */
    private const val MAX_LINES_PER_MINUTE = 24

    class Result(val song: Byob.Applied, val avoid: List<String>)

    /**
     * The description Flash reads, written by the app from the bot's
     * "sounds" list: style and voice, then instruments, then mood,
     * production and what changes. Entries the bot filed as "other", bare
     * numbers and keys are left out, and so is anything phrased as "no ...".
     * A list and not the bot's own prose, because bots asked for prose
     * embroider it, and every added word changes the song.
     */
    fun describe(sounds: JsonArray): String {
        val bySlot = SLOTS.associateWith { mutableListOf<String>() }
        val unfiled = mutableListOf<String>()
        sounds.forEach { el ->
            val o = el as? JsonObject
            val raw = (if (o == null) (el as? JsonPrimitive)?.contentOrNull else text(o, SAY_KEYS).ifEmpty { text(o, SAID_KEYS) })
                .orEmpty()
            if (NEGATIVE.matches(raw.trim())) return@forEach // "no drums, kick, snare" is one refusal
            val says = raw.replace(BPM_PHRASE, " ").split(',').map { it.replace(Regex("\\s+"), " ").trim(' ', '.', ';') }
                .filterNot { part -> part.isEmpty() || NOT_SOUNDS.any { it.matches(part) } }.joinToString(", ")
            if (says.isEmpty()) return@forEach
            val name = o?.let { text(it, setOf("slot", "type")) }.orEmpty()
            val list = bySlot[slot(name)] ?: run { if (name.equals("other", true) && !TOPIC.matches(says)) unfiled += says; return@forEach }
            if (bySlot.values.none { l -> l.any { it.equals(says, ignoreCase = true) } }) list += says
        }
        // No style at all: the bot most likely filed it under "other".
        if (bySlot.getValue("style").isEmpty()) bySlot.getValue("style") += unfiled.take(1)
        val first = (bySlot.getValue("style") + bySlot.getValue("voice") + bySlot.getValue("instrument")).joinToString(", ")
        return (listOf(first) + SLOTS.drop(3).map { bySlot.getValue(it).joinToString(", ") }).filter { it.isNotEmpty() }
            .joinToString(" ") { s -> s.replaceFirstChar { it.uppercase() } + "." }
    }

    /** The slot an entry belongs to: the first name in it we know, "" for what isn't a sound, style when it says nothing useful. */
    private fun slot(name: String): String = name.lowercase().split(Regex("[^a-z]+"))
        .firstNotNullOfOrNull { w -> SLOT_NAMES.firstOrNull { w.startsWith(it.first) }?.second } ?: "style"

    /** The language of lyrics whose alphabet gives it away, or null. Bots like to answer "en" whatever they wrote. */
    private fun languageOf(lyrics: String): String? {
        val sung = lyrics.lines().filterNot { it.trim().startsWith("[") }.joinToString("")
        val n = sung.filter { it.isLetter() }.groupingBy { Character.UnicodeScript.of(it.code) }.eachCount()
        val total = n.values.sum()
        fun share(vararg s: Character.UnicodeScript) = total > 0 && s.sumOf { n[it] ?: 0 } * 2 > total
        return when {
            share(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HAN) ->
                if (Character.UnicodeScript.HIRAGANA in n || Character.UnicodeScript.KATAKANA in n) "ja" else "zh"
            share(Character.UnicodeScript.HANGUL) -> "ko"
            share(Character.UnicodeScript.THAI) -> "th"
            share(Character.UnicodeScript.GREEK) -> "el"
            share(Character.UnicodeScript.DEVANAGARI) -> "hi"
            else -> null
        }
    }

    /** A whole new song, not an edit: it names itself and brings both its sound and its words. */
    fun isNewTrack(obj: JsonObject): Boolean {
        val keys = obj.keys.map(Byob::normField).toSet()
        return listOf(TITLE_KEYS, PROMPT_KEYS + "sounds", LYRIC_KEYS).all { want -> want.any { it in keys } }
    }

    /**
     * [Byob.apply] with Flash's rules in front:
     * - the description is written from "sounds" ([describe]); a block with
     *   a plain "prompt" still works;
     * - a whole new track always starts from a blank slate, so the last
     *   song's tags and settings can't leak into it when the bot leaves a
     *   field out (Include Settings is on by default);
     * - a tempo, key, meter or length the bot only listed fills its empty field;
     * - lyrics in an alphabet only one language uses set the vocal language;
     * - ACE-Step's own fields are reported instead of changing its settings.
     */
    fun apply(obj: JsonObject, ws: Workspace, includeSettings: Boolean): Result {
        val aceStep = obj.keys.filter { Byob.normField(it) in ACE_STEP_KEYS }
        val sounds = obj.entries.firstOrNull { Byob.normField(it.key) == "sounds" }?.value as? JsonArray
        var o = JsonObject(obj.filterKeys { k -> Byob.normField(k).let { it !in ACE_STEP_KEYS && it !in META_KEYS } })
        val entries = sounds.orEmpty().mapNotNull { it as? JsonObject }.map { text(it, SAY_KEYS).ifEmpty { text(it, SAID_KEYS) } }.flatMap { it.split(',') }.map { it.trim(' ', '.', ';') }
        val avoid = (obj.entries.firstOrNull { Byob.normField(it.key) == "avoid" }?.let { strings(it.value) }.orEmpty() +
            entries.filter { NEGATIVE.matches(it) }.map { it.replace(NEGATIVE_START, "") }).distinctBy { it.lowercase() }
        // What the bot only mentioned in passing, for the fields it forgot to set. Of two tempos the later one is the change of mind.
        fun fill(keys: Set<String>, field: String, value: String?) {
            if (value != null && text(o, keys).isEmpty()) o = JsonObject(o.filterKeys { Byob.normField(it) !in keys } + (field to JsonPrimitive(value)))
        }
        fill(BPM_KEYS, "bpm", (entries.mapNotNull { BPM_TEXT.find(it) }.lastOrNull() ?: BPM_TEXT.find(text(o, PROMPT_KEYS)))?.groupValues?.get(1))
        fill(KEY_SCALE_KEYS, "key_scale", entries.firstOrNull { KEY_ONLY.matches(it) }?.removePrefix("in "))
        fill(METER_KEYS, "time_signature", entries.firstNotNullOfOrNull { METER_TEXT.find(it) }?.value)
        fill(LENGTH_KEYS, "audio_duration", entries.firstOrNull { LENGTH_ONLY.matches(it) }?.let { LENGTH_ONLY.find(it)!!.groupValues }
            ?.let { g -> ((g[2].toDoubleOrNull() ?: (listOf("one", "two", "three", "four").indexOf(g[2].lowercase()).coerceAtLeast(0) + 1).toDouble()) * if (g[3].startsWith("m", true)) 60 else 1).toInt().toString() })
        if (sounds != null) {
            val words = describe(sounds).ifEmpty { if (FlashEngine.sungLines(text(o, LYRIC_KEYS)) > 0) FlashEngine.OPEN_VOCAL else FlashEngine.OPEN_INSTRUMENTAL }
            o = JsonObject(o.filterKeys { Byob.normField(it) !in PROMPT_KEYS } + ("prompt" to JsonPrimitive(words)))
        }
        languageOf(text(o, LYRIC_KEYS))?.takeIf { it != text(o, LANG_KEYS).lowercase() && !(it == "zh" && text(o, LANG_KEYS).lowercase() in setOf("ja", "yue")) }?.let { l ->
            o = JsonObject(o.filterKeys { Byob.normField(it) !in LANG_KEYS } + ("vocal_language" to JsonPrimitive(l)))
        }
        val r = Byob.apply(o, ws, includeSettings && !isNewTrack(o))
        var w = r.workspace
        var applied = r.applied
        var rejected = r.rejected + aceStep.map { it to "an ACE-Step 1.5 setting, Flash doesn't use it" }
        // Afrikaans is the one Flash language ACE-Step's planner doesn't have.
        if (text(o, LANG_KEYS).lowercase().let { it == "af" || it == "afrikaans" }) {
            w = w.copy(gen = w.gen.copy(vocalLanguage = "af"))
            applied = applied + "vocal_language"
            rejected = rejected.filterNot { it.first == "vocal_language" }
        }
        return Result(Byob.Applied(w, applied, rejected), avoid)
    }

    /**
     * What will probably make this song come out wrong, in plain words, for
     * the paste report and the Batch notes. Nothing here changes the song.
     */
    fun check(ws: Workspace, s: EngineSettings, avoid: List<String> = emptyList()): List<String> = buildList {
        val req = ws.toRequest()
        val caption = FlashEngine.caption(req)
        val sung = FlashEngine.sungLines(req.lyrics)
        if (s.flashReuseCodes) add("Reuse the last song's music is on (Create → Tune): this song's words won't be used until you turn it off")
        if (s.flashLmSeed >= 0) add("lm_seed is pinned to ${s.flashLmSeed}, so songs can come out alike. Set it to -1 for normal use")
        FlashEngine.problem(req)?.let { add(it) }
        FlashEngine.lyricTokens(FlashEngine.lyrics(req.lyrics)).let { n ->
            if (n > FlashEngine.LYRIC_TOKENS) add("The lyrics are about ${(n - FlashEngine.LYRIC_TOKENS) * 100 / n}% longer than Flash's sound model reads, so the end may come out mumbled")
        }
        if (sung > 0 && req.durationSec > 0 && sung * 60 > MAX_LINES_PER_MINUTE * req.durationSec) {
            add("$sung sung lines in ${req.durationSec} s is too many, so words get rushed or skipped. Use Auto length or about ${sung * 6} s")
        }
        if (sung > 0 && req.vocalLanguage.isBlank()) add("No vocal language set: Flash has to guess it from the lyrics")
        if (req.vocalLanguage.isNotBlank() && req.vocalLanguage !in LANG_CODES) add("Flash wasn't trained to sing in \"${req.vocalLanguage}\"")
        BPM_TEXT.find(caption)?.groupValues?.get(1)?.toIntOrNull()?.let { said ->
            if (req.bpm > 0 && req.bpm != said) add("The description says $said BPM but the tempo is set to ${req.bpm}")
        }
        NEGATION.find(caption)?.let { m ->
            if (m.groupValues[2].lowercase() !in setOf("vocals", "vocal", "singing", "voice", "voices")) {
                add("\"${m.value}\" in the description doesn't work reliably on Flash. Describe what's there instead")
            }
        }
        LABEL.find(req.lyrics)?.let { add("\"${it.value.trim()}\" will probably be sung. Say who sings in the [tag] line instead") }
        val (singing, rest) = avoid.partition { VOCALS.containsMatchIn(it) }
        if (singing.any { it.lowercase() in NO_SINGING } && sung > 0) add("You asked for no singing, but the lyrics have words in them")
        val unsaid = rest.filterNot { FlashEngine.saidAlready(caption.lowercase(), it.trim().lowercase()) }
        if (unsaid.isNotEmpty()) add("Flash has no way to be told \"no ${unsaid.joinToString(", ")}\", so it's a maybe. Naming what plays instead helps")
        val said = caption.lowercase()
        avoid.map { it.trim().lowercase() }.filter { it.isNotEmpty() && FlashEngine.saidAlready(said, it) }.forEach {
            add("You asked to avoid \"$it\", but it's in the description")
        }
        req.lyrics.lines().map { it.trim() }.firstOrNull { DIRECTION.matches(it) }?.let {
            add("$it will be sung. Put it in a [tag] line instead")
        }
    }

    private fun text(o: JsonObject, keys: Set<String>): String =
        (o.entries.firstOrNull { Byob.normField(it.key) in keys }?.value as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

    private fun strings(el: JsonElement): List<String> = when (el) {
        is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        is JsonPrimitive -> el.contentOrNull.orEmpty().split(',')
        else -> emptyList()
    }.map { it.trim().replace(Regex("^(no|without)\\s+", RegexOption.IGNORE_CASE), "") }.filter { it.isNotEmpty() }
}
