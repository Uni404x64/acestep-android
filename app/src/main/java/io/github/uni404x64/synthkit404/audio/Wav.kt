package io.github.uni404x64.synthkit404.audio

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Decoded audio: one float array per channel, -1..1. */
class Pcm(val rate: Int, val channels: List<FloatArray>) {
    val frames: Int get() = channels.firstOrNull()?.size ?: 0
    val seconds: Double get() = frames.toDouble() / rate

    /** Stereo: mono is copied to both sides, more than two channels keep the first two. */
    fun stereo(): Pcm = when (channels.size) {
        2 -> this
        1 -> Pcm(rate, listOf(channels[0], channels[0].copyOf()))
        0 -> throw IOException("The audio file has no channels")
        else -> Pcm(rate, channels.take(2))
    }
}

object Wav {
    /** PCM 16, 24 or 32 bit integer, or 32 / 64 bit float WAV. */
    fun read(f: File): Pcm {
        val bytes = f.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 12 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") throw IOException("Not a WAV file: ${f.name}")
        var pos = 12
        var format = 0; var channels = 0; var rate = 0; var bits = 0
        var dataOff = -1; var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            var len = b.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                format = b.getShort(body).toInt() and 0xffff
                channels = b.getShort(body + 2).toInt()
                rate = b.getInt(body + 4)
                bits = b.getShort(body + 14).toInt()
                if (format == 0xFFFE && len >= 26) format = b.getShort(body + 24).toInt() and 0xffff
            } else if (id == "data") {
                // a streamed WAV can say 0 or -1: take the rest of the file
                if (len <= 0 || body + len > bytes.size) len = bytes.size - body
                dataOff = body; dataLen = len
                break
            }
            pos = body + len + (len and 1)
        }
        if (dataOff < 0 || channels <= 0 || rate <= 0) throw IOException("Unreadable WAV: ${f.name}")
        val step = bits / 8
        val frames = dataLen / (step * channels)
        val out = List(channels) { FloatArray(frames) }
        var p = dataOff
        for (i in 0 until frames) for (c in 0 until channels) {
            out[c][i] = when {
                format == 3 && bits == 32 -> b.getFloat(p)
                format == 3 && bits == 64 -> b.getDouble(p).toFloat()
                bits == 16 -> b.getShort(p) / 32768f
                bits == 24 -> ((bytes[p].toInt() and 0xff) or ((bytes[p + 1].toInt() and 0xff) shl 8) or (bytes[p + 2].toInt() shl 16)) / 8388608f
                bits == 32 -> b.getInt(p) / 2147483648f
                bits == 8 -> ((bytes[p].toInt() and 0xff) - 128) / 128f
                else -> throw IOException("Unsupported WAV: $bits bit, format $format")
            }
            p += step
        }
        return Pcm(rate, out)
    }

    /** 16-bit PCM WAV (plays everywhere), written through a temp file. */
    fun write16(f: File, pcm: Pcm) {
        val ch = pcm.channels.size
        val frames = pcm.frames
        val dataLen = frames * ch * 2
        val tmp = File(f.parentFile, f.name + ".tmp")
        RandomAccessFile(tmp, "rw").use { raf ->
            raf.setLength(0)
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(ch.toShort()).putInt(pcm.rate)
                .putInt(pcm.rate * ch * 2).putShort((ch * 2).toShort()).putShort(16)
            h.put("data".toByteArray()).putInt(dataLen)
            raf.write(h.array())
            val block = 8192
            val buf = ByteBuffer.allocate(block * ch * 2).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < frames) {
                buf.clear()
                val n = minOf(block, frames - i)
                for (k in 0 until n) for (c in 0 until ch) {
                    val v = pcm.channels[c][i + k].coerceIn(-1f, 1f)
                    buf.putShort((v * 32767f).roundToInt().toShort())
                }
                raf.write(buf.array(), 0, n * ch * 2)
                i += n
            }
        }
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw IOException("Couldn't save ${f.name}") }
    }
}
