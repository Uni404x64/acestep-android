package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.CreateRequest
import io.github.uni404x64.synthkit404.models.DeviceInfo
import io.github.uni404x64.synthkit404.models.ModelVariants
import io.github.uni404x64.synthkit404.models.RemoteFile
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelVariantsTest {
    private val live = listOf(
        "Qwen3-Embedding-0.6B-Q8_0.gguf", "Qwen3-Embedding-0.6B-BF16.gguf", "vae-BF16.gguf",
        "acestep-5Hz-lm-4B-Q6_K.gguf", "acestep-5Hz-lm-4B-Q5_K_M.gguf",
        "acestep-v15-turbo-Q5_K_M.gguf", "acestep-v15-turbo-Q8_0.gguf", "acestep-v15-turbo-shift3-Q8_0.gguf",
        "acestep-v15-sftturbo50-Q8_0.gguf", "acestep-v15-sftturbo50-BF16.gguf",
        "acestep-v15-xl-sftturbo50-Q6_K.gguf", "acestep-v16-mystery-Q8_0.gguf",
    ).map { RemoteFile(it, 1_000_000_000L, null) }

    private fun v(base: String) = ModelVariants.VARIANTS.first { it.base == base }

    @Test fun splitsNameAndQuant() {
        assertEquals("acestep-v15-turbo" to "Q5_K_M", ModelVariants.split("acestep-v15-turbo-Q5_K_M.gguf"))
        assertEquals("acestep-v15-turbo-shift3" to "Q8_0", ModelVariants.split("acestep-v15-turbo-shift3-Q8_0.gguf"))
        assertEquals("acestep-5Hz-lm-0.6B" to "Q8_0", ModelVariants.split("acestep-5Hz-lm-0.6B-Q8_0.gguf"))
        assertEquals("vae" to "BF16", ModelVariants.split("vae-BF16.gguf"))
        assertNull(ModelVariants.split("notes.txt"))
    }

    @Test fun liveListDecidesTheQuants() {
        assertEquals(listOf("Q8_0", "BF16"), ModelVariants.quants(v("acestep-v15-sftturbo50"), live))
        // shift3 files must not leak into plain turbo
        assertEquals(listOf("Q5_K_M", "Q8_0"), ModelVariants.quants(v("acestep-v15-turbo"), live))
        assertEquals(listOf("Q5_K_M", "Q6_K"), ModelVariants.quants(v("acestep-5Hz-lm-4B"), live))
        // offline: built-in list, still without phantom sftturbo50 quants
        assertEquals(listOf("Q8_0", "BF16"), ModelVariants.quants(v("acestep-v15-sftturbo50"), null))
        assertEquals(listOf("acestep-v16-mystery-Q8_0.gguf"), ModelVariants.unlisted(live).map { it.name })
    }

    @Test fun onlyThe2bSftturbo50GetsTheTurboSchedule() {
        assertTrue(ModelVariants.needsTurboSchedule("acestep-v15-sftturbo50-Q8_0.gguf"))
        assertFalse(ModelVariants.needsTurboSchedule("acestep-v15-xl-sftturbo50-Q6_K.gguf"))
        assertFalse(ModelVariants.needsTurboSchedule("acestep-v15-sft-Q8_0.gguf"))
        assertFalse(ModelVariants.needsTurboSchedule(""))
        val auto = Workspace(prompt = "x").toRequest()
        val o = auto.toAceRequest("", "acestep-v15-sftturbo50-Q8_0.gguf")
        assertEquals(8, o["inference_steps"]!!.jsonPrimitive.content.toInt())
        assertEquals(3.0, o["shift"]!!.jsonPrimitive.content.toDouble(), 1e-6)
        // the user's own values win
        val mine = auto.copy(steps = 20, shift = 2f).toAceRequest("", "acestep-v15-sftturbo50-Q8_0.gguf")
        assertEquals(20, mine["inference_steps"]!!.jsonPrimitive.content.toInt())
        assertEquals(2.0, mine["shift"]!!.jsonPrimitive.content.toDouble(), 1e-6)
        // xl and sft stay on server auto
        val xl = auto.toAceRequest("", "acestep-v15-xl-sftturbo50-Q6_K.gguf")
        assertNull(xl["inference_steps"]); assertNull(xl["shift"])
        assertEquals(CreateRequest::class, auto::class)
    }

    @Test fun recommendationsByRamTier() {
        assertTrue("acestep-v15-turbo-Q5_K_M.gguf" in ModelVariants.recommended(8))
        val mid = ModelVariants.recommended(12)
        assertTrue("acestep-v15-xl-sftturbo50-Q5_K_M.gguf" in mid)
        assertTrue("acestep-v15-sftturbo50-Q8_0.gguf" in mid)
        assertFalse(mid.any { it.contains("sftturbo50-Q5") && !it.contains("xl") })
        val big = ModelVariants.recommended(16)
        assertTrue("acestep-5Hz-lm-4B-Q6_K.gguf" in big)
        assertTrue("vae-BF16.gguf" in big)
        assertTrue(ModelVariants.tightForRam(4_500_000_000L, 12))
        assertFalse(ModelVariants.tightForRam(2_550_000_000L, 12))
    }

    @Test fun ramRoundsUpToRetailSizes() {
        val gib = 1_073_741_824L
        assertEquals(16, DeviceInfo.roundUpToTier(14_900_000_000L))
        assertEquals(12, DeviceInfo.roundUpToTier((10.9 * gib).toLong()))
        assertEquals(8, DeviceInfo.roundUpToTier((7.4 * gib).toLong()))
        assertEquals(12, DeviceInfo.roundUpToTier(12 * gib))
        assertEquals("Snapdragon 8 Elite", DeviceInfo.socName("SM8750"))
        assertEquals("Snapdragon 8 Elite Gen 5", DeviceInfo.socName("sm8850"))
        assertEquals("XYZ123", DeviceInfo.socName("XYZ123"))
    }
}
