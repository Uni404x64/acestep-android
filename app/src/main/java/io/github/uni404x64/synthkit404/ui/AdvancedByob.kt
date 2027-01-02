package io.github.uni404x64.synthkit404.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.delay

/**
 * Phone → Engine, at the bottom: one switch. On, the normal 🍺 BYOB prompt
 * also teaches the AI every engine setting and the parser applies an
 * "engine" object; off (default), engine fields are reported and ignored.
 */
@Composable
fun AdvancedByobToggle() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val ui by app.ui.state.collectAsStateWithLifecycle()
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Science, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Allow engine overrides in BYOB (Advanced)", color = p.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("For A/B testing. Off for normal use.", color = p.text3, fontSize = 12.sp)
            }
            Switch(checked = ui.byobEngine, onCheckedChange = { v -> app.ui.update { it.copy(byobEngine = v) } })
        }
        DimText(
            if (ui.byobEngine) "On: Copy AI Prompt in 🍺 BYOB also teaches your AI the engine settings (backend, VAE device, " +
                "NPU precision, threads, flags, debug env), and a pasted \"engine\" object is applied. Changes take effect on " +
                "the next render; the engine restarts by itself. Copy the prompt again after turning this on."
            else "Off: BYOB only touches the song. Any \"engine\" fields in a paste are ignored and listed in the report.",
        )
    }
}

/**
 * The result of the last BYOB paste, over the top of every tab: the test
 * label on one line, a green applied count and a red rejected count. Tap
 * copies the full ✓/✗ report; ✕ (or 25 s) dismisses it.
 */
@Composable
fun ByobBannerHost() {
    val p = LocalPalette.current
    val context = LocalContext.current
    val r = ByobBanner.report
    LaunchedEffect(ByobBanner.shownAt) {
        if (r != null) { delay(25_000); ByobBanner.report = null }
    }
    AnimatedVisibility(
        visible = r != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        val rep = r ?: return@AnimatedVisibility
        val edge = if (!rep.ok) p.red else if (rep.rejected.isEmpty() && rep.warnings.isEmpty()) p.green else p.yellow
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.96f)))
                .border(1.dp, edge.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .clickable {
                    copyPlain(context, rep.text())
                    Toast.makeText(context, "BYOB report copied", Toast.LENGTH_SHORT).show()
                }
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    rep.label?.let { "🧪 $it" } ?: if (rep.ok) "🍺 BYOB applied" else "🍺 BYOB: ${rep.message}",
                    color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("✓ ${rep.applied.size} applied", color = p.green, fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    if (rep.rejected.isNotEmpty()) {
                        Text("✗ ${rep.rejected.size} rejected", color = p.red, fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    if (rep.warnings.isNotEmpty()) {
                        Text("⚠ ${rep.warnings.size} to check", color = p.yellow, fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("tap to copy report", color = p.text3, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                rep.warnings.firstOrNull()?.let {
                    Text(it, color = p.text2, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { ByobBanner.report = null }) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = p.text3)
            }
        }
    }
}
