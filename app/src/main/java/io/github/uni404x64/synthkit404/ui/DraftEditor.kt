package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.GenJob
import io.github.uni404x64.synthkit404.engine.GenState
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The Stage 1 fields worth editing by hand; everything else rides along untouched. */
private val TEXT_FIELDS = listOf("caption" to "Caption", "lyrics" to "Lyrics")
private val META_FIELDS = listOf(
    "bpm" to "BPM", "duration" to "Duration (s)",
    "keyscale" to "Key", "timesignature" to "Beats/bar",
    "vocal_language" to "Language", "seed" to "Seed",
)
private val NUMERIC = setOf("bpm", "duration", "seed")
private val pretty = Json { prettyPrint = true }

/**
 * Two-stage mode: the LM's Stage 1 draft, editable as fields or as raw JSON,
 * then Synthesize sends it to the DiT (the LM pass is not repeated).
 */
@Composable
fun DraftEditor(job: GenJob, onClose: () -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val draft = (job.state as? GenState.Draft)?.stage1 ?: return
    var obj by remember(job.id) { mutableStateOf(draft) }
    var raw by remember(job.id) { mutableStateOf(false) }
    var rawText by remember(job.id) { mutableStateOf("") }
    var error by remember(job.id) { mutableStateOf<String?>(null) }

    fun str(k: String) = obj[k]?.jsonPrimitive?.contentOrNull.orEmpty()
    fun set(k: String, v: String) {
        val el: JsonElement = if (k in NUMERIC) {
            v.trim().toDoubleOrNull()?.let { d -> if (k == "duration") JsonPrimitive(d) else JsonPrimitive(d.toLong()) }
                ?: JsonPrimitive(v)
        } else JsonPrimitive(v)
        obj = JsonObject(obj + (k to el))
    }
    fun parseRaw(): JsonObject? = runCatching { Json.parseToJsonElement(rawText).jsonObject }
        .onFailure { error = "That JSON doesn't parse: ${it.message?.take(120)}" }.getOrNull()

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassCard(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(10.dp)) {
            Text("📝 Stage 1 draft", color = p.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            DimText("The LM's plan for this track. Edit anything, then Synthesize runs only the DiT + VAE.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Fields", !raw, {
                    if (raw) parseRaw()?.let { obj = it; raw = false; error = null }
                })
                Pill("Raw JSON", raw, {
                    if (!raw) { rawText = pretty.encodeToString(JsonObject.serializer(), obj); raw = true; error = null }
                })
            }
            error?.let { Text(it, color = p.red, fontSize = 13.sp) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (raw) {
                    OutlinedTextField(
                        value = rawText, onValueChange = { rawText = it },
                        modifier = Modifier.fillMaxWidth(), minLines = 12,
                        textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                        colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
                    )
                } else {
                    TEXT_FIELDS.forEach { (k, label) ->
                        OutlinedTextField(
                            value = str(k), onValueChange = { set(k, it) }, label = { Text(label) },
                            modifier = Modifier.fillMaxWidth(), minLines = if (k == "lyrics") 6 else 2,
                            textStyle = TextStyle(fontFamily = if (k == "lyrics") Mono else null, fontSize = 13.sp),
                            colors = glassFieldColors(), shape = RoundedCornerShape(12.dp),
                        )
                    }
                    META_FIELDS.chunked(2).forEach { pair ->
                        GridRow {
                            pair.forEach { (k, label) ->
                                GridField(label, str(k), { set(k, it) }, Modifier.weight(1f), numeric = k in NUMERIC)
                            }
                        }
                    }
                    val codes = str("audio_codes")
                    DimText(
                        if (codes.isBlank()) "No audio codes in this draft: the DiT will compose from the text alone."
                        else "${codes.count { it == ',' } + 1} audio codes (the LM's melody plan). Edit them in Raw JSON.",
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Discard", onClick = { app.queue.discardDraft(job.id); onClose() }, color = p.red,
                    modifier = Modifier.weight(1f))
                GradientButton("Synthesize", onClick = {
                    val final = if (raw) parseRaw() else obj
                    if (final != null) {
                        app.queue.synthesizeDraft(job.id, final)
                        onClose()
                    }
                }, modifier = Modifier.weight(1f))
            }
        }
    }
}
