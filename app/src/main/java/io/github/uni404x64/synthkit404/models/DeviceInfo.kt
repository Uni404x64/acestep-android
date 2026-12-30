package io.github.uni404x64.synthkit404.models

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** What the Models screen shows about the phone, and the RAM tier for recommendations. */
data class DeviceInfo(val soc: String, val ramGb: Int, val npu: Boolean) {
    val pill: String get() = listOfNotNull(soc, "$ramGb GB RAM", "Hexagon NPU".takeIf { npu }).joinToString(" · ")

    companion object {
        /** Retail RAM sizes; Android reports less than the box says. */
        val RAM_TIERS = listOf(2, 3, 4, 6, 8, 12, 16, 24, 32)

        /** Round a reported total UP to the next retail size, so a 16 GB phone never reads as 12. */
        fun roundUpToTier(bytes: Long): Int {
            val gb = bytes / 1_073_741_824.0
            return RAM_TIERS.firstOrNull { it >= gb - 0.05 } ?: kotlin.math.ceil(gb).toInt()
        }

        private val SOCS = mapOf(
            "SM8850" to "Snapdragon 8 Elite Gen 5",
            "SM8750" to "Snapdragon 8 Elite",
            "SM8735" to "Snapdragon 8s Gen 4",
            "SM8650" to "Snapdragon 8 Gen 3",
            "SM8635" to "Snapdragon 8s Gen 3",
            "SM8550" to "Snapdragon 8 Gen 2",
            "SM8475" to "Snapdragon 8+ Gen 1",
            "SM8450" to "Snapdragon 8 Gen 1",
            "SM8350" to "Snapdragon 888",
            "SM7675" to "Snapdragon 7+ Gen 3",
            "SM7550" to "Snapdragon 7 Gen 3",
            "SM7475" to "Snapdragon 7+ Gen 2",
            "SM7450" to "Snapdragon 7 Gen 1",
            "SM6450" to "Snapdragon 6 Gen 1",
            "GS101" to "Google Tensor",
            "GS201" to "Google Tensor G2",
            "ZUMA" to "Google Tensor G3",
            "ZUMAPRO" to "Google Tensor G4",
            "LAGUNA" to "Google Tensor G5",
            "MT6989" to "Dimensity 9300",
            "MT6991" to "Dimensity 9400",
            "MT6985" to "Dimensity 9200",
            "MT6897" to "Dimensity 8300",
            "S5E9945" to "Exynos 2400",
            "S5E9955" to "Exynos 2500",
            "S5E9925" to "Exynos 2200",
        )

        /** Friendly chip name, or the raw code when it isn't in the table. */
        fun socName(code: String): String {
            val c = code.trim()
            if (c.isEmpty() || c.equals("unknown", true)) return "Unknown chip"
            val key = c.uppercase().replace(" ", "")
            return SOCS[key] ?: SOCS.entries.firstOrNull { key.startsWith(it.key) }?.value ?: c
        }

        fun read(context: Context, npu: Boolean): DeviceInfo {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val ram = if (Build.VERSION.SDK_INT >= 34 && mi.advertisedMem > 0) {
                Math.round(mi.advertisedMem / 1_073_741_824.0).toInt()
            } else {
                roundUpToTier(mi.totalMem)
            }
            val code = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE
            return DeviceInfo(socName(code ?: ""), ram, npu)
        }
    }
}
