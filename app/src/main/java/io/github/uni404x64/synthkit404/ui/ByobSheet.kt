package io.github.uni404x64.synthkit404.ui

import io.github.uni404x64.synthkit404.data.EngineByob
import io.github.uni404x64.synthkit404.data.FlashByob
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineEnv
import io.github.uni404x64.synthkit404.models.ModelRole

import androidx.compose.runtime.mutableLongStateOf
import kotlinx.serialization.json.JsonObject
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
        val r = applyByobBlock(context, raw, ui.byobIncludeSettings, engineAllowed = ui.byobEngine)
        if (r.ok) { box = ""; onClose() }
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
                    val engine = if (ui.byobEngine) EngineByob.appendix(app.settings.value, engineByobOptions(context)) else null
                    copyPlain(context, Byob.prompt(ui.byobIncludeSettings, app.workspace.value, engine, flash = app.settings.value.isFlash))
                    copiedTick++
                    Toast.makeText(context, "📋 Copied! Go paste this into your AI.", Toast.LENGTH_SHORT).show()
                },
                color = if (copied) p.green else null,
                filled = copied,
                modifier = Modifier.weight(1f),
            )
        }
        GhostButton("👋 Copy a warm-up (optional)", onClick = {
            copyPlain(context, Byob.WARM_UPS.random())
            toast("Send this first and let it answer. Then paste the AI prompt in the same chat.")
        }, modifier = Modifier.fillMaxWidth())
        DimText("Want better lyrics? Start a new chat, send the warm-up, let it answer, then paste the AI prompt and tell it to make " +
            "this one good in your own words.")
        if (ui.byobEngine) DimText("⚙ Engine overrides are on (Settings → Under the hood): the prompt also teaches your AI the engine settings.")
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

/**
 * What one paste did, for the in-app banner and its copyable report:
 * [applied] names every field that was used (song and engine together, so
 * the green count is exact) and [rejected] every key that wasn't, with why.
 */
data class ByobReport(
    val ok: Boolean,
    val label: String?,
    val applied: List<String>,
    val rejected: List<Pair<String, String>>,
    val message: String,
    val blocks: Int = 1,
    val engineChanges: List<String> = emptyList(),
    /** Flash: what will probably make the song come out wrong, though the block applied. */
    val warnings: List<String> = emptyList(),
) {
    fun text(): String = buildString {
        append("SynthKit 404 BYOB report")
        label?.let { append(": ").append(it) }
        append('\n')
        if (!ok) append("✗ ").append(message).append('\n')
        if (blocks > 1) append("ℹ ").append(blocks).append(" code blocks found, applied the first\n")
        applied.forEach { append("✓ ").append(it).append('\n') }
        rejected.forEach { (k, why) -> append("✗ ").append(k); if (why.isNotEmpty()) append(": ").append(why); append('\n') }
        warnings.forEach { append("⚠ ").append(it).append('\n') }
        if (engineChanges.isNotEmpty()) append("Engine changes (next render): ").append(engineChanges.joinToString(", ")).append('\n')
    }.trimEnd()
}

/** The banner's state, app-wide: the last paste's report until it's dismissed. */
object ByobBanner {
    var report by mutableStateOf<ByobReport?>(null)
    var shownAt by mutableLongStateOf(0L)
    fun show(r: ByobReport) { report = r; shownAt = System.currentTimeMillis() }
}

/** What this phone offers Advanced BYOB: bundled backends and the model files on disk. */
fun engineByobOptions(context: Context): EngineByob.Options {
    val app = SynthKitApp.instance
    val backends = listOf(Backend.CPU, Backend.OPENCL, Backend.VULKAN) +
        listOfNotNull(Backend.HEXAGON.takeIf { io.github.uni404x64.synthkit404.engine.NpuCheck.available })
    val local = app.models.localModels()
    val arch = local.associate { it.name to io.github.uni404x64.synthkit404.models.GgufInfo.architecture(it.file) }
    fun flashOf(slot: io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot) = arch.filterValues { it == slot.arch }.keys.sorted()
    return EngineByob.Options(
        backends = backends,
        ditModels = local.filter { it.role == ModelRole.DIT }.map { it.name },
        lmModels = local.filter { it.role == ModelRole.LM }.map { it.name },
        flashLm = flashOf(io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.LM),
        flashDit = flashOf(io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DIT),
        flashDecoder = flashOf(io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.DECODER),
        flashHissy = flashOf(io.github.uni404x64.synthkit404.models.GgufInfo.FlashSlot.HISSY),
        flash = EngineEnv.flashBinary(context).exists(),
    )
}

private const val ENGINE_OFF = "blocked while Advanced BYOB is OFF (Settings → Under the hood)"
private val FENCES = Regex("```")

/**
 * One pasted block: song + generation fields go to the workspace (normal
 * BYOB rules). Engine fields, in an "engine" object or at the top level,
 * go to the engine settings only while [engineAllowed]; otherwise each one
 * is reported as blocked. Every key is either applied or rejected with a
 * reason, and the result is shown in the banner.
 */
