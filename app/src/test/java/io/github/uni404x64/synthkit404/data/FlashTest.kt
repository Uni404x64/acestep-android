package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.CreateRequest
import io.github.uni404x64.synthkit404.engine.FlashEngine
import io.github.uni404x64.synthkit404.models.GgufInfo
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FlashTest {
    /** A minimal GGUF v3 header: a u32 KV and an array before general.architecture. */
    private fun gguf(arch: String): ByteArray {
        val out = ByteArrayOutputStream()
        fun u32(v: Long) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array())
        fun u64(v: Long) = out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        fun str(s: String) { val b = s.toByteArray(); u64(b.size.toLong()); out.write(b) }
        out.write("GGUF".toByteArray()); u32(3); u64(0); u64(3)
        str("general.alignment"); u32(4); u32(32)
        str("tokenizer.tokens"); u32(9); u32(8); u64(2); str("a"); str("bc")
        str("general.architecture"); u32(8); str(arch)
        return out.toByteArray()
    }

    @Test fun readsArchitectureFromTheHeader() {
        assertEquals("acemusic-dit", GgufInfo.architecture(gguf("acemusic-dit").inputStream()))
        assertEquals(GgufInfo.FlashSlot.DECODER, GgufInfo.slotOf(GgufInfo.architecture(gguf("acemusic-decoder").inputStream())))
        assertNull(GgufInfo.slotOf("mert2"))
        assertNull(GgufInfo.architecture("not a gguf at all".byteInputStream()))
    }

    @Test fun slotsPickTheChosenFileElseTheFirst() {
        val local = listOf("b-lm.gguf" to "acemusic-lm", "a-lm.gguf" to "acemusic-lm", "dit.gguf" to "acemusic-dit",
            "acestep-v15-turbo-Q8_0.gguf" to "acestep-dit")
        val auto = FlashEngine.resolveSlots(local, EngineSettings())
        assertEquals("a-lm.gguf", auto[GgufInfo.FlashSlot.LM])
        assertEquals("dit.gguf", auto[GgufInfo.FlashSlot.DIT])
        assertNull(auto[GgufInfo.FlashSlot.DECODER])
        assertEquals("b-lm.gguf", FlashEngine.resolveSlots(local, EngineSettings(flashLm = "b-lm.gguf"))[GgufInfo.FlashSlot.LM])
    }

    @Test fun requestUsesAmServerFieldNames() {
        val req = CreateRequest(caption = "synth pop", lyrics = "[verse]\nla", durationSec = 60, bpm = 120,
            keyScale = "A minor", timeSignature = "4/4", vocalLanguage = "en", steps = 8, format = "wav16")
        val o = FlashEngine.request(req, EngineSettings(flashAbc = true, flashSteps = 8), 404)
        assertEquals("en", o["language"]!!.jsonPrimitive.content)
        assertNull(o["vocal_language"]); assertNull(o["inference_steps"])
        assertEquals(8, o["steps"]!!.jsonPrimitive.content.toInt())
        assertEquals("4", o["timesignature"]!!.jsonPrimitive.content)
        assertEquals(404L, o["seed"]!!.jsonPrimitive.content.toLong())
        assertEquals(404L, o["lm_seed"]!!.jsonPrimitive.content.toLong())
        assertEquals("true", o["abc"]!!.jsonPrimitive.content)
        assertEquals("wav16", o["output_format"]!!.jsonPrimitive.content)
        assertEquals(1500, FlashEngine.expectedCodes(req))
        val own = FlashEngine.request(req, EngineSettings(flashLmSeed = 7), 404)
        assertEquals(7L, own["lm_seed"]!!.jsonPrimitive.content.toLong())
    }

    @Test fun cpuStagesAndLaunchFlags() {
        val npu = EngineSettings(backend = Backend.HEXAGON)
        assertEquals("AudioDecoder", FlashEngine.cpuStages(npu))
        assertEquals("LM,AudioDecoder", FlashEngine.cpuStages(npu.copy(flashLmDevice = "cpu")))
        assertEquals("", FlashEngine.cpuStages(npu.copy(flashDecoderDevice = "same")))
        assertEquals("", FlashEngine.cpuStages(EngineSettings()))
        val args = FlashEngine.launchArgs(npu, 9000)
        assertTrue("--low-vram" in args)
        assertEquals("96", args[args.indexOf("--vae-chunk") + 1])
        assertEquals("16", args[args.indexOf("--vae-overlap") + 1])
        assertEquals("HTP0", args[args.indexOf("--device") + 1])
    }

    @Test fun rerenderKeepsTheReplayAndChangesSteps() {
        val replay = Byob.parse("""{"plan":"bpm: 120\nkeyscale: \"A minor\"\nduration: 92","music_tokens":"1,2,3","seed":5,"lm_seed":6,"steps":8}""")
        val r = FlashEngine.rerender(replay, 16, "mp3")
        assertEquals(16, r["steps"]!!.jsonPrimitive.content.toInt())
        assertEquals("1,2,3", r["music_tokens"]!!.jsonPrimitive.content)
        assertEquals(6L, r["lm_seed"]!!.jsonPrimitive.content.toLong())
        assertEquals(8, FlashEngine.rerender(replay, 0, "mp3")["steps"]!!.jsonPrimitive.content.toInt())
        val plan = FlashEngine.str(replay, "plan")
        assertEquals("120", FlashEngine.planValue(plan, "bpm"))
        assertEquals("A minor", FlashEngine.planValue(plan, "keyscale"))
        assertEquals("92", FlashEngine.planValue(plan, "duration"))
    }

    @Test fun byobSetsFlashFieldsAndPerEngineTiles() {
        val opts = EngineByob.Options(backends = listOf(Backend.CPU, Backend.HEXAGON), flash = true,
            flashLm = listOf("lm.gguf"), flashDit = listOf("dit.gguf"), flashDecoder = listOf("dec.gguf"))
        val r = EngineByob.apply(Byob.parse("""{"engine_type":"acemusic","vae_chunk":96,"vae_overlap":16,"low_vram":false,
            "lm_device":"cpu","decoder_device":"same","abc":true,"redo":32,"lm_seed":11,"flash_dit_model":"dit.gguf","flash_lm_model":"nope.gguf"}"""),
            EngineSettings(), opts)
        assertTrue(r.settings.isFlash)
        assertEquals(96, r.settings.flashVaeChunk)
        assertEquals(256, r.settings.vaeChunk) // ACE-Step's tiles untouched
        assertFalse(r.settings.flashLowVram)
        assertEquals("cpu", r.settings.flashLmDevice)
        assertEquals("same", r.settings.flashDecoderDevice)
        assertTrue(r.settings.flashAbc)
        assertEquals(32, r.settings.flashRedo)
        assertEquals(11L, r.settings.flashLmSeed)
        assertEquals("dit.gguf", r.settings.flashDit)
        assertTrue(r.ignored.any { it.contains("nope.gguf") })
        val noFlash = EngineByob.apply(Byob.parse("""{"engine_type":"acemusic"}"""), EngineSettings(), opts.copy(flash = false))
        assertFalse(noFlash.settings.isFlash)
        assertTrue(EngineByob.appendix(EngineSettings(), opts).contains("flash_decoder_model"))
        assertFalse(EngineByob.appendix(EngineSettings(), opts.copy(flash = false)).contains("engine_type"))
    }

    /** A safetensors file: 8-byte little-endian header length, then the JSON header. */
    private fun safetensors(names: List<String>): ByteArray {
        val json = names.joinToString(",", "{", "}") { "\"$it\":{\"dtype\":\"F32\",\"shape\":[1],\"data_offsets\":[0,4]}" }
        val b = json.toByteArray()
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(b.size.toLong()).array() + b + ByteArray(4)
    }

    private val hissyNames = listOf("inp.weight", "inp.bias", "blocks.0.norm.norm.weight", "blocks.0.conv.weight", "out.weight", "out.bias")

    @Test fun hissyfilterIsFoundByWhatIsInside() {
        assertEquals("hissyfilter", GgufInfo.architecture(gguf("hissyfilter").inputStream()))
        assertEquals(GgufInfo.FlashSlot.HISSY, GgufInfo.slotOf(GgufInfo.architecture(safetensors(hissyNames).inputStream())))
        // another safetensors (a LoRA, the GroupNorm variant) is not the filter
        assertNull(GgufInfo.architecture(safetensors(listOf("lora_A.weight", "lora_B.weight")).inputStream()))
        assertNull(GgufInfo.architecture(safetensors(hissyNames - "blocks.0.norm.norm.weight").inputStream()))
        assertTrue(GgufInfo.isModelFile("hissyfilter.safetensors"))
        assertTrue(GgufInfo.isModelFile("x.gguf"))
        assertFalse(GgufInfo.isModelFile("adapter.safetensors"))
        assertEquals("hissyfilter", GgufInfo.shortName("hissyfilter.safetensors"))
    }

    @Test fun hissyfilterSlotIsOptional() {
        val three = listOf("lm.gguf" to "acemusic-lm", "dit.gguf" to "acemusic-dit", "dec.gguf" to "acemusic-decoder")
        val slots = FlashEngine.resolveSlots(three, EngineSettings())
        assertNull(slots[GgufInfo.FlashSlot.HISSY])
        assertTrue(FlashEngine.missingSlots(slots).isEmpty())
        val four = FlashEngine.resolveSlots(three + ("hissyfilter.safetensors" to "hissyfilter"), EngineSettings())
        assertEquals("hissyfilter.safetensors", four[GgufInfo.FlashSlot.HISSY])
        assertEquals(listOf(GgufInfo.FlashSlot.DECODER), FlashEngine.missingSlots(FlashEngine.resolveSlots(three.take(2), EngineSettings())))
    }

    @Test fun dehissStrengthGoesWithEachRequest() {
        val req = CreateRequest(caption = "lofi", lyrics = "")
        assertEquals(1.0, FlashEngine.request(req, EngineSettings(), 1)["hissyfilter_strength"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(0.5, FlashEngine.request(req, EngineSettings(flashHissyStrength = 0.5f), 1)["hissyfilter_strength"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(1.5, FlashEngine.request(req, EngineSettings(flashHissyStrength = 9f), 1)["hissyfilter_strength"]!!.jsonPrimitive.content.toDouble(), 0.0)
        val replay = kotlinx.serialization.json.buildJsonObject { put("seed", kotlinx.serialization.json.JsonPrimitive(7)) }
        assertEquals(0.0, FlashEngine.rerender(replay, 0, "mp3", 0.0)["hissyfilter_strength"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertNull(FlashEngine.rerender(replay, 0, "mp3")["hissyfilter_strength"])
    }

    @Test fun byobSetsTheDehissStrength() {
        val opts = EngineByob.Options(backends = listOf(Backend.CPU), flash = true, flashHissy = listOf("hissyfilter.gguf"))
        fun apply(v: String) = EngineByob.apply(
            kotlinx.serialization.json.Json.parseToJsonElement("""{"hissyfilter_strength":$v}""") as JsonObject,
            EngineSettings(engineType = EngineSettings.ENGINE_ACEMUSIC), opts)
        assertEquals(0.5f, apply("0.5").settings.flashHissyStrength, 0f)
        assertTrue(apply("0.5").changed.any { it.contains("de-hiss 0.50") })
        assertEquals(0f, apply("0").settings.flashHissyStrength, 0f)
        assertEquals(1.5f, apply("2").settings.flashHissyStrength, 0f)
        assertTrue(apply("\"loud\"").ignored.any { it.startsWith("hissyfilter_strength") })
        assertTrue(EngineByob.appendix(EngineSettings(), opts).contains("hissyfilter_strength"))
        assertFalse(EngineByob.appendix(EngineSettings(), opts.copy(flashHissy = emptyList())).contains("hissyfilter_strength"))
    }

    @Test fun flashSpellsFlatKeysAsItsPlanDoes() {
        assertEquals("B\u266D major", FlashEngine.keyScale("Bb major"))
        assertEquals("E\u266D minor", FlashEngine.keyScale("Eb minor"))
        assertEquals("A\u266D major", FlashEngine.keyScale("Ab major"))
        assertEquals("B\u266D major", FlashEngine.keyScale("bb major"))
        assertEquals("B\u266D major", FlashEngine.keyScale("B\u266D major"))
        assertEquals("F# minor", FlashEngine.keyScale("F# minor"))
        assertEquals("B major", FlashEngine.keyScale("B major"))
        val o = FlashEngine.request(CreateRequest(caption = "x", lyrics = "", keyScale = "Bb major"), EngineSettings(), 1)
        assertEquals("B\u266D major", o["keyscale"]!!.jsonPrimitive.content)
        // ACE-Step's own request still carries "Bb": the workspace value is untouched.
        assertEquals("Bb major", CreateRequest(caption = "x", lyrics = "", keyScale = "Bb major").keyScale)
    }

    @Test fun flashKeepsItsOwnSteps() {
        val req = CreateRequest(caption = "x", lyrics = "", steps = 32)
        assertNull(FlashEngine.request(req, EngineSettings(), 1)["steps"])
        assertEquals(20, FlashEngine.request(req, EngineSettings(flashSteps = 20), 1)["steps"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun emptyLyricsMeanInstrumentalOnFlash() {
        fun lyricsOf(l: String) = FlashEngine.request(CreateRequest(caption = "x", lyrics = l), EngineSettings(), 1)["lyrics"]!!.jsonPrimitive.content
        assertEquals("", lyricsOf(""))
        assertEquals("", lyricsOf(" [Instrumental] "))
        assertEquals("[Verse 1 - soft piano]\nla", lyricsOf("[Verse 1 - soft piano]\nla"))
        assertEquals("instrumental", FlashEngine.caption(CreateRequest(caption = "instrumental", lyrics = "", uiPrompt = " ", uiTags = listOf("120 bpm"))))
    }

    @Test fun flashCaptionIsTheDescriptionThenFewTags() {
        fun cap(prompt: String, tags: List<String>) = FlashEngine.caption(CreateRequest(caption = (tags + prompt).joinToString(", "), lyrics = "la", uiPrompt = prompt, uiTags = tags))
        assertEquals("Dreamy synth pop with a warm bass line", cap(" Dreamy synth pop   with a warm bass line, ", emptyList()))
        assertEquals("Dreamy synth pop. Female vocal.", cap("Dreamy synth pop", listOf("female vocal", "Synth Pop", "female vocal")))
        assertEquals("Lo-fi beat! Vinyl crackle, piano.", cap("Lo-fi beat!", listOf("vinyl crackle", "piano", "90 bpm", "A minor", "4/4")))
        assertEquals("female vocal, piano", cap("", listOf("female vocal", "piano")))
        // a request with no UI fields (older callers) keeps its caption
        assertEquals("synth pop", FlashEngine.caption(CreateRequest(caption = "synth pop", lyrics = "")))
    }

    @Test fun flashByobPromptIsFlashsOwn() {
        val ws = Workspace()
        assertTrue(Byob.prompt(false, ws, flash = true).startsWith("ACE Music Flash input."))
        assertTrue(Byob.prompt(false, ws, flash = true).contains("[Section - short note, short note]"))
        assertTrue(Byob.prompt(false, ws, flash = true).contains("\"\" = instrumental"))
        assertTrue(Byob.prompt(false, ws).startsWith("ACE-Step 1.5 input."))
        assertTrue(Byob.prompt(false, ws).contains("\"\" = the planner writes them"))
    }

    @Test fun tagsAreLeftOutOnlyWhenTheDescriptionSaysThemAsWords() {
        fun req(prompt: String, tags: List<String>) = CreateRequest(caption = "", lyrics = "la", uiPrompt = prompt, uiTags = tags)
        val r = req("Gritty industrial breakbeat with a female vocalist", listOf("industrial breakbeat", "female vocals"))
        assertEquals("Gritty industrial breakbeat with a female vocalist. Female vocals.", FlashEngine.caption(r))
        assertEquals(listOf("industrial breakbeat"), FlashEngine.tagsAlreadySaid(r))
        assertEquals(emptyList<String>(), FlashEngine.tagsAlreadySaid(req("", listOf("piano"))))
    }

    @Test fun flashMusicSamplingGoesOnlyWhenSet() {
        val req = CreateRequest(caption = "lofi", lyrics = "")
        assertNull(FlashEngine.request(req, EngineSettings(), 1)["music_sampling"])
        val m = FlashEngine.request(req, EngineSettings(flashTemperature = 0.8f, flashTopK = 5000, flashWindow = 0), 1)["music_sampling"] as JsonObject
        assertEquals(0.8, m["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("1000", m["top_k"]!!.jsonPrimitive.content)
        assertEquals("0", m["penalty_window"]!!.jsonPrimitive.content)
        assertNull(m["top_p"]); assertNull(m["repetition_penalty"])
    }

    @Test fun byobSetsFlashSamplingAndReuse() {
        val opts = EngineByob.Options(backends = listOf(Backend.CPU), flash = true)
        val a = EngineByob.apply(
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"flash_temperature":0.9,"flash_top_p":3,"flash_repetition_penalty":1.1,"flash_penalty_window":-1,"reuse_music_codes":true}""") as JsonObject,
            EngineSettings(engineType = EngineSettings.ENGINE_ACEMUSIC, flashWindow = 20), opts)
        assertEquals(0.9f, a.settings.flashTemperature, 1e-6f)
        assertEquals(1f, a.settings.flashTopP, 0f)
        assertEquals(1.1f, a.settings.flashPenalty, 1e-6f)
        assertEquals(-1, a.settings.flashWindow)
        assertTrue(a.settings.flashReuseCodes)
        assertTrue(a.changed.any { it.contains("reuse music codes on") })
        assertTrue(EngineByob.appendix(EngineSettings(), opts).contains("reuse_music_codes"))
    }
}
