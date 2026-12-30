package io.github.uni404x64.synthkit404.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The verification list from Uni's BYOB upgrade spec, plus normalizer edge cases. */
class ByobTest {

    private val iterating = Workspace(
        prompt = "dusty rhodes, vinyl crackle",
        lyrics = "[Verse]\nold words",
        activeTags = listOf("lo-fi", "piano"),
        gen = GenSettings(duration = "60", bpm = "82", keyScale = "D minor", timeSignature = "4", vocalLanguage = "en",
            steps = "8", seed = "1234", guidance = "", lmCfg = "2.0"),
    )

    // 1. Include Settings OFF: no workspace block, no leftover markers.
    @Test fun promptOff_hasNoStateBlockOrMarkers() {
        val p = Byob.prompt(false, iterating)
        assertFalse(p.contains("CURRENT WORKSPACE STATE"))
        assertFalse(p.contains("SCHEMA_VALID_JSON_SNAPSHOT"))
        assertFalse(p.contains("<!--"))
        assertFalse(p.contains("dusty rhodes"))
        assertTrue(p.startsWith("ACE-Step 1.5 input. One json code block per track"))
        assertTrue(p.endsWith("The last five accept null = engine picks."))
        assertTrue(p.contains("\"bpm\": 30-300"))
        assertFalse(p.contains("ENGINE FIELDS"))
        // Tool description only: no persona, advice or output rules.
        for (w in listOf("You are", "NEVER", "MUST", "Output ONLY", "CRITICAL")) assertFalse(w, p.contains(w))
    }

    // 2. Include Settings ON: schema-valid JSON, real types, zero engine fields.
    @Test fun promptOn_hasTypedSnapshotWithoutEngineFields() {
        val p = Byob.prompt(true, iterating.copy(gen = iterating.gen.copy(bpm = "", keyScale = "")))
        assertTrue(p.contains("\n\nCurrent track:\n"))
        val json = p.substringAfter("Current track:\n")
        val o = Json.parseToJsonElement(json).jsonObject
        assertEquals(setOf("title", "tags", "prompt", "lyrics", "audio_duration", "bpm", "key_scale", "time_signature", "vocal_language"), o.keys)
        assertTrue(o["tags"] is JsonArray)
        assertEquals(60, o["audio_duration"]!!.jsonPrimitive.int)
        assertTrue(o["bpm"] is JsonNull)
        assertTrue(o["key_scale"] is JsonNull)
        assertEquals("4/4", o["time_signature"]!!.jsonPrimitive.content)
        assertEquals("en", o["vocal_language"]!!.jsonPrimitive.content)
        for (bad in listOf("seed", "steps", "inference_steps", "guidance_scale", "format", "backend", "threads", "(empty)", "\"auto\""))
            assertFalse("leaked $bad", json.contains(bad))
    }

    // 3a. Chatty LLM output around a fenced block.
    @Test fun chattyFencedOutput() {
        val raw = "Sure! Here's your song:\n```json\n{\"prompt\": \"tape-saturated drums\", \"tags\": [\"boom bap\"], \"bpm\": 90,}\n```\nEnjoy!"
        val r = Byob.apply(Byob.parse(raw), Workspace(), includeSettings = false)
        assertEquals("tape-saturated drums", r.workspace.prompt)
        assertEquals("90", r.workspace.gen.bpm)
        assertEquals(listOf("boom bap"), r.workspace.activeTags)
    }

    // 3b. Partial edit with Include Settings ON keeps BPM, key and tags.
    @Test fun partialEditKeepsEverythingElse() {
        val r = Byob.apply(Byob.parse("{\"lyrics\": \"[Verse]\\nnew line here\"}"), iterating, includeSettings = true)
        val w = r.workspace
        assertEquals("[Verse]\nnew line here", w.lyrics)
        assertEquals("82", w.gen.bpm)
        assertEquals("D minor", w.gen.keyScale)
        assertEquals("4", w.gen.timeSignature)
        assertEquals("en", w.gen.vocalLanguage)
        assertEquals(listOf("lo-fi", "piano"), w.activeTags)
        assertEquals(iterating.prompt, w.prompt)
        assertEquals(1, r.count)
    }

