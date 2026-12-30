package io.github.uni404x64.synthkit404.models

/** The four model roles ace-server needs, told apart by file name. */
enum class ModelRole(val label: String) {
    TEXT_ENCODER("Text encoder"),
    LM("Language model"),
    DIT("DiT (music)"),
    VAE("VAE (audio decoder)");

    companion object {
        fun of(fileName: String): ModelRole? = when {
            fileName.startsWith("Qwen3-Embedding") -> TEXT_ENCODER
            fileName.startsWith("acestep-5Hz-lm") -> LM
            fileName.startsWith("acestep-v15") -> DIT
            fileName.startsWith("vae") -> VAE
            else -> null
        }

        /** From the GGUF's general.architecture, as ace-server sorts files (model-registry.h). */
        fun ofArch(arch: String?): ModelRole? = when (arch) {
            "acestep-text-enc" -> TEXT_ENCODER
            "acestep-lm" -> LM
            "acestep-dit" -> DIT
            "acestep-vae" -> VAE
            else -> null
        }
    }
}

/** [url] null = the built-in repo's resolve URL for [name]. */
data class RemoteFile(val name: String, val size: Long, val sha256: String?, val url: String? = null) {
    val role: ModelRole? get() = ModelRole.of(name)
}

/**
 * The full Serveurperso/ACE-Step-1.5-GGUF catalog as variants and quants,
 * plus the per-model rules (recommendations, RAM warning, the 2B
 * sftturbo50 schedule fix). Pure Kotlin, no Android or network.
 */
object ModelVariants {

    /** One model family; the quant is the last "-XXX" token of its file names. */
    data class Variant(
        val base: String,          // file name without "-<quant>.gguf"
        val label: String,
        val group: Group,
        /** What the repo had when this build was made, used only while offline. */
        val fallbackQuants: List<String>,
        val more: Boolean = false, // tucked behind "More variants"
    )

    enum class Group(val label: String, val role: ModelRole?) {
        CORE("Core (text encoder + VAE)", null),
        LM("Songwriter LM", ModelRole.LM),
        DIT("DiT 2B", ModelRole.DIT),
        DIT_XL("DiT 4B XL", ModelRole.DIT),
    }

    private val Q_DIT = listOf("Q4_K_M", "Q5_K_M", "Q6_K", "Q8_0", "BF16")

    val VARIANTS: List<Variant> = listOf(
        Variant("Qwen3-Embedding-0.6B", "Text encoder 0.6B", Group.CORE, listOf("Q8_0", "BF16")),
        Variant("vae", "VAE", Group.CORE, listOf("BF16")),
        Variant("acestep-5Hz-lm-0.6B", "0.6B", Group.LM, listOf("Q8_0", "BF16")),
        Variant("acestep-5Hz-lm-1.7B", "1.7B", Group.LM, listOf("Q8_0", "BF16")),
        Variant("acestep-5Hz-lm-4B", "4B", Group.LM, listOf("Q5_K_M", "Q6_K", "Q8_0", "BF16")),
        Variant("acestep-v15-turbo", "turbo", Group.DIT, Q_DIT),
        Variant("acestep-v15-sftturbo50", "sftturbo50", Group.DIT, listOf("Q8_0", "BF16")),
        Variant("acestep-v15-sft", "sft", Group.DIT, Q_DIT),
        Variant("acestep-v15-base", "base", Group.DIT, Q_DIT),
        Variant("acestep-v15-turbo-shift1", "turbo-shift1", Group.DIT, Q_DIT, more = true),
        Variant("acestep-v15-turbo-shift3", "turbo-shift3", Group.DIT, Q_DIT, more = true),
        Variant("acestep-v15-turbo-continuous", "turbo-continuous", Group.DIT, Q_DIT, more = true),
        Variant("acestep-v15-xl-turbo", "xl-turbo", Group.DIT_XL, Q_DIT),
        Variant("acestep-v15-xl-sftturbo50", "xl-sftturbo50", Group.DIT_XL, Q_DIT),
        Variant("acestep-v15-xl-sft", "xl-sft", Group.DIT_XL, Q_DIT),
        Variant("acestep-v15-xl-base", "xl-base", Group.DIT_XL, Q_DIT),
    )

