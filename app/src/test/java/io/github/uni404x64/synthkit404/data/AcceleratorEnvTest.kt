package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import io.github.uni404x64.synthkit404.engine.EngineEnv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AcceleratorEnvTest {
    private fun env(s: EngineSettings) = EngineEnv.acceleratorEnv(s)

    @Test fun defaultHexagonIsFp16HmxWithFp32Activations() {
        assertEquals("fp32", EngineDefaults.HEXAGON_PRECISION)
        val e = env(EngineSettings(backend = Backend.HEXAGON))
        assertEquals("2", e["GGML_HEXAGON_MM_SELECT"])
        assertEquals("2", e["GGML_HEXAGON_FA_SELECT"])
        assertEquals("0", e["GGML_HEXAGON_OPLOWER"])
        assertEquals("VAE,VAE-Enc", e["ACE_CPU_STAGES"])
    }

    @Test fun precisionMapping() {
        fun t(p: String) = env(EngineSettings(backend = Backend.HEXAGON, hexagonPrecision = p)).let {
            Triple(it["GGML_HEXAGON_MM_SELECT"], it["GGML_HEXAGON_FA_SELECT"], it["GGML_HEXAGON_OPLOWER"])
        }
        assertEquals(Triple("3", "3", "1"), t("int8"))
        assertEquals(Triple("2", "2", "1"), t("fp16"))
        assertEquals(Triple("2", "2", "0"), t("fp32"))
        assertEquals(Triple("1", "1", "0"), t("hvx"))
    }

    @Test fun cpuStagesCombine() {
        assertEquals("LM,VAE,VAE-Enc", env(EngineSettings(backend = Backend.HEXAGON, lmOnCpu = true))["ACE_CPU_STAGES"])
        assertEquals("LM", env(EngineSettings(backend = Backend.OPENCL, lmOnCpu = true, vaeOnCpu = false))["ACE_CPU_STAGES"])
        assertFalse(env(EngineSettings(backend = Backend.HEXAGON, vaeOnCpu = false)).containsKey("ACE_CPU_STAGES"))
        // CPU backend: everything is already on the CPU.
        assertFalse(env(EngineSettings(backend = Backend.CPU, lmOnCpu = true)).containsKey("ACE_CPU_STAGES"))
    }
}
