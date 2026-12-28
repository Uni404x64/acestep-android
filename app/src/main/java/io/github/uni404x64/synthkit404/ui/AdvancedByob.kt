package io.github.uni404x64.synthkit404.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.EngineByob
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono

/**
 * Advanced BYOB (Phone → Engine, bottom, collapsed): copy a test-operator
 * prompt that teaches a chatbot every engine setting, then paste one test
 * block at a time. After the first copy the normal BYOB box takes the same
 * blocks, song fields and "engine" object together.
 */
@Composable
fun AdvancedByobPanel() {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    var withSong by rememberSaveable { mutableStateOf(true) }
    var box by rememberSaveable { mutableStateOf("") }

    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_LONG).show()
    fun applyText(raw: String) {
        if (raw.isBlank()) { toast("❌ Paste the test block from your AI first"); return }
        when (val r = applyByobBlock(context, raw, includeSettings = true, advanced = true)) {
            is ByobResult.Bad -> toast(r.message)
            is ByobResult.Ok -> { box = ""; toast(r.message) }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Science, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Advanced BYOB (testing)", color = p.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Let your AI set the engine for quick A/B tests", color = p.text3, fontSize = 12.sp)
            }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = if (open) "Close" else "Open", tint = p.text2)
        }
        if (!open) return@GlassCard

        DimText(
            "1. Copy the prompt into Gemini (or any AI) once. 2. Ask it for one test at a time. " +
                "3. Paste each block here or in the normal 🍺 BYOB box on Create: both take the song fields and the " +
                "\"engine\" part together. Engine changes apply on the next render; the engine restarts by itself.",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(
                if (withSong) "✓ Include song" else "Include song",
                onClick = { withSong = !withSong }, filled = withSong, modifier = Modifier.weight(1f),
            )
            GhostButton("📋 Copy test prompt", onClick = {
                val song = if (withSong) EngineByob.songSnapshot(app.workspace.value) else null
                copyPlain(context, EngineByob.prompt(app.settings.value, engineByobOptions(context), song))
                Toast.makeText(context, "📋 Copied. Paste it into your AI, then ask for test 1.", Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.weight(1f))
        }
        DimText(
            if (withSong) "Your current prompt, lyrics and generation values ride along, so every test renders the same song."
            else "Only the engine settings ride along.",
        )
        OutlinedTextField(
            value = box, onValueChange = { box = it },
            placeholder = { Text("Paste one test block") },
            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 10,
            textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp),
            colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
        )
        if (box.isBlank()) {
            GradientButton("⚡ Paste & Apply", onClick = {
                val clip = readClipboard(context)
                if (clip.isNullOrBlank()) toast("Clipboard is empty: copy the AI's block first") else applyText(clip)
            }, modifier = Modifier.fillMaxWidth())
        } else {
            GradientButton("Apply test", onClick = { applyText(box) }, modifier = Modifier.fillMaxWidth())
        }
        GhostButton("↺ Engine back to defaults", onClick = {
            applyText("{\"engine\": {\"reset\": true}, \"test_label\": \"reset\"}")
        }, modifier = Modifier.fillMaxWidth(), color = p.red)
    }
}