    // 3c. Blank-slate new song with Include Settings OFF: old BPM etc. clear to auto.
    @Test fun blankSlateClearsOmittedFields() {
        val r = Byob.apply(Byob.parse("{\"prompt\": \"surf rock, spring reverb guitar\", \"lyrics\": \"[Instrumental]\"}"),
            iterating, includeSettings = false)
        val g = r.workspace.gen
        assertEquals("", g.bpm)
        assertEquals("", g.keyScale)
        assertEquals("", g.timeSignature)
        assertEquals("", g.vocalLanguage)
        assertEquals(emptyList<String>(), r.workspace.activeTags)
        // Engine settings untouched.
        assertEquals("1234", g.seed)
        assertEquals("8", g.steps)
    }

    // 3d. Instrumental marker lands in the lyrics box.
    @Test fun instrumentalLyrics() {
        val r = Byob.apply(Byob.parse("{\"lyrics\": \"[Instrumental]\"}"), iterating, includeSettings = true)
        assertEquals("[Instrumental]", r.workspace.lyrics)
    }

    @Test fun explicitNullAndAutoClear() {
        val r = Byob.apply(Byob.parse("{\"bpm\": null, \"key_scale\": \"auto\", \"time_signature\": \"\", \"vocal_language\": \"unknown\"}"),
            iterating, includeSettings = true)
        val g = r.workspace.gen
        assertEquals("", g.bpm); assertEquals("", g.keyScale); assertEquals("", g.timeSignature); assertEquals("", g.vocalLanguage)
        val z = Byob.apply(Byob.parse("{\"bpm\": 0}"), iterating, true)
        assertEquals("", z.workspace.gen.bpm)
    }

    @Test fun aliasesAndNormalizing() {
        val raw = """
            Here you go
            {
              "Caption": "glassy pads, sidechained bass",
              "tags": "Synthwave, retro, synthwave",
              "duration": "300",
              "BPM": "128.4",
              "key": "f#m",
              "time_sig": "6/8",
              "language": "Japanese",
              // a comment the bot added
              "lyrics": "[Verse 1]
            neon rain",
            }
        """.trimIndent()
        val r = Byob.apply(Byob.parse(raw), Workspace(), includeSettings = true)
        val w = r.workspace
        assertEquals(listOf("synthwave", "retro"), w.activeTags)
        assertEquals("glassy pads, sidechained bass", w.prompt)
        assertEquals("240", w.gen.duration)
        assertEquals("128", w.gen.bpm)
        assertEquals("F# minor", w.gen.keyScale)
        assertEquals("6", w.gen.timeSignature)
        assertEquals("ja", w.gen.vocalLanguage)
        assertEquals("[Verse 1]\nneon rain", w.lyrics)
    }

    @Test fun tagsStrippedFromPrompt() {
        val r = Byob.apply(Byob.parse("{\"tags\": [\"trap\", \"808\"], \"prompt\": \"trap, rolling hi-hats, 808, dark pads\"}"),
            Workspace(), includeSettings = false)
        assertEquals("rolling hi-hats, dark pads", r.workspace.prompt)
    }

    @Test fun engineFieldsOnlyWhenNamed() {
        val w0 = iterating
        val untouched = Byob.apply(Byob.parse("{\"prompt\": \"x\"}"), w0, true).workspace.gen
        assertEquals(w0.gen.steps, untouched.steps); assertEquals(w0.gen.seed, untouched.seed)
        assertEquals(w0.gen.lmCfg, untouched.lmCfg); assertEquals(w0.gen.format, untouched.format)
        val set = Byob.apply(Byob.parse("{\"inference_steps\": 500, \"seed\": 42, \"lm_top_p\": 1.7, \"audio_format\": \"wav\"}"), w0, true).workspace.gen
        assertEquals("100", set.steps); assertEquals("42", set.seed); assertEquals("1", set.lmTopP); assertEquals("wav16", set.format)
    }

    @Test fun ditAutoFieldsClear() {
        val w0 = iterating.copy(gen = iterating.gen.copy(guidance = "7", shift = "1", lmTopK = "40"))
        val g = Byob.apply(Byob.parse("{\"inference_steps\": 0, \"guidance_scale\": 0, \"shift\": null, \"lm_top_k\": 0}"), w0, true).workspace.gen
        assertEquals("", g.steps); assertEquals("", g.guidance); assertEquals("", g.shift); assertEquals("", g.lmTopK)
    }

