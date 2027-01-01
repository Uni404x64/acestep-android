package io.github.uni404x64.synthkit404.models

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads general.architecture from a GGUF header, without loading the file:
 * how ACE Music Flash files are told apart (acemusic-lm / -dit / -decoder /
 * hissyfilter), whatever they are named. The official Hissyfilter release is
 * a safetensors file: its header's tensor names give it "hissyfilter" too.
 */
object GgufInfo {
    enum class FlashSlot(val arch: String, val label: String, val optional: Boolean = false) {
        LM("acemusic-lm", "Language model"),
        DIT("acemusic-dit", "DiT"),
        DECODER("acemusic-decoder", "Audio decoder"),
        /** Hissyfilter, the de-hiss post filter: optional, shown only once a file is in the folder. */
        HISSY("hissyfilter", "De-hiss filter", optional = true),
    }

    const val HISSY_ARCH = "hissyfilter"

    /** A safetensors file that may be Hissyfilter's (the only safetensors the model folder takes). */
    fun isHissyName(name: String): Boolean = name.lowercase().let { it.endsWith(".safetensors") && it.contains("hissy") }

    /** A file the model folder lists: any GGUF, plus Hissyfilter's safetensors. */
    fun isModelFile(name: String): Boolean = name.endsWith(".gguf") || isHissyName(name)

    /** The name without its extension, for chips. */
    fun shortName(name: String): String = name.removeSuffix(".gguf").removeSuffix(".safetensors")

    /** Flash files that this app doesn't use (cover / tokenize / transcribe tools). */
    val FLASH_UNUSED = setOf("acemusic-encoder", "acemusic-tokenizer", "mert2", "sheetsage2")

    private val cache = ConcurrentHashMap<String, String>()

    fun slotOf(arch: String?): FlashSlot? = FlashSlot.entries.firstOrNull { it.arch == arch }

    /** Architecture of a GGUF file on disk, cached by path + size + mtime. "" when it isn't a GGUF. */
    fun architecture(f: File): String {
        val key = "${f.absolutePath}:${f.length()}:${f.lastModified()}"
        cache[key]?.let { return it }
        val a = runCatching { f.inputStream().buffered().use { architecture(it) } }.getOrNull().orEmpty()
        cache[key] = a
        return a
    }

    /** Architecture from the start of a GGUF stream; null when it isn't GGUF or has none. */
    fun architecture(input: InputStream): String? {
        val d = LittleEndian(DataInputStream(input))
        val magic = d.u32()
        if (magic != 0x46554747L) return safetensorsArch(magic, d) // "GGUF"
        val version = d.u32()
        if (version < 2 || version > 3) return null
        d.u64() // tensors
        val kvs = d.u64()
        for (i in 0 until minOf(kvs, 4096L)) {
            val key = d.str(1 shl 16)
            val type = d.u32().toInt()
            if (key == "general.architecture" && type == 8) return d.str(1 shl 12)
            d.skipValue(type)
        }
        return null
    }

    /**
     * A safetensors header (8-byte little-endian length, then JSON) that names
     * Hissyfilter's tensors: "hissyfilter". [low] is the length's first 4 bytes.
     */
    private fun safetensorsArch(low: Long, d: LittleEndian): String? {
        val len = low or (d.u32() shl 32)
        if (len < 2 || len > (1 shl 20)) return null
        val header = d.str(len)
        if (!header.startsWith("{")) return null
        val hissy = listOf("inp.weight", "out.weight", "blocks.0.norm.norm.weight", "blocks.0.conv.weight")
        return if (hissy.all { header.contains("\"$it\"") }) HISSY_ARCH else null
    }

    private class LittleEndian(private val d: DataInputStream) {
        fun u8(): Int = d.readUnsignedByte()
        fun u32(): Long {
            val b = ByteArray(4); d.readFully(b)
            return (b[0].toLong() and 0xff) or ((b[1].toLong() and 0xff) shl 8) or
                ((b[2].toLong() and 0xff) shl 16) or ((b[3].toLong() and 0xff) shl 24)
        }
        fun u64(): Long {
            val lo = u32(); val hi = u32()
            return lo or (hi shl 32)
        }
        fun skip(n: Long) {
            var left = n
            while (left > 0) {
                val k = d.skip(left)
                if (k <= 0) { d.readByte(); left-- } else left -= k
            }
        }
        fun str(max: Int): String {
            val n = u64()
            if (n < 0 || n > max) throw EOFException("string too long")
            return str(n)
        }
        fun str(n: Long): String {
            val b = ByteArray(n.toInt()); d.readFully(b)
            return String(b, Charsets.UTF_8)
        }
        fun skipValue(type: Int) {
            when (type) {
                0, 1, 7 -> skip(1)
                2, 3 -> skip(2)
                4, 5, 6 -> skip(4)
                10, 11, 12 -> skip(8)
                8 -> skip(u64())
                9 -> {
                    val t = u32().toInt()
                    val n = u64()
                    if (t == 8) repeat(n.toInt().coerceAtLeast(0)) { skip(u64()) }
                    else skip(n * when (t) { 0, 1, 7 -> 1; 2, 3 -> 2; 4, 5, 6 -> 4; else -> 8 })
                }
                else -> throw EOFException("unknown GGUF type $type")
            }
        }
    }
}
