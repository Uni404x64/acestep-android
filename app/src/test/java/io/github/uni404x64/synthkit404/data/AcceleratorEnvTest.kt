package io.github.uni404x64.synthkit404.data

import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import io.github.uni404x64.synthkit404.engine.EngineEnv
import io.github.uni404x64.synthkit404.engine.VaeDevice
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
        assertEquals("VAE=CPU,VAE-Enc=CPU", e["ACE_STAGE_DEVICES"])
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

    @Test fun stageDevicesCombine() {
        fun st(s: EngineSettings) = env(s)["ACE_STAGE_DEVICES"]
        assertEquals("LM=CPU,VAE=CPU,VAE-Enc=CPU", st(EngineSettings(backend = Backend.HEXAGON, lmOnCpu = true)))
        assertEquals("LM=CPU", st(EngineSettings(backend = Backend.OPENCL, lmOnCpu = true, vaeDevice = VaeDevice.SAME)))
        assertFalse(env(EngineSettings(backend = Backend.HEXAGON, vaeDevice = VaeDevice.SAME)).containsKey("ACE_STAGE_DEVICES"))
        // CPU backend: everything is already on the CPU.
        assertFalse(env(EngineSettings(backend = Backend.CPU, lmOnCpu = true)).containsKey("ACE_STAGE_DEVICES"))
        // Hybrid: NPU DiT + Vulkan VAE.
        assertEquals(
            "LM=CPU,VAE=Vulkan0,VAE-Enc=Vulkan0",
            st(EngineSettings(backend = Backend.HEXAGON, lmOnCpu = true, vaeDevice = VaeDevice.VULKAN)),
        )
        // Vulkan engine + Vulkan VAE is just "same".
        assertFalse(env(EngineSettings(backend = Backend.VULKAN, vaeDevice = VaeDevice.VULKAN)).containsKey("ACE_STAGE_DEVICES"))
    }

    @Test fun launchBackendsAddVulkanForVulkanVae() {
        assertEquals(setOf(Backend.HEXAGON, Backend.VULKAN),
            EngineEnv.launchBackends(EngineSettings(backend = Backend.HEXAGON, vaeDevice = VaeDevice.VULKAN)))
        assertEquals(setOf(Backend.HEXAGON), EngineEnv.launchBackends(EngineSettings(backend = Backend.HEXAGON)))
        assertEquals("HTP0", Backend.HEXAGON.ggmlDevice)
        assertEquals("GPUOpenCL", Backend.OPENCL.ggmlDevice)
        assertEquals(null, Backend.CPU.ggmlDevice)
    }

    @Test fun extraEnvParsing() {
        val p = EngineEnv.parseExtraEnv(
            "GGML_VK_SERIALIZE_SUBMISSIONS=1\nGGML_VK_MAX_NODES_PER_SUBMIT=1 ; GGML_VK_DISABLE_FUSION\n" +
                "ACE_STAGE_DEVICES=VAE=CPU,LM=CPU LD_LIBRARY_PATH=/x lowercase=1",
        )
        assertEquals("1", p.vars["GGML_VK_SERIALIZE_SUBMISSIONS"])
        assertEquals("1", p.vars["GGML_VK_MAX_NODES_PER_SUBMIT"])
        assertEquals("1", p.vars["GGML_VK_DISABLE_FUSION"]) // bare key = 1
        assertEquals("VAE=CPU,LM=CPU", p.vars["ACE_STAGE_DEVICES"])
        assertEquals(listOf("LD_LIBRARY_PATH=/x", "lowercase=1"), p.rejected)
    }

    @Test fun extraEnvOverridesAndAppliesOnCpuToo() {
        val e = env(EngineSettings(backend = Backend.HEXAGON, extraEnv = "GGML_HEXAGON_OPLOWER=1 GGML_VK_DISABLE_F16=1"))
        assertEquals("1", e["GGML_HEXAGON_OPLOWER"]) // fp32 default would say 0
        assertEquals("1", e["GGML_VK_DISABLE_F16"])
        assertEquals("1", env(EngineSettings(backend = Backend.CPU, extraEnv = "GGML_VK_DISABLE_F16=1"))["GGML_VK_DISABLE_F16"])
        assertFalse(env(EngineSettings(backend = Backend.CPU)).containsKey("GGML_VK_DISABLE_F16"))
    }
}
