package io.github.uni404x64.synthkit404.engine

import java.io.File
import java.io.IOException

/**
 * The hybrid renderer: ACE Music Flash writes a song's 25 Hz music codes, and audio.cpp's
 * YuE2 (Apache-2.0, built as libaudiocpp_cli.so) renders those codes to audio with the
 * person's own YuE2 GGUFs. The codes are what Flash saves in every replay (music_tokens):
 * integers in [0, 32768), 25 per second, the same code space audio.cpp feeds YuE2
 * (its ace_music_yue2 pipeline, semantic.json).
 */
object Hybrid {
    const val SEMANTIC_FILE = "semantic.json"
    const val RENDERER_NATIVE = "native"
    const val RENDERER_HYBRID = "hybrid"
    const val STEPS_DEFAULT = 12
    const val STEPS_MIN = 6
    const val STEPS_MAX = 32
    const val GUIDANCE_DEFAULT = 1.0f
    const val GUIDANCE_MIN = 0.5f
    const val GUIDANCE_MAX = 3.0f

    /** What audio.cpp's YuE2 needs beside the main GGUF (unless that GGUF carries them). */
    val SIDECARS = listOf("yue2-model-config.json", "yue2-generation-config.json", "yue2-qwen.tiktoken", "yue2-vae-config.json")

    /** Flash's music_tokens ("1,2,3") as semantic.json ([1,2,3]); null when there are none or one is out of range. */
    fun semanticJson(musicTokens: String): String? {
        val codes = musicTokens.split(',', ' ', '\n', '\r', '\t').filter { it.isNotBlank() }.map { it.trim().toIntOrNull() ?: return null }
        if (codes.isEmpty() || codes.any { it !in 0 until 32768 }) return null
        return codes.joinToString(",", "[", "]")
    }

    /** Seconds of music in a codes string: 25 codes a second. */
    fun seconds(musicTokens: String): Double = musicTokens.count { it == ',' }.let { if (musicTokens.isBlank()) 0 else it + 1 } / 25.0

    /**
     * The person's YuE2 files: [dir] holds the acoustic renderer GGUF and the VAE GGUF,
     * [dir]/sidecars the configs and tokenizer, the layout audio.cpp reads.
     */
    class Models(val dir: File) {
        val sidecarDir get() = File(dir, "sidecars")

        fun ggufs(): List<File> = dir.listFiles().orEmpty().filter { it.isFile && it.name.lowercase().endsWith(".gguf") }.sortedBy { it.name }

        /** The VAE: a GGUF with "vae" in its name. */
        fun vae(): File? = ggufs().firstOrNull { isVaeName(it.name) }

        /** The acoustic renderer (AR/NAR) GGUF: any other GGUF. */
        fun main(): File? = ggufs().firstOrNull { !isVaeName(it.name) }

        fun missingSidecars(): List<String> = SIDECARS.filter { !File(sidecarDir, it).isFile }

        /** A single-file export (RS-FTW and the like) carries its VAE, configs and tokenizer inside. */
        fun standalone(): Boolean = main() != null && vae() == null && missingSidecars().size == SIDECARS.size

        val ready: Boolean get() = main() != null && (standalone() || (vae() != null && missingSidecars().isEmpty()))

        /** What's still missing, in words; empty when [ready]. */
        fun missing(): List<String> = buildList {
            if (main() == null) add("the acoustic renderer GGUF")
            if (main() != null && !standalone()) {
                if (vae() == null) add("the VAE GGUF")
                missingSidecars().forEach { add(it) }
            }
        }

        /** "f32" or "f16" from the VAE's name, as the status line shows it. */
        fun vaePrecision(): String? = vae()?.name?.lowercase()?.let { n -> listOf("f32", "f16", "bf16", "q8_0").firstOrNull { it in n } }

        /** Where an imported file goes: GGUFs in the folder, configs and the tokenizer in sidecars/. */
        fun targetFor(name: String): File? {
            val clean = name.substringAfterLast('/').replace(Regex("""[^\w.\-]"""), "_")
            val lower = clean.lowercase()
            return when {
                lower.endsWith(".gguf") -> File(dir, clean)
                lower.endsWith(".json") || lower.endsWith(".tiktoken") -> File(sidecarDir, clean)
                else -> null
            }
        }

        fun delete(f: File) { if (f.canonicalPath.startsWith(dir.canonicalPath)) f.delete() }

        companion object {
            fun isVaeName(n: String) = "vae" in n.lowercase()
        }
    }

    /** The CLI arguments of one YuE2 render of [semantic] (complete codes: CoT off, no sampling). */
    fun command(
        binary: File, models: Models, semantic: File, out: File,
        caption: String, lyrics: String, seed: Long, steps: Int, guidance: Float, threads: Int,
    ): List<String> = buildList {
        val main = models.main() ?: throw IOException("No acoustic renderer GGUF")
        add(binary.absolutePath)
        add("--task"); add("gen")
        add("--family"); add("yue2")
        if (models.standalone()) {
            add("--model"); add(main.absolutePath)
        } else {
            add("--model"); add(models.dir.absolutePath)
            // component paths are relative to --model
            add("--session-option"); add("yue2.model_gguf=${main.name}")
            models.vae()?.let { add("--session-option"); add("yue2.vae_gguf=${it.name}") }
        }
        add("--backend"); add("cpu")
        add("--threads"); add(threads.coerceIn(1, 16).toString())
        add("--lyrics"); add(lyrics)
        add("--request-option"); add("style=${caption.ifBlank { "music" }}")
        add("--request-option"); add("cot=off")
        add("--request-option"); add("semantic_codes_file=${semantic.absolutePath}")
        add("--request-option"); add("num_inference_steps=${steps.coerceIn(STEPS_MIN, STEPS_MAX)}")
        add("--request-option"); add("guidance_scale=${"%.2f".format(java.util.Locale.ROOT, guidance.coerceIn(GUIDANCE_MIN, GUIDANCE_MAX))}")
        add("--seed"); add((seed.coerceAtLeast(0) % Long.MAX_VALUE).toString())
        add("--out"); add(out.absolutePath)
        add("--log")
    }

    /** The app's stage for an audio.cpp log line, or null when the line doesn't move it. */
    fun stageOf(line: String): String? = when {
        "yue2.ar.init_ms" in line -> RENDERING
        "yue2.nar.init_ms" in line -> RENDERING
        "yue2.nar_ms" in line -> DECODING
        "yue2.vae.init_ms" in line -> null
        "yue2.vae_decode_ms" in line -> SAVING
        else -> null
    }

    const val COMPOSING = "Generating 25 Hz plan and codes"
    const val UNLOADING = "Unloading the Flash LM"
    const val LOADING = "Loading the acoustic renderer"
    const val RENDERING = "Rendering audio"
    const val DECODING = "Decoding VAE"
    const val SAVING = "Saving the file"

    /** MemAvailable from /proc/meminfo in MB, for the log around the handoff. */
    fun memAvailableMb(): Long? = runCatching {
        File("/proc/meminfo").readLines().firstOrNull { it.startsWith("MemAvailable:") }
            ?.split(Regex("\\s+"))?.getOrNull(1)?.toLong()?.div(1024)
    }.getOrNull()

    /** The hybrid take's name in the Library. */
    fun title(title: String): String = title.trim().ifEmpty { "Untitled" }.take(70).let { if (it.endsWith("(Hybrid)")) it else "$it (Hybrid)" }
}
