package io.github.uni404x64.synthkit404.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.uni404x64.synthkit404.data.UiState
import io.github.uni404x64.synthkit404.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Animated background (Neural Net or Matrix Rain).
 *
 * Thermal guardrails:
 *  - at most ~30 frames per second;
 *  - frozen while a render runs (`paused`), and whenever the app isn't
 *    RESUMED (backgrounded, screen off): the frame loop simply stops;
 *  - "Keep it light" turns it off entirely.
 * The Background Blur slider is applied here, to this layer only; glass panels
 * are never blurred (that would blur their own text).
 */
@Composable
fun AnimatedBackground(ui: UiState, palette: Palette, paused: Boolean) {
    Box(Modifier.fillMaxSize().background(palette.bg)) {
        if (!ui.bgOn) return@Box
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val lState by lifecycle.currentStateAsState()
        val running = !paused && lState.isAtLeast(Lifecycle.State.RESUMED)

        var frame by remember { mutableLongStateOf(0L) }
        LaunchedEffect(running) {
            if (!running) return@LaunchedEffect
            while (isActive) {
                frame = System.nanoTime()
                delay(33) // ~30 fps cap
            }
        }

        val density = LocalDensity.current
        val sim = remember(ui.bgMode) { if (ui.bgMode == "matrix") MatrixRain() else NeuralNet() }
        val blurMod = if (ui.blurDp > 0) Modifier.blur(ui.blurDp.dp, BlurredEdgeTreatment.Unbounded) else Modifier
        val speed = 0.2f + ui.bgSpeed.coerceIn(0, 100) / 100f * 1.6f
        val rangePx = with(density) { ui.connRange.dp.toPx() }
        val glyphPx = with(density) { 15.dp.toPx() }
        Canvas(Modifier.fillMaxSize().then(blurMod)) {
            val now = frame // read: redraw on every tick
            when (sim) {
                is NeuralNet -> sim.draw(this, now, speed, ui.nodeCount.coerceIn(10, 80),
                    ui.nodeBrightness / 100f, rangePx, palette, running)
                is MatrixRain -> sim.draw(this, now, speed, glyphPx, palette, running)
            }
        }
    }
}

private sealed class Sim {
    protected var last = 0L
    /** Seconds since last frame, clamped so a resume never jumps. */
    protected fun dt(now: Long, running: Boolean): Float {
        if (!running || last == 0L) { last = now; return 0f }
        val d = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
        last = now
        return d
    }
}

private class NeuralNet : Sim() {
    private var xs = FloatArray(0); private var ys = FloatArray(0)
    private var vx = FloatArray(0); private var vy = FloatArray(0)

    private fun ensure(n: Int, w: Float, h: Float) {
        if (xs.size == n) return
        val r = Random(n)
        xs = FloatArray(n) { r.nextFloat() * w }; ys = FloatArray(n) { r.nextFloat() * h }
        vx = FloatArray(n) { (r.nextFloat() - 0.5f) * 40f }; vy = FloatArray(n) { (r.nextFloat() - 0.5f) * 40f }
    }

    fun draw(s: DrawScope, now: Long, speed: Float, n: Int, bright: Float, range: Float, p: Palette, running: Boolean) {
        val w = s.size.width; val h = s.size.height
        if (w <= 0f || h <= 0f) return
        ensure(n, w, h)
        val d = dt(now, running) * speed
        for (i in 0 until n) {
            xs[i] += vx[i] * d; ys[i] += vy[i] * d
            if (xs[i] < 0f || xs[i] > w) { vx[i] = -vx[i]; xs[i] = xs[i].coerceIn(0f, w) }
            if (ys[i] < 0f || ys[i] > h) { vy[i] = -vy[i]; ys[i] = ys[i].coerceIn(0f, h) }
        }
        val lineColor = p.accent
        val r2 = range * range
        for (i in 0 until n) for (j in i + 1 until n) {
            val dx = xs[i] - xs[j]; val dy = ys[i] - ys[j]
            val dd = dx * dx + dy * dy
            if (dd < r2) {
                val a = (1f - sqrt(dd) / range) * 0.35f * bright
                s.drawLine(lineColor.copy(alpha = a), Offset(xs[i], ys[i]), Offset(xs[j], ys[j]), strokeWidth = 1.2f)
            }
        }
        val dot = p.rain.copy(alpha = 0.85f * bright)
        for (i in 0 until n) s.drawCircle(dot, radius = 2.6f, center = Offset(xs[i], ys[i]))
    }
}

private class MatrixRain : Sim() {
    private val chars = "ﾊﾐﾋｰｳｼﾅﾓﾆｻﾜﾂｵﾘｱﾎﾃﾏｹﾒｴｶｷﾑﾕﾗｾﾈｽﾀﾇﾍ012345789♪♫♬◆◇▽△"
    private class Layer(val scale: Float, val speed: Float, val alpha: Float) {
        var ys = FloatArray(0); var glyph = IntArray(0)
    }
    private val layers = listOf(Layer(0.7f, 0.55f, 0.25f), Layer(1f, 1f, 0.55f), Layer(1.3f, 1.5f, 0.85f))
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val rnd = Random(404)

    fun draw(s: DrawScope, now: Long, speed: Float, glyph: Float, p: Palette, running: Boolean) {
        val w = s.size.width; val h = s.size.height
        if (w <= 0f || h <= 0f) return
        val d = dt(now, running) * speed
        s.drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            for (L in layers) {
                val size = glyph * L.scale
                val cols = (w / (size * 1.6f)).toInt().coerceAtLeast(1)
                if (L.ys.size != cols) {
                    L.ys = FloatArray(cols) { rnd.nextFloat() * h * 1.5f - h * 0.5f }
                    L.glyph = IntArray(cols) { rnd.nextInt(chars.length) }
                }
                paint.textSize = size
                for (col in 0 until cols) {
                    L.ys[col] += 140f * L.speed * d
                    if (L.ys[col] - size * 14 > h) {
                        L.ys[col] = -rnd.nextFloat() * h * 0.5f
                        L.glyph[col] = rnd.nextInt(chars.length)
                    }
                    if (running && rnd.nextFloat() < 0.04f) L.glyph[col] = rnd.nextInt(chars.length)
                    val x = col * size * 1.6f
                    for (k in 0 until 12) {
                        val y = L.ys[col] - k * size * 1.1f
                        if (y < -size || y > h + size) continue
                        val fade = (1f - k / 12f)
                        val color = if (k == 0) Color.White.copy(alpha = L.alpha * 0.9f)
                        else p.rain.copy(alpha = L.alpha * fade * 0.8f)
                        paint.color = color.toArgb()
                        val ch = chars[(L.glyph[col] + k * 7) % chars.length]
                        nc.drawText(ch.toString(), x, y, paint)
                    }
                }
            }
        }
    }
}