    @Test fun aiSuggestedCapEvictsOldestNonFavorite() {
        val old = (1..25).map { "old$it" }
        val ws = Workspace(tags = Workspace.DEFAULT_TAGS + (Byob.AI_SUGGESTED to old), favoriteTags = setOf("old1"))
        val w = Byob.withTags(ws, listOf("fresh1", "fresh2", "piano"))
        val sug = w.tags[Byob.AI_SUGGESTED]!!
        assertTrue("old1" in sug)            // favorite survives
        assertFalse("old2" in sug)           // oldest non-favorite evicted
        assertTrue("old3" in sug)           // 24 + 2 fresh = 26, so only one goes
        assertTrue("fresh1" in sug && "fresh2" in sug)
        assertFalse("piano" in sug)          // already in Instruments
        assertEquals(25, sug.count { it !in ws.favoriteTags })
    }

    @Test fun knownTagKeepsLibraryCasing() {
        val w = Byob.withTags(Workspace(), listOf("edm", "r&b"))
        assertEquals(listOf("EDM", "R&B"), w.activeTags)
        assertNull(w.tags[Byob.AI_SUGGESTED])
    }

    @Test fun garbageThrows() {
        assertTrue(runCatching { Byob.parse("lol no json here") }.isFailure)
        assertTrue(runCatching { Byob.parse("{\"prompt\": ") }.isFailure)
    }

    @Test fun normalizers() {
        assertEquals("A minor", Byob.normKey("am"))
        assertEquals("C major", Byob.normKey("c Major"))
        assertEquals("Bb minor", Byob.normKey("Bb Minor"))
        assertEquals("Eb major", Byob.normKey("E flat major"))
        assertEquals("D minor", Byob.normKey("D dorian"))
        assertEquals("B major", Byob.normKey("B"))
        assertEquals("G# minor", Byob.normKey("G♯ min"))
        assertEquals("4", Byob.normTimeSig("4/4"))
        assertEquals("3", Byob.normTimeSig("3 / 4"))
        assertEquals("4", Byob.normTimeSig("common time"))
        assertEquals("en", Byob.normLang("en-US"))
        assertEquals("", Byob.normLang("unknown"))
        assertEquals(90, Byob.parseDuration("1:30"))
        assertEquals(45, Byob.parseDuration("45s"))
        assertEquals("300", Byob.normBpm("999"))
    }

    @Test fun tagsAsMixedArray() {
        assertEquals(listOf("lo-fi", "jazz", "piano"),
            Byob.tagList(Json.parseToJsonElement("[\"Lo-Fi\", \"jazz, piano\", \"#jazz\"]")))
        assertEquals(listOf("a"), Byob.tagList(JsonPrimitive(" a ,, ")))
    }

    // BYOB report: every field is counted once and every bad value is named.
    @Test fun appliedAndRejectedAreExact() {
        val r = Byob.apply(Byob.parse("""{"prompt": "dub techno", "tags": ["dub"], "bpm": "fast", "key": "f# min",
            "seed": 404, "audio_format": "flac", "lm_top_p": "high", "audio_duration": 60, "duration": 90}"""),
            Workspace(), includeSettings = true)
        assertEquals(listOf("prompt", "tags", "audio_duration", "key_scale", "seed"), r.applied)
        assertEquals("F# minor", r.workspace.gen.keyScale)
        assertEquals(r.applied.size, r.count)
        assertEquals(setOf("title", "bpm", "audio_format", "lm_top_p"), r.rejected.map { it.first }.toSet())
    }

    @Test fun engineAppendixRidesOnlyWhenGiven() {
        val p = Byob.prompt(true, iterating, engine = "\n\nADVANCED ENGINE OVERRIDES test")
        assertTrue(p.contains("ADVANCED ENGINE OVERRIDES test"))
        assertTrue(p.endsWith("ADVANCED ENGINE OVERRIDES test"))
        assertTrue(p.indexOf("Current track:") < p.indexOf("ADVANCED ENGINE OVERRIDES"))
    }

