package io.github.uni404x64.synthkit404.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.withSign

/**
 * The listening master of acemusic patch 0008 (master.h), in Kotlin: the song to -16 LUFS
 * (BS.1770 gated, 48 kHz), then a 4x oversampled exponential knee above -2 dBFS.
 */
object Master {
    const val RATE = 48000
    private const val HOP = RATE / 10
    const val LUFS = -16.0
    private const val OVER = 4
    private const val HALF = 135
    private const val TAPS = 2 * HALF + 1

    /** Integrated loudness in LUFS, null for silence. */
    fun loudness(side: List<FloatArray>): Double? {
        val sos = arrayOf(
            doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585),
            doubleArrayOf(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621),
        )
        val n = side[0].size
        if (n == 0) return null
        val padded = max(n, 4 * HOP)
        val hops = padded / HOP
        val energy = DoubleArray(hops)
        for (c in side.indices) {
            val z = Array(2) { DoubleArray(2) }
            val x = side[c]
            var i = 0
            while (i < n && i < hops * HOP) {
                var v = x[i].toDouble()
                for (s in 0..1) {
                    val k = sos[s]
                    val y = k[0] * v + z[s][0]
                    z[s][0] = k[1] * v - k[3] * y + z[s][1]
                    z[s][1] = k[2] * v - k[4] * y
                    v = y
                }
                energy[i / HOP] += v * v / HOP
                i++
            }
        }
        val blocks = ArrayList<Double>()
        var sum = 0.0
        val abs = 10.0.pow((-70.0 + 0.691) / 10.0)
        for (i in 0..hops - 4) {
            val e = 0.25 * (energy[i] + energy[i + 1] + energy[i + 2] + energy[i + 3])
            if (e > abs) { blocks += e; sum += e }
        }
        if (blocks.isEmpty()) return null
        val gate = sum / blocks.size * 0.1
        var gated = 0.0; var count = 0
        for (e in blocks) if (e >= gate) { gated += e; count++ }
        return -0.691 + 10.0 * log10(gated / count)
    }

    fun gain(side: List<FloatArray>): Double = loudness(side)?.let { 10.0.pow((LUFS - it) / 20.0) } ?: 1.0

    private val fir = FloatArray(TAPS) { i ->
        val phase = (i - HALF) * (0.95 / OVER)
        val edge = max(-32.0, min(32.0, phase))
        val window = cos(edge * PI / 64.0)
        val sinc = if (phase == 0.0) 1.0 else sin(PI * phase) / (PI * phase)
        (sinc * window * window * (0.95 / OVER)).toFloat()
    }
    private const val REACH = HALF / OVER + 1
    private const val WIDTH = 2 * REACH + 1
    private val taps = Array(OVER) { p ->
        FloatArray(WIDTH) { jj ->
            val at = OVER * (jj - REACH) - p + HALF
            if (at in 0 until TAPS) fir[at] * OVER else 0f
        }
    }

    /**
     * Gain, then the knee, in place on one channel, for samples [start, stop) (the C++ code's
     * one-second blocks; each block reads its neighbours, so blocks can run side by side).
     * [input] is the channel with the gain already applied, [x] receives the result.
     */
    fun kneeBlock(input: FloatArray, x: FloatArray, start: Int, stop: Int): Int {
        val threshold = 10.0.pow(-0.01 / 20.0).toFloat()
        val knee = 10.0.pow(-2.0 / 20.0).toFloat()
        val room = threshold - knee
        val n = input.size
        val pad = HALF / OVER + 1 + REACH
        val lead = pad - REACH
        val rows = stop - start + 2 * lead
        val up = FloatArray(rows * OVER)
        var rounded = 0
        // in_padded[k] = input[k - pad]
        fun at(k: Int): Float { val i = k - pad; return if (i in 0 until n) input[i] else 0f }
        for (r in 0 until rows) {
            val base = start + r
            for (p in 0 until OVER) {
                var v = 0f
                val t = taps[p]
                for (j in 0 until WIDTH) v += at(base + j) * t[j]
                val inside = start + r >= lead && start + r - lead < n
                val m = abs(v)
                if (m > knee) {
                    v = (threshold - room * exp(-(m - knee) / room)).withSign(v)
                    if (inside && r >= lead && r < rows - lead) rounded++
                }
                up[r * OVER + p] = if (inside) v else 0f
            }
        }
        for (i in start until stop) {
            val src = (i - start + lead) * OVER - HALF
            var v = 0f
            for (j in 0 until TAPS) { val k = src + j; if (k in up.indices) v += up[k] * fir[j] }
            x[i] = max(-1f, min(1f, v))
        }
        return rounded
    }

    /** Master a stereo song in place; returns a one-line summary for the log. */
    fun song(side: List<FloatArray>, parallel: (List<() -> Int>) -> List<Int> = { jobs -> jobs.map { it() } }): String {
        for (c in side) for (i in c.indices) if (!(abs(c[i]) <= 32f)) c[i] = 0f
        val before = side.maxOf { peak(it) }
        val g = gain(side).toFloat()
        val jobs = ArrayList<() -> Int>()
        val sources = side.map { ch -> FloatArray(ch.size) { ch[it] * g } }
        for (c in side.indices) {
            var s = 0
            while (s < side[c].size) {
                val start = s; val stop = min(side[c].size, s + RATE)
                jobs += { kneeBlock(sources[c], side[c], start, stop) }
                s = stop
            }
        }
        val rounded = parallel(jobs).sum()
        val total = max(side[0].size, 1).toDouble() * side.size * OVER
        return "[Master] peak %.3f, gain %+.1f dB to %.0f LUFS, peak %.3f, %.3f%% rounded by the limiter".format(
            before, 20.0 * log10(g.toDouble()), LUFS, side.maxOf { peak(it) }, 100.0 * rounded / total)
    }
}

fun peak(x: FloatArray): Float { var p = 0f; for (v in x) { val a = abs(v); if (a > p) p = a }; return p }
