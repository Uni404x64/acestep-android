package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.CreateRequest
import io.github.uni404x64.synthkit404.engine.FlashEngine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FlashByobTest {
    private val flash = EngineSettings(engineType = EngineSettings.ENGINE_ACEMUSIC)

    /** The last song, as it sits in the workspace when the next block is pasted. */
    private val last = Workspace(title = "Old", prompt = "old words", lyrics = "[Verse]\nold", activeTags = listOf("trap", "808"),
        gen = GenSettings(duration = "30", bpm = "140", keyScale = "A minor", vocalLanguage = "ja", steps = "8"))

    private fun block(s: String): JsonObject = Byob.parse(s)
    private fun req(caption: String, lyrics: String = "la", lock: Boolean? = null) =
        CreateRequest(caption = caption, lyrics = lyrics, uiPrompt = caption, flashLock = lock)

    // ---- keeping the description as written

    @Test fun descriptionIsKeptAsWrittenByDefault() {
        val r = req("Warm folk with a soft female voice, guitar and upright bass")
        assertEquals("false", FlashEngine.request(r, flash, 1)["use_cot_caption"]!!.jsonPrimitive.content)
        assertNull(FlashEngine.request(r, flash.copy(flashLockCaption = false), 1)["use_cot_caption"])
        // a song of the lock test overrides the setting both ways
        assertNull(FlashEngine.request(r.copy(flashLock = false), flash, 1)["use_cot_caption"])
        assertEquals("false", FlashEngine.request(r.copy(flashLock = true), flash.copy(flashLockCaption = false), 1)["use_cot_caption"]!!.jsonPrimitive.content)
    }

    @Test fun aVagueOrHugeDescriptionIsLeftToFlash() {
        listOf("A song with vocals", "Instrumental", "sad song").forEach { assertFalse(it, FlashEngine.lockCaption(req(it, if (it == "Instrumental") "" else "la"), flash)) }
        assertTrue(FlashEngine.lockCaption(req("Reggae, guy singing."), flash))
        assertFalse(FlashEngine.lockCaption(req("word ".repeat(500)), flash)) // past the plan's 2048 characters the engine fails the job
        assertTrue(FlashEngine.lockCaption(req("静かなピアノと女性の声、雨の夜"), flash))
    }

    @Test fun aceStepRequestNeverCarriesFlashFields() {
        val o = req("Warm folk with a soft female voice, guitar and upright bass", lock = true).toAceRequest("", "")
        assertNull(o["use_cot_caption"]); assertEquals("generate", o["lm_mode"]!!.jsonPrimitive.content)
    }

    @Test fun instrumentalsSaySoAndNegativeTagsStayOut() {
        assertEquals("Slow piano over rain. Instrumental.", FlashEngine.caption(req("Slow piano over rain.", "")))
        assertEquals("Slow piano over rain, instrumental", FlashEngine.caption(req("Slow piano over rain", "[Intro]\n[Theme - piano]")))
        assertEquals("Instrumental piano piece", FlashEngine.caption(req("Instrumental piano piece", "")))
        val tags = CreateRequest(caption = "", lyrics = "", uiPrompt = "Slow piano", uiTags = listOf("no vocals", "strings", "without drums"))
        assertEquals("Slow piano. Strings. Instrumental.", FlashEngine.caption(tags))
    }

    @Test fun tooLongIsCaughtBeforeTheEngineCutsTheLyrics() {
        val caption = "Warm folk with a soft female voice"
        assertNull(FlashEngine.problem(req(caption, "a".repeat(FlashEngine.TEXT_MAX - caption.length))))
        assertTrue(FlashEngine.problem(req(caption, "a".repeat(FlashEngine.TEXT_MAX - caption.length + 7)))!!.contains("7 characters too long"))
        assertTrue(FlashEngine.problem(req(""))!!.contains("description"))
        // characters, not UTF-16 units: an emoji is one
        assertNull(FlashEngine.problem(req(caption, "\uD83C\uDFB5".repeat(FlashEngine.TEXT_MAX - caption.length))))
    }

    @Test fun planCaptionIsReadAcrossFoldedLines() {
        val plan = "bpm: 96\ncaption: 'Warm folk with a singer''s\n  soft voice, guitar and\n  upright bass'\nduration: 143\nkeyscale: B\u266D major"
        assertEquals("Warm folk with a singer's soft voice, guitar and upright bass", FlashEngine.planText(plan, "caption"))
        assertEquals("143", FlashEngine.planText(plan, "duration"))
        assertNull(FlashEngine.planText(plan, "language"))
        val note = FlashEngine.planNote(plan, locked = true)
        assertTrue(note.contains("bpm 96")); assertTrue(note.contains("language none")); assertTrue(note.contains("kept as written"))
    }

    // ---- pasting a block

    @Test fun aNewTrackNeverInheritsTheLastSong() {
        val r = FlashByob.apply(block("""{"title":"New","prompt":"A quiet harp piece with a low male voice","lyrics":"[Verse]\nhello"}"""),
            last, includeSettings = true).song
        val w = r.workspace
        assertEquals(emptyList<String>(), w.activeTags)
        assertEquals("", w.gen.bpm); assertEquals("", w.gen.keyScale); assertEquals("", w.gen.vocalLanguage); assertEquals("", w.gen.duration)
        assertTrue(r.rejected.isEmpty())
    }

    @Test fun theAppWritesTheDescriptionFromTheSoundsList() {
        fun song(sounds: String, rest: String = "") = FlashByob.apply(block("""{"title":"x","sounds":$sounds,"lyrics":"[Verse]\nla"$rest}"""), last, true).song.workspace
        val w = song("""[{"said":"my old truck","sound":"old truck","slot":"other"},{"said":"tuba","sound":"tuba","slot":"instrument"},
            {"said":"man and woman","sound":"man and woman trading lines","slot":"voice"},{"said":"bossa nova","sound":"bossa nova","slot":"style"},
            {"said":"no drums","sound":"no drums","slot":"instrument"},{"said":"F minor","sound":"F minor","slot":"mood"},{"said":"a minute","sound":"60","slot":"production"},
            {"said":"gets quiet at the end","sound":"gets quiet at the end.","slot":"change"},{"said":"tuba","sound":"Tuba","slot":"instrument"}]""")
        assertEquals("Bossa nova, man and woman trading lines, tuba. Gets quiet at the end.", w.prompt)
        assertEquals("140", song("""[{"said":"make it 140 bpm","sound":"140 bpm","slot":"other"}]""").gen.bpm)
        assertEquals("F minor", w.gen.keyScale)
        assertEquals("C major", song("""[{"said":"F minor","sound":"F minor","slot":"other"}]""", ""","key_scale":"C major" """).gen.keyScale)
        // labels bots make up, a tempo mixed into a style, and quotes without a translation
        assertEquals("Reggae rhythm, man singing, tuba. Flute first, then hand drums.", song("""[{"said":"140 bpm reggae","english":"140 bpm reggae rhythm","slot":"tempo"},
            {"said":"about my truck","english":"about my truck","slot":"topic"},{"said":"man singing","english":"","slot":"Vocals"},
            {"said":"tuba","english":"tuba","slot":"instrument, low end"},{"said":"x","english":"flute first, then hand drums","slot":"ending"}]""").prompt)
        // fields the bot forgot, the later tempo of two, and a style filed under "other"
        val d = song("""[{"said":"ambient drone","english":"ambient drone","slot":"other"},{"said":"about rain","english":"about rain","slot":"other"},{"said":"90 bpm","english":"90 bpm","slot":"change"},
            {"said":"140 bpm","english":"140 bpm","slot":"change"},{"said":"3/4 time","english":"3/4 time","slot":"style"},{"said":"2 minutes","english":"2 minutes","slot":"other"}]""".replace(""""slot":"style"""", """"slot":"other""""))
        assertEquals("Ambient drone.", d.prompt); assertEquals("140", d.gen.bpm); assertEquals("3", d.gen.timeSignature); assertEquals("120", d.gen.duration)
        listOf("like a minute" to "60", "two minutes" to "120", "90 seconds" to "90", "a minute of rain" to "").forEach { (said, want) ->
            assertEquals(said, want, song("""[{"said":"$said","english":"$said","slot":"other"}]""").gen.duration)
        }
        song("""[{"said":"x","english":"bossa nova with a tuba, man and woman, F minor, no drums","slot":"style"}]""").let {
            assertEquals("Bossa nova with a tuba, man and woman.", it.prompt); assertEquals("F minor", it.gen.keyScale)
        }
        // nothing asked for: neutral words that stay unlocked, so Flash chooses
        assertEquals("A song with vocals", song("[]").prompt)
        assertFalse(FlashEngine.lockCaption(song("[]").toRequest(), flash))
        // plain strings and a block that only has "prompt" still work
        assertEquals("Waltz, accordion.", song("""["waltz","accordion"]""").prompt)
        assertEquals("plain", FlashByob.apply(block("""{"prompt":"plain"}"""), last, true).song.workspace.prompt)
    }

    @Test fun lyricsClosedAfterEverySectionStillParse() {
        fun lyrics(s: String) = Byob.parse(s)["lyrics"]!!.jsonPrimitive.content
        assertEquals("[Verse]\none\n\n[Chorus]\ntwo", lyrics("{\n\"title\": \"x\",\n\"lyrics\": \"[Verse]\none\"\n\n[Chorus]\ntwo\"\n}"))
        assertEquals("[Verse]\none", lyrics("{\"title\":\"x\",\"lyrics\":\"[Verse]\none\"\n}\n}"))
        assertEquals("he said \"pay up\" again", lyrics("{\"lyrics\": \"he said \"pay up\" again\",\n\"bpm\": 90}"))
        assertEquals("90", Byob.parse("{\"lyrics\": \"he said \"pay up\" again\",\n\"bpm\": 90}")["bpm"]!!.jsonPrimitive.content)
        // no closing brace at all, but an answer cut off mid-line is still an error
        assertEquals("[Verse]\none\n\n[Chorus]\ntwo", lyrics("{\"sounds\": [{\"said\": \"a\"}],\n\"lyrics\": \"[Verse]\none\"\n\n[Chorus]\ntwo\""))
        assertTrue(runCatching { Byob.parse("{\"sounds\": [{\"said\": \"a\"}],\n\"lyrics\": \"[Verse]\none and then") }.isFailure)
        // what already parsed is not touched
        assertEquals("a \"b\" c", lyrics("""{"lyrics":"a \\"b\\" c","bpm":90}""".replace("\\\\", "\\")))
    }

    @Test fun anEditKeepsEverythingElse() {
        val w = FlashByob.apply(block("""{"lyrics":"[Verse]\nnew line"}"""), last, includeSettings = true).song.workspace
        assertEquals(listOf("trap", "808"), w.activeTags)
        assertEquals("140", w.gen.bpm); assertEquals("old words", w.prompt); assertEquals("[Verse]\nnew line", w.lyrics)
    }

    @Test fun tempoWrittenOnlyInThePromptStillCounts() {
        fun bpm(s: String) = FlashByob.apply(block(s), Workspace(), false).song.workspace.gen.bpm
        assertEquals("72", bpm("""{"title":"x","prompt":"Slow folk at 72 BPM","lyrics":"","bpm":null}"""))
        assertEquals("90", bpm("""{"title":"x","prompt":"Slow folk at 72 BPM","lyrics":"","bpm":90}"""))
        assertEquals("", bpm("""{"title":"x","prompt":"Slow folk","lyrics":""}"""))
    }

    @Test fun aceStepFieldsAreReportedNotApplied() {
        val r = FlashByob.apply(block("""{"prompt":"x","inference_steps":50,"lm_temperature":0.2,"seed":9}"""), last, true).song
        assertEquals("8", r.workspace.gen.steps); assertEquals("0.85", r.workspace.gen.lmTemperature); assertEquals("9", r.workspace.gen.seed)
        assertEquals(listOf("inference_steps", "lm_temperature"), r.rejected.map { it.first })
    }

    @Test fun anAlphabetThatGivesTheLanguageAwayWins() {
        fun lang(lyrics: String, said: String) = FlashByob.apply(block("""{"title":"x","prompt":"x","lyrics":"[Verse - soft]\n$lyrics","vocal_language":"$said"}"""), Workspace(), false).song.workspace.gen.vocalLanguage
        assertEquals("ja", lang("夏は終わる", "en")); assertEquals("ko", lang("여름이 간다", "")); assertEquals("zh", lang("夏天结束了", "en"))
        assertEquals("es", lang("mi abuela canta", "es")); assertEquals("en", lang("summer ends, 夏", "en")); assertEquals("ja", lang("夏終", "ja"))
    }

    @Test fun flashOnlyLanguageIsAccepted() {
        val r = FlashByob.apply(block("""{"prompt":"x","vocal_language":"af"}"""), Workspace(), false).song
        assertEquals("af", r.workspace.gen.vocalLanguage); assertTrue(r.rejected.none { it.first == "vocal_language" })
        assertFalse("af" in Byob.LANG_CODES) // ACE-Step's own list is unchanged
    }

    // ---- what the report warns about

    private fun warn(prompt: String, lyrics: String = "[Verse]\nla", g: GenSettings = GenSettings(duration = "", vocalLanguage = "en"),
        s: EngineSettings = flash, avoid: List<String> = emptyList()) =
        FlashByob.check(Workspace(prompt = prompt, lyrics = lyrics, gen = g), s, avoid)

    @Test fun aGoodSongHasNoWarnings() = assertEquals(emptyList<String>(), warn("Warm folk with a soft female voice and guitar"))

    @Test fun warnsAboutWhatMakesFlashGoWrong() {
        val many = "[Verse]\n" + (1..22).joinToString("\n") { "line $it" }
        assertTrue(warn("x", many, GenSettings(duration = "30", vocalLanguage = "en")).single().contains("about 132 s"))
        assertEquals(0, warn("x", many, GenSettings(duration = "140", vocalLanguage = "en")).size)
        assertTrue(warn("x", g = GenSettings(duration = "")).single().contains("vocal language"))
        assertTrue(warn("x", g = GenSettings(duration = "", vocalLanguage = "ar")).single().contains("trained"))
        assertTrue(warn("Folk at 90 BPM", g = GenSettings(duration = "", vocalLanguage = "en", bpm = "120")).single().contains("90 BPM"))
        assertTrue(warn("Folk with no drums").single().contains("no drums"))
        assertTrue(warn("Folk with drums and guitar", avoid = listOf("drums")).single().contains("avoid"))
        // the sound model's own limit: fine for 5,500 characters of English, too much for 4,000 of Japanese
        assertEquals(0, warn("x", "a line of english words here now\n".repeat(166)).size)
        assertTrue(warn("x", "夏は終わる君といた日\n".repeat(400)).single().contains("longer than Flash"))
        assertTrue(warn("x", "[Verse]\nla\n(Guitar solo)").single().contains("will be sung"))
        assertTrue(warn("x", "[Verse]\nMan: hello\nhi").single().contains("\"Man:\""))
        assertEquals(0, warn("x", "[Verse]\nOh man: hello").size)
        assertTrue(warn("x", avoid = listOf("vocals")).single().contains("no singing"))
        assertEquals(0, warn("x", "[Intro]", avoid = listOf("vocals")).size)
        assertTrue(warn("Folk", avoid = listOf("drums")).single().contains("maybe"))
        assertTrue(warn("x", s = flash.copy(flashReuseCodes = true)).single().contains("Reuse"))
        assertTrue(warn("x", s = flash.copy(flashLmSeed = 5)).single().contains("pinned"))
    }

    @Test fun avoidReadsPlainWordsOrNegations() {
        assertEquals(listOf("drums", "autotune"), FlashByob.apply(block("""{"prompt":"x","avoid":["no drums","autotune"]}"""), Workspace(), false).avoid)
        // "no ..." listed as a sound counts too, once
        assertEquals(listOf("drums", "piano"), FlashByob.apply(block("""{"sounds":[{"english":"no piano"},{"english":"no drums"}],"avoid":["drums"]}"""), Workspace(), false).avoid)
    }

    // ---- prompts

    @Test fun promptCarriesNoStylesOrExamplesToCopy() {
        val p = Byob.prompt(false, Workspace(), flash = true).lowercase()
        Workspace.DEFAULT_TAGS.getValue("Genre").forEach { assertFalse(it, FlashEngine.saidAlready(p, it.lowercase())) }
        Workspace.DEFAULT_TAGS.getValue("Instruments").forEach { assertFalse(it, FlashEngine.saidAlready(p, it.lowercase())) }
        assertFalse(p.contains("\"tags\""))
        assertTrue(Byob.prompt(true, last, flash = true).contains("\"tags\": extra words"))
    }

    @Test fun engineAppendixForFlashTeachesOnlyFlash() {
        val opts = EngineByob.Options(backends = listOf(Backend.CPU, Backend.HEXAGON), flash = true, flashLm = listOf("lm.gguf"))
        val a = EngineByob.appendix(flash, opts)
        listOf("lock_caption", "flash_steps", "\"vae_chunk\": 96", "lm.gguf", "hexagon_precision").forEach { assertTrue(it, a.contains(it)) }
        listOf("inference_steps", "guidance_scale", "skip_lm", "lm_cfg_scale", "%").forEach { assertFalse(it, a.contains(it)) }
        val aceStep = EngineByob.appendix(EngineSettings(), opts)
        assertTrue(aceStep.contains("inference_steps")); assertFalse(aceStep.contains("lock_caption"))
        val r = EngineByob.apply(block("""{"lock_caption":false}"""), flash, opts)
        assertFalse(r.settings.flashLockCaption); assertTrue(r.changed.any { "keep my description off" in it }); assertTrue(r.ignored.isEmpty())
    }

    // ---- batch

    @Test fun batchBlocksUseFlashRules() {
        val raw = """{"title":"A","prompt":"Folk, no drums","lyrics":"[Verse]\nla","steps":9} {"title":"B","prompt":"Harp at 80 BPM","lyrics":""}"""
        val p = Batch.byob(last, raw, Random(1), flash)
        assertEquals(listOf("", "80"), p.items.map { it.workspace.gen.bpm })
        assertEquals("8", p.items[0].workspace.gen.steps)
        assertTrue(p.notes.any { it.startsWith("Block 1:") && "no drums" in it })
        assertEquals("9", Batch.byob(last, raw, Random(1)).items[0].workspace.gen.steps) // ACE-Step as before
    }

    @Test fun repeatTestIsOneSongOnNewUsedAndNewEngines() {
        val p = Batch.repeatTest(last, Random(4))
        assertEquals(listOf(true, false, true), p.items.map { it.freshEngine })
        assertEquals(1, p.items.map { it.workspace.copy(title = "") }.distinct().size)
        assertTrue(p.items[0].workspace.gen.seed.toLong() >= 0)
        assertTrue(EngineSettings().freshEngine)
    }

    @Test fun aTypedSeedRepeatsOnAceStepToo() {
        val r = CreateRequest(caption = "x", lyrics = "la", seed = 404)
        assertEquals("404", r.toAceRequest("", "")["lm_seed"]!!.jsonPrimitive.content)
        assertNull(r.copy(seed = -1).toAceRequest("", "")["lm_seed"]) // random stays random
    }

    @Test fun lockTestPairsShareASeedAndDifferOnlyInTheLock() {
        val w = last.copy(prompt = "Warm folk with a soft female voice, guitar and upright bass")
        val p = Batch.lockTest(w, Random(4))
        assertEquals(4, p.items.size); assertEquals(emptyList<String>(), p.notes)
        p.items.chunked(2).forEach { (a, b) ->
            assertEquals(a.workspace.gen.seed, b.workspace.gen.seed)
            assertNotEquals(a.flashLock, b.flashLock)
            assertEquals(a.workspace.copy(title = ""), b.workspace.copy(title = ""))
        }
        assertEquals("Old 1A", p.items[0].workspace.title)
        assertTrue(Batch.lockTest(last.copy(prompt = "old", activeTags = emptyList()), Random(4)).notes.single().contains("too short"))
    }
}