    private val QUANT = Regex("""-((?:I?Q\d+(?:_[0-9KSML]+)*)|BF16|F16|F32)\.gguf$""", RegexOption.IGNORE_CASE)

    /** "acestep-v15-turbo-Q5_K_M.gguf" -> ("acestep-v15-turbo", "Q5_K_M"); null if it has no quant token. */
    fun split(fileName: String): Pair<String, String>? {
        val m = QUANT.find(fileName) ?: return null
        return fileName.substring(0, m.range.first) to m.groupValues[1].uppercase()
    }

    fun fileName(base: String, quant: String) = "$base-$quant.gguf"

    /** Quant order for the pills: smallest first, BF16/F16/F32 last. */
    fun quantRank(q: String): Int {
        val u = q.uppercase()
        if (u == "BF16" || u == "F16" || u == "F32") return 1000 + u.length
        val bits = Regex("""\d+""").find(u)?.value?.toIntOrNull() ?: 99
        return bits * 10 + when { u.endsWith("_S") -> 1; u.endsWith("_M") -> 2; u.endsWith("_L") -> 3; else -> 4 }
    }

    /**
     * The quants of [v] that really exist: from the live file list when we
     * have it (so a missing quant is never offered), else the built-in list.
     */
    fun quants(v: Variant, live: List<RemoteFile>?): List<String> =
        (live?.mapNotNull { f -> split(f.name)?.takeIf { it.first == v.base }?.second } ?: v.fallbackQuants)
            .distinct().sortedBy(::quantRank)

    /** Live files that no variant above claims (new families show up here). */
    fun unlisted(live: List<RemoteFile>): List<RemoteFile> {
        val bases = VARIANTS.map { it.base }.toSet()
        return live.filter { f -> split(f.name)?.first !in bases }
    }

    fun isFullPrecision(quant: String) = quant.uppercase() in setOf("BF16", "F16", "F32")

    /**
     * The 2B sftturbo50 GGUF lacks acestep.is_turbo, so ace-server would run it
     * with the base/sft auto schedule (50 steps, shift 1.0). The XL one is
     * flagged correctly, and plain sft really is a 50-step model.
     */
    fun needsTurboSchedule(ditFile: String): Boolean =
        ditFile.substringAfterLast('/').startsWith("acestep-v15-sftturbo50-")

    /** Recommendation tier from the phone's advertised RAM. */
    enum class RamTier { SMALL, MID, LARGE }

    fun tier(ramGb: Int): RamTier = when {
        ramGb <= 8 -> RamTier.SMALL
        ramGb < 16 -> RamTier.MID
        else -> RamTier.LARGE
    }

    /** File names that get a "Recommended" badge, from files that exist in the repo. */
    fun recommended(ramGb: Int): Set<String> {
        val core = setOf("Qwen3-Embedding-0.6B-Q8_0.gguf", "vae-BF16.gguf")
        return core + when (tier(ramGb)) {
            RamTier.SMALL -> setOf("acestep-5Hz-lm-0.6B-Q8_0.gguf", "acestep-5Hz-lm-1.7B-Q8_0.gguf", "acestep-v15-turbo-Q5_K_M.gguf")
            RamTier.MID -> setOf("acestep-5Hz-lm-1.7B-Q8_0.gguf", "acestep-v15-xl-sftturbo50-Q5_K_M.gguf",
                "acestep-v15-sftturbo50-Q8_0.gguf", "acestep-v15-turbo-Q8_0.gguf")
            RamTier.LARGE -> setOf("acestep-5Hz-lm-4B-Q6_K.gguf", "acestep-5Hz-lm-1.7B-Q8_0.gguf",
                "acestep-v15-xl-sftturbo50-Q6_K.gguf", "acestep-v15-xl-sftturbo50-Q8_0.gguf")
        }
    }

    /**
     * Soft warning only, never a block. The engine loads one model at a time
     * (no --keep-loaded), so the test is one file against the RAM tier: more
     * than about 30% of it on top of Android and the other apps is tight.
     */
    fun tightForRam(sizeBytes: Long, ramGb: Int): Boolean =
        ramGb > 0 && sizeBytes > ramGb * 1_073_741_824L * 3 / 10

}