    @Test fun songAndMetaKeysAreKnown() {
        for (k in listOf("prompt", "Key_Scale", "audio-duration", "lm_top_k")) assertTrue(k, Byob.normField(k) in Byob.SONG_KEYS)
        for (k in listOf("test_label", "engine", "notes")) assertTrue(k, Byob.normField(k) in Byob.META_KEYS)
        assertFalse(Byob.normField("warp_drive") in Byob.SONG_KEYS)
    }

    // Audit 2026-12-29 bugs.
    @Test fun blankSlateDropsOldLyricsAndDuration() {
        val r = Byob.apply(Byob.parse("{\"prompt\": \"new song\"}"), iterating, includeSettings = false)
        assertEquals("", r.workspace.lyrics)
        assertEquals("", r.workspace.gen.duration)
        val keep = Byob.apply(Byob.parse("{\"prompt\": \"new song\"}"), iterating, includeSettings = true)
        assertEquals(iterating.lyrics, keep.workspace.lyrics)
    }

    @Test fun titleNamesTheSongAndIsRequiredOnANewTrack() {
        val named = Byob.apply(Byob.parse("{\"title\": \"Neon  Drive\", \"prompt\": \"synthwave\"}"), iterating, includeSettings = false)
        assertEquals("Neon Drive", named.workspace.title)
        assertTrue("title" in named.applied)
        assertTrue(named.rejected.none { it.first == "title" })
        assertEquals("Neon Drive", named.workspace.toRequest().title)
        // Missing on a new track: still applied, reported, and the name goes back to the description.
        val missing = Byob.apply(Byob.parse("{\"prompt\": \"synthwave\"}"), named.workspace, includeSettings = false)
        assertEquals("", missing.workspace.title)
        assertEquals("synthwave", missing.workspace.prompt)
        assertTrue(missing.rejected.any { it.first == "title" })
        // An edit that leaves the title out keeps it, with nothing to report.
        val edit = Byob.apply(Byob.parse("{\"bpm\": 120}"), named.workspace, includeSettings = true)
        assertEquals("Neon Drive", edit.workspace.title)
        assertTrue(edit.rejected.isEmpty())
        assertTrue(Byob.prompt(true, named.workspace).contains("\"title\": \"Neon Drive\""))
        assertTrue(Byob.prompt(false, named.workspace).contains("\"title\": the song's name"))
    }

    @Test fun onlyTrainedMetersKeysAndLanguagesPass() {
        assertEquals("6", Byob.normTimeSig("6/8"))
        assertEquals("2", Byob.normTimeSig("cut time"))
        assertNull(Byob.normTimeSig("7/8"))
        assertNull(Byob.normTimeSig("12/8"))
        assertNull(Byob.normKey("C blues"))
        assertNull(Byob.normKey("H major"))
        assertEquals("yue", Byob.normLang("cantonese"))
        assertEquals("it", Byob.normLang("it"))
        assertNull(Byob.normLang("xx"))
        val r = Byob.apply(Byob.parse("{\"time_signature\": \"7/8\", \"key_scale\": \"C blues\", \"vocal_language\": \"qq\"}"), iterating, true)
        assertEquals(setOf("time_signature", "key_scale", "vocal_language"), r.rejected.map { it.first }.toSet())
        assertEquals(iterating.gen.timeSignature, r.workspace.gen.timeSignature)
    }

    @Test fun arrayPasteTakesTheFirstTrack() {
        assertEquals("a", Byob.parse("[{\"prompt\": \"a\"}, {\"prompt\": \"b\"}]")["prompt"]!!.jsonPrimitive.content)
        assertEquals("a", Byob.parse("here:\n```json\n[ {\"prompt\": \"a\"},\n{\"prompt\": \"b\"} ]\n```")["prompt"]!!.jsonPrimitive.content)
        assertEquals(listOf("{\"prompt\": \"a\"}", "{\"prompt\": \"b\"}"),
            Batch.splitBlocks("```json\n[{\"prompt\": \"a\"}, {\"prompt\": \"b\"}]\n```"))
    }

    @Test fun emptyCaptionIsInstrumentalOnlyWithoutVocals() {
        assertEquals("instrumental", Workspace(prompt = "", lyrics = "").toRequest().caption)
        assertEquals("instrumental", Workspace(prompt = "", lyrics = "[Instrumental]").toRequest().caption)
        assertEquals("", Workspace(prompt = "", lyrics = "[Verse]\nla la").toRequest().caption)
    }
}