fun applyByobBlock(context: Context, raw: String, includeSettings: Boolean, engineAllowed: Boolean): ByobReport {
    val app = SynthKitApp.instance
    val obj = runCatching { Byob.parse(raw) }.getOrNull()
    if (obj == null) {
        badJsonStreak++
        return ByobReport(
            ok = false, label = null, applied = emptyList(), rejected = emptyList(),
            message = if (badJsonStreak >= 3) "Bro. Your AI is broken. Go slap it or get a different one."
            else "Invalid JSON: copy the whole code block",
        ).also(ByobBanner::show)
    }
    val blocks = (FENCES.findAll(raw).count() / 2).coerceAtLeast(1)
    val label = EngineByob.label(obj)
    val norm = EngineByob::norm
    val rejected = mutableListOf<Pair<String, String>>()

    // Engine half: nested "engine" object wins over top-level engine keys.
    val engineKey = obj.keys.firstOrNull { norm(it) == "engine" }
    val nested = engineKey?.let { obj[it] as? JsonObject }
    val topEngine = obj.filterKeys { norm(it) in EngineByob.ENGINE_KEYS }
    var engineIn: JsonObject? = null
    if (engineAllowed) {
        if (engineKey != null && nested == null) rejected += "engine" to "not an object"
        val merged: Map<String, kotlinx.serialization.json.JsonElement> = topEngine + (nested ?: emptyMap())
        if (merged.isNotEmpty()) engineIn = JsonObject(merged)
    } else {
        if (engineKey != null) rejected += "engine" to ENGINE_OFF
        topEngine.keys.forEach { rejected += it to "engine setting, $ENGINE_OFF" }
    }

    // Song half, then keys nobody reads. Flash has its own rules; a block that also switches the engine gets the new one's.
    val flash = engineIn?.entries?.firstOrNull { norm(it.key) == "enginetype" }?.value?.toString()?.lowercase()
        ?.let { "flash" in it || "music" in it } ?: app.settings.value.isFlash
    val flashSong = if (flash) FlashByob.apply(obj, app.workspace.value, includeSettings) else null
    // A whole new track starts clean on ACE-Step too: a BPM, key or metre the bot left out used to stay from the last song.
    val song = flashSong?.song ?: Byob.apply(obj, app.workspace.value, includeSettings && !FlashByob.isNewTrack(obj))
    rejected += song.rejected
    obj.keys.filter { k -> norm(k).let { it !in Byob.SONG_KEYS && it !in Byob.META_KEYS && it !in EngineByob.ENGINE_KEYS && !(flash && it in FlashByob.META_KEYS) } }
        .forEach { rejected += it to "unknown key" }

    val applied = song.applied.toMutableList()
    var changes = emptyList<String>()
    val opts = if (engineIn != null) engineByobOptions(context) else null
    if (engineIn != null && opts != null) {
        val cur = app.settings.value
        val eng = EngineByob.apply(engineIn, cur, opts, label)
        // Per-key verdicts, so a bad value in one field doesn't hide the good ones.
        engineIn.forEach { (k, v) ->
            if (norm(k) !in EngineByob.ENGINE_KEYS && norm(k) !in setOf("vae", "dit", "lm")) return@forEach
            val one = EngineByob.apply(JsonObject(mapOf(k to v)), cur, opts)
            if (one.ignored.isEmpty()) applied += "engine.$k = ${v.toString().take(60)}"
        }
        eng.ignored.forEach { rejected += "engine.${it.substringBefore(' ')}" to it.substringAfter(' ', "").trim() }
        changes = eng.changed
        app.settings.update { eng.settings }
        app.engine.note(
            "BYOB test" + (label?.let { " \"$it\"" } ?: "") + ": " +
                changes.ifEmpty { listOf("no engine change") }.joinToString(", ") +
                (if (eng.ignored.isNotEmpty()) " | ignored: " + eng.ignored.joinToString(", ") else ""),
        )
    }

    if (applied.isEmpty()) {
        badJsonStreak++
        return ByobReport(
            ok = false, label = label, applied = applied, rejected = rejected, blocks = blocks,
            message = if (badJsonStreak >= 3) "Bro. Your AI is broken. Go slap it or get a different one."
            else "Nothing usable in that JSON",
        ).also(ByobBanner::show)
    }
    badJsonStreak = 0
    if (song.applied.isNotEmpty()) app.workspace.update { song.workspace }
    app.ui.update { it.copy(lastByob = raw) }
    val report = ByobReport(
        ok = true, label = label, applied = applied, rejected = rejected, blocks = blocks,
        message = "Applied", engineChanges = changes,
        warnings = if (flash) FlashByob.check(song.workspace, app.settings.value, flashSong?.avoid.orEmpty()) else emptyList(),
    )
    app.engine.byobSummary = (label?.let { "\"$it\" " } ?: "") + "applied ${applied.size}, rejected ${rejected.size}" +
        (if (rejected.isNotEmpty()) " (" + rejected.joinToString(", ") { it.first } + ")" else "") +
        (if (report.warnings.isNotEmpty()) ", warnings: " + report.warnings.joinToString(" | ") else "")
    ByobBanner.show(report)
    return report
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
