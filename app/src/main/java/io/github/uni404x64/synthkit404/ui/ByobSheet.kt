package io.github.uni404x64.synthkit404.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.Byob
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.delay

/** Counts consecutive bad pastes across sheet openings in this session. */
private var badJsonStreak = 0

/**
 * BYOB: copy a prompt that documents the real engine parameters, paste the
 * JSON any chatbot returns, apply it to the workspace.
 */
@Composable
fun ByobSheet(onClose: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val ui by app.ui.state.collectAsStateWithLifecycle()
    var box by rememberSaveable { mutableStateOf("") }
    var copiedTick by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copiedTick) { if (copiedTick > 0) { copied = true; delay(3000); copied = false } }

    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_LONG).show()

    fun applyText(raw: String) {
        if (raw.isBlank()) { toast("❌ Paste the JSON from your AI first"); return }
        val obj = runCatching { Byob.parse(raw) }.getOrNull()
        if (obj == null) {
            badJsonStreak++
            toast(
                if (badJsonStreak >= 3) "Bro. Your AI is broken. Go slap it or get a different one."
                else "❌ Invalid JSON — make sure you copied the full code block",
            )
            return
        }
        val result = Byob.apply(obj, app.workspace.value, ui.byobIncludeSettings)
        if (result.count == 0) {
            badJsonStreak++
            toast(
                if (badJsonStreak >= 3) "Bro. Your AI is broken. Go slap it or get a different one."
                else "❌ That JSON has no song fields in it (prompt, lyrics, tags...)",
            )
            return
        }
        badJsonStreak = 0
        app.workspace.update { result.workspace }
        app.ui.update { it.copy(lastByob = raw) }
        box = ""
        toast("✅ Applied ${result.count} settings from your AI!")
        onClose()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DimText(
            "Copy the prompt into any AI (Claude, Gemini, GPT, Grok, a local model), describe the music you want, " +
                "copy the JSON it gives back, and apply it here. Your bot, your rules.",
        )

        SectionHeader("Step 1 — Send to AI")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(
                if (ui.byobIncludeSettings) "✓ Include Settings" else "Include Settings",
                onClick = { app.ui.update { it.copy(byobIncludeSettings = !it.byobIncludeSettings) } },
                filled = ui.byobIncludeSettings,
                modifier = Modifier.weight(1f),
            )
            GhostButton(
                if (copied) "✅ COPIED" else "📋 Copy AI Prompt",
                onClick = {
                    copyPlain(context, Byob.prompt(ui.byobIncludeSettings, app.workspace.value))
                    copiedTick++
                    Toast.makeText(context, "📋 Copied! Go paste this into your AI.", Toast.LENGTH_SHORT).show()
                },
                color = if (copied) p.green else null,
                filled = copied,
                modifier = Modifier.weight(1f),
            )
        }
        DimText(
            if (ui.byobIncludeSettings) "Iterate: your current prompt, lyrics, tags, duration, BPM, key, meter and language ride along. " +
                "Fields the AI leaves out stay as they are."
            else "Blank slate: the AI starts fresh, and BPM, key, meter, language and tags it leaves out reset to auto.",
        )

        SectionHeader("Step 2 — Bring JSON back")
        OutlinedTextField(
            value = box, onValueChange = { box = it },
            placeholder = { Text("Paste the JSON your AI gave you") },
            modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 12,
            textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp),
            colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("📋 Paste", onClick = {
                val clip = readClipboard(context)
                if (clip.isNullOrBlank()) toast("Clipboard is empty") else box = clip
            }, modifier = Modifier.weight(1f))
            if (ui.lastByob.isNotBlank()) {
                GhostButton("Restore Last", onClick = {
                    box = ui.lastByob
                    Toast.makeText(context, "Restored last BYOB config", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.weight(1f))
            }
        }
        if (box.isBlank()) {
            GradientButton("⚡ Paste & Apply", onClick = {
                val clip = readClipboard(context)
                if (clip.isNullOrBlank()) toast("Clipboard is empty: copy the AI's JSON first") else applyText(clip)
            }, modifier = Modifier.fillMaxWidth())
        } else {
            GradientButton("Apply Config", onClick = { applyText(box) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

fun copyPlain(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("SynthKit 404", text))
}

fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
