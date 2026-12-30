package io.github.uni404x64.synthkit404.data

import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** What actually goes over the wire to ace-server /lm (and on to /synth). */
class RequestWiringTest {

    @Test fun defaultsLeaveDitFieldsToTheServer() {
        val o = Workspace(prompt = "x").toRequest().toAceRequest("", "")
        for (k in listOf("inference_steps", "guidance_scale", "shift", "lm_top_k", "bpm", "keyscale", "timesignature", "vocal_language"))
            assertFalse("$k should be auto (absent)", o.containsKey(k))
        assertEquals(2.0f, o["lm_cfg_scale"]!!.jsonPrimitive.float)
        assertEquals(30, o["duration"]!!.jsonPrimitive.float.toInt())
        assertEquals("generate", o["lm_mode"]!!.jsonPrimitive.content)
    }

    @Test fun lmAndDitGuidanceNeverCross() {
        val g = GenSettings(guidance = "1.5", lmCfg = "2.5", shift = "3", steps = "8", lmTopK = "40")
        val o = Workspace(gen = g).toRequest().toAceRequest("", "")
        assertEquals(1.5f, o["guidance_scale"]!!.jsonPrimitive.float)
        assertEquals(2.5f, o["lm_cfg_scale"]!!.jsonPrimitive.float)
        assertEquals(3.0f, o["shift"]!!.jsonPrimitive.float)
        assertEquals(8, o["inference_steps"]!!.jsonPrimitive.int)
        assertEquals(40, o["lm_top_k"]!!.jsonPrimitive.int)
    }

    @Test fun metadataKeysAndForms() {
        val g = GenSettings(bpm = "12", keyScale = "C# minor", timeSignature = "6/8", vocalLanguage = "ja", steps = "500")
        val o = Workspace(gen = g, lyrics = "[Instrumental]").toRequest().toAceRequest("", "")
        assertEquals(30, o["bpm"]!!.jsonPrimitive.int)              // LM only knows 30..300
        assertEquals("C# minor", o["keyscale"]!!.jsonPrimitive.content)
        assertEquals("6", o["timesignature"]!!.jsonPrimitive.content)
        assertEquals("ja", o["vocal_language"]!!.jsonPrimitive.content)
        assertEquals(100, o["inference_steps"]!!.jsonPrimitive.int) // server cap
        assertEquals("[Instrumental]", o["lyrics"]!!.jsonPrimitive.content)
        val empty = Workspace(lyrics = "").toRequest().toAceRequest("", "")
        assertEquals("", empty["lyrics"]!!.jsonPrimitive.content)  // "" = LM writes lyrics
    }

    @Test fun migrationClearsStaleDefaults() {
        val old = GenSettings(steps = "8", guidance = "7.0", version = 1)
        val m = GenSettings.migrate(old, turboDit = true)
        assertEquals("", m.steps); assertEquals("", m.guidance); assertEquals(GenSettings.CURRENT_VERSION, m.version)
        val sftKeeps = GenSettings.migrate(GenSettings(guidance = "5", version = 1), turboDit = false)
        assertEquals("5", sftKeeps.guidance)
        val turboHigh = GenSettings.migrate(GenSettings(guidance = "3", version = 1), turboDit = true)
        assertEquals("", turboHigh.guidance)
        val already = GenSettings(steps = "8", version = GenSettings.CURRENT_VERSION)
        assertEquals("8", GenSettings.migrate(already, true).steps)   // runs once only
    }
}
