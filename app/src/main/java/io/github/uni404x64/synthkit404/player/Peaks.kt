package io.github.uni404x64.synthkit404.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Waveform peaks for the scrubber: the track is decoded once with
 * MediaCodec, folded into [BUCKETS] peak values (0..1), and cached next to
 * it as peaks.txt so the next open is instant.
 */
object Peaks {
    const val BUCKETS = 160

    /** Peaks for the player sheet's bigger waveform. */
    const val HI_RES = 480

    suspend fun load(audio: File, buckets: Int = BUCKETS): FloatArray? = withContext(Dispatchers.IO) {
        val cache = File(audio.parentFile, if (buckets == BUCKETS) "peaks.txt" else "peaks-$buckets.txt")
        cache.takeIf { it.exists() }?.readText()?.split(',')?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == buckets }?.let { return@withContext it.toFloatArray() }
        val peaks = runCatching { decode(audio, buckets) }.getOrNull() ?: return@withContext null
        runCatching { cache.writeText(peaks.joinToString(",") { "%.3f".format(java.util.Locale.ROOT, it) }) }
        peaks
    }

    private fun decode(f: File, n: Int): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(f.absolutePath)
            val ti = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(ti)
            val fmt = ex.getTrackFormat(ti)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val totalFrames = (durUs * rate / 1_000_000L).coerceAtLeast(1L)
            val c = MediaCodec.createDecoderByType(mime).also { codec = it }
            c.configure(fmt, null, null, 0)
            c.start()
            val peaks = FloatArray(n)
            val info = MediaCodec.BufferInfo()
            var frames = 0L
            var inputDone = false
            var isFloat = false
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone && ++idle > 300) break // decoder never flagged EOS
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    isFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val out = c.getOutputBuffer(oi)!!.order(ByteOrder.LITTLE_ENDIAN)
                    out.position(info.offset)
                    out.limit(info.offset + info.size)
                    if (isFloat) {
                        val fb = out.asFloatBuffer()
                        val count = fb.remaining()
                        for (i in 0 until count) {
                            val b = (((frames + i / channels) * n) / totalFrames).toInt().coerceIn(0, n - 1)
                            peaks[b] = max(peaks[b], abs(fb.get(i)))
                        }
                        frames += count / channels
                    } else {
                        val sb = out.asShortBuffer()
                        val count = sb.remaining()
                        for (i in 0 until count) {
                            val b = (((frames + i / channels) * n) / totalFrames).toInt().coerceIn(0, n - 1)
                            peaks[b] = max(peaks[b], abs(sb.get(i).toInt()) / 32768f)
                        }
                        frames += count / channels
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            val top = peaks.maxOrNull()?.takeIf { it > 0f } ?: return peaks
            for (i in peaks.indices) peaks[i] = (peaks[i] / top).coerceIn(0f, 1f)
            return peaks
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }
}
