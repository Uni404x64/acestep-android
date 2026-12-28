package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.VaeDevice
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineByobTest {
    private val npu = EngineByob.Options(
        backends = listOf(Backend.CPU, Backend.OPENCL, Backend.VULKAN, Backend.HEXAGON),
        ditModels = listOf("acestep-v15-turbo-Q8_0.gguf", "acestep-v15-turbo-Q5_K_M.gguf"),
        lmModels = listOf("acestep-5Hz-lm-1.7B-Q8_0.gguf"),
    )
    private val main = npu.copy(backends = listOf(Backend.CPU, Backend.OPENCL, Backend.VULKAN))

    private fun block(s: String): JsonObject = Byob.parse(s)

    @Test fun fullTestBlockSplitsIntoSongAndEngine() {
        val obj = block(
            """```json
            {"test_label": "T2 hvx", "prompt": "lofi hip hop", "seed": 404, "audio_format": "wav",
             "engine": {"backend": "hexagon", "hexagon_precision": "hvx", "threads": 8, "vae_device": "cpu",
                        "extra_env": "ACE_CPU_STAGES=TextEncoder,CondEncoder"}}
            ```""",
        )
        val eng = EngineByob.section(obj, allowTopLevel = false)
        assertNotNull(eng)
        val r = EngineByob.apply(eng!!, EngineSettings(), npu, EngineByob.label(obj))
        assertEquals(Backend.HEXAGON, r.settings.backend)
        assertEquals("hvx", r.settings.hexagonPrecision)
        assertEquals(8, r.settings.threads)
        assertEquals(VaeDevice.CPU, r.settings.vaeDevice)
        assertEquals("ACE_CPU_STAGES=TextEncoder,CondEncoder", r.settings.extraEnv)
        assertEquals("T2 hvx", r.label)
        assertTrue(r.ignored.isEmpty())
        // The song half still goes through normal BYOB, which ignores the engine object.
        val song = Byob.apply(obj, Workspace(), includeSettings = true)
        assertEquals("404", song.workspace.gen.seed)
        assertEquals("wav16", song.workspace.gen.format)
    }

    @Test fun hexagonIsRefusedOnTheMainBuild() {
        val r = EngineByob.apply(block("""{"backend": "hexagon"}"""), EngineSettings(), main)
        assertEquals(Backend.CPU, r.settings.backend)
        assertTrue(r.ignored.any { it.startsWith("backend") })
    }

    @Test fun omittedFieldsStayAndResetKeepsModels() {
        val start = EngineSettings(threads = 6, skipLm = true, ditModel = "acestep-v15-turbo-Q5_K_M.gguf", packId = "fast")
        val keep = EngineByob.apply(block("""{"no_fa": true}"""), start, npu)
        assertEquals(6, keep.settings.threads)
        assertTrue(keep.settings.skipLm)
        assertTrue(keep.settings.noFlashAttention)
        val reset = EngineByob.apply(block("""{"reset": true, "threads": 8}"""), start, npu)
        assertEquals(8, reset.settings.threads)
        assertFalse(reset.settings.skipLm)
        assertEquals("acestep-v15-turbo-Q5_K_M.gguf", reset.settings.ditModel)
        assertEquals("fast", reset.settings.packId)
    }

    @Test fun badValuesAreIgnoredAndNamed() {
        val r = EngineByob.apply(
            block("""{"hexagon_precision": "fp64", "dit_model": "nope.gguf", "extra_env": "FOO=1 GGML_VK_DISABLE_F16=1 ACE_STAGE_DEVICES=VAE=CPU", "warp_drive": true, "threads": 99}"""),
            EngineSettings(), npu,
        )
        assertEquals("fp32", r.settings.hexagonPrecision)
        assertEquals("", r.settings.ditModel)
        assertEquals("GGML_VK_DISABLE_F16=1", r.settings.extraEnv)
        assertEquals(8, r.settings.threads)
        assertTrue(r.ignored.any { it.contains("fp64") })
        assertTrue(r.ignored.any { it.contains("nope.gguf") })
        assertTrue(r.ignored.any { it.contains("FOO=1") })
        assertTrue(r.ignored.any { it.contains("ACE_STAGE_DEVICES") })
        assertTrue(r.ignored.any { it.contains("warp_drive") })
    }

    @Test fun topLevelEngineFieldsOnlyInAdvanced() {
        val obj = block("""{"backend": "vulkan", "skip_lm": "on"}""")
        assertNull(EngineByob.section(obj, allowTopLevel = false))
        val eng = EngineByob.section(obj, allowTopLevel = true)!!
        val r = EngineByob.apply(eng, EngineSettings(), main)
        assertEquals(Backend.VULKAN, r.settings.backend)
        assertTrue(r.settings.skipLm)
        assertEquals(listOf("backend vulkan", "skip planner on"), r.changed)
    }

    @Test fun promptListsOnlyWhatThisBuildHas() {
        val pm = EngineByob.prompt(EngineSettings(), main, null)
        assertFalse(pm.contains("hexagon_precision"))
        assertTrue(pm.contains("\"cpu\", \"opencl\", \"vulkan\""))
        val pn = EngineByob.prompt(EngineSettings(), npu, EngineByob.songSnapshot(Workspace()))
        assertTrue(pn.contains("hexagon_precision"))
        assertTrue(pn.contains("acestep-v15-turbo-Q5_K_M.gguf"))
        assertTrue(pn.contains("CURRENT SONG FIELDS"))
    }
}
