package io.github.uni404x64.synthkit404.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.data.EngineSettings
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.EngineEnv
import io.github.uni404x64.synthkit404.engine.EngineState
import io.github.uni404x64.synthkit404.engine.NpuCheck
import io.github.uni404x64.synthkit404.models.ModelCatalog
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.PRESETS
import kotlinx.coroutines.launch

/** Which Settings page shows (Get models jumps straight to the engine's models). */
object PhoneNav {
    const val SETUP = 0     // the Settings list itself
    const val MODELS = 1    // old Models page: now part of Engine and models, opens that page
    const val ENGINE = 2    // Engine and models
    const val DIAG = 3
    const val EXPERT = 4    // Expert settings: the rest of the old Engine page
    var startTab by mutableIntStateOf(SETUP)
}

/** A request from another screen to open a sheet over the current tab (Theme opens Customize). */
object OverlayRequest {
    var pending by mutableStateOf<Overlay?>(null)
}

/**
 * Settings: problems first, each with its fix, and everything healthy in one
 * green line; then one list. Engine and speed holds the music engine, what it
 * runs on, the NPU setup and Stop; Expert settings holds the rest of the old
 * Engine page. Back returns to the list.
 */
@Composable
fun PhonePanel() {
    val page = PhoneNav.startTab.let { if (it == PhoneNav.MODELS) PhoneNav.ENGINE else it }
    // Expert settings opens from the Settings list and from Engine and models: Back returns where it came from.
    var expertFrom by remember { mutableIntStateOf(PhoneNav.ENGINE) }
    fun go(to: Int) {
        if (to == PhoneNav.EXPERT) expertFrom = page
        PhoneNav.startTab = to
    }
    BackHandler(enabled = page != PhoneNav.SETUP) {
        go(if (page == PhoneNav.EXPERT) expertFrom else PhoneNav.SETUP)
    }
    Column(Modifier.fillMaxSize()) {
        if (page != PhoneNav.SETUP) {
            PageHeader(
                when (page) {
                    PhoneNav.ENGINE -> "Engine and models"
                    PhoneNav.EXPERT -> "Expert settings"
                    else -> "Diagnostics and logs"
                },
                onBack = { go(if (page == PhoneNav.EXPERT) expertFrom else PhoneNav.SETUP) },
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                PhoneNav.SETUP -> SettingsHome(onGo = { go(it) })
                PhoneNav.ENGINE -> EngineAndSpeed(onGo = { go(it) })
                PhoneNav.EXPERT -> SettingsScreen(PaddingValues(0.dp), onOpenDiagnostics = { go(PhoneNav.DIAG) }, expert = true)
                else -> DiagnosticsScreen(PaddingValues(0.dp), onBack = { go(PhoneNav.SETUP) })
            }
        }
    }
}

@Composable
private fun PageHeader(title: String, onBack: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = p.accent)
        }
        Text(title, color = p.text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}

/** One thing the phone needs, or one that's wrong: title, detail and its fix. */
private data class Problem(val title: String, val detail: String, val action: String, val fix: () -> Unit)

@Composable
private fun SettingsHome(onGo: (Int) -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val s by app.settings.state.collectAsStateWithLifecycle()
    val ui by app.ui.state.collectAsStateWithLifecycle()
    val engine by app.engine.state.collectAsStateWithLifecycle()
    val dl by app.downloader.state.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    var showNotices by remember { mutableStateOf(false) }
    if (showNotices) NoticesDialog(onDismiss = { showNotices = false })

    val missing = remember(dl, s.sharedModelDir, s.packId, s.engineType, tick) { if (s.isFlash) emptySet() else app.models.missingRoles() }
    val flashMissing = remember(dl, s.engineType, s.flashLm, s.flashDit, s.flashDecoder, s.flashHissy, tick) { if (s.isFlash) flashMissing() else emptyList() }
    val battery = remember(tick) { isIgnoringBattery(context) }
    val notifications = remember(tick) { notificationsAllowed(context) }
    val sharedOk = remember(s.sharedModelDir, tick) { s.sharedModelDir == null || app.models.hasAllFilesAccess() }
    val dit = ModelCatalog.ditInUse(s.ditModel, s.packId)

    val problems = buildList {
        if (missing.isNotEmpty()) add(Problem("Models needed",
            "Missing: ${missing.joinToString { it.label }}. The Mobile Fast Pack is about 3.5 GB.", "Get models") { onGo(PhoneNav.ENGINE) })
        if (flashMissing.isNotEmpty()) add(Problem("Flash needs its models",
            "Missing: ${flashMissing.joinToString()}. Import the GGUFs in Engine and models.", "Open") { onGo(PhoneNav.ENGINE) })
        if (!sharedOk) add(Problem("Model folder can't be opened",
            "Shared folder picked, but All files access is off, so the engine can't open it.", "Fix") { onGo(PhoneNav.ENGINE) })
        if (!battery) add(Problem("Battery optimization is on",
            "Android can pause a long render when the screen goes off.", "Turn off") { requestIgnoreBattery(context) })
        if (!notifications) add(Problem("Notifications are blocked",
            "You won't see progress outside the app.", "Allow") { openNotificationSettings(context) })
        when (val st = engine) {
            is EngineState.Crashed -> add(Problem("The engine crashed",
                "Exit ${st.exitCode ?: "?"}. Diagnostics has the log.", "Diagnostics") { onGo(PhoneNav.DIAG) })
            is EngineState.Failed -> add(Problem("The engine didn't start", st.message, "Diagnostics") { onGo(PhoneNav.DIAG) })
            else -> {}
        }
    }
    val healthy = buildList {
        if (missing.isEmpty() && flashMissing.isEmpty()) add("models")
        if (sharedOk) add("folder")
        if (battery) add("battery")
        if (notifications) add("notifications")
        if (engine !is EngineState.Crashed && engine !is EngineState.Failed) add("engine")
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        problems.forEach { pr -> item { ProblemCard(pr) } }
        if (healthy.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = p.green, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                val list = healthy.joinToString(", ").replaceFirstChar { it.uppercase() }.let {
                    val i = it.lastIndexOf(", ")
                    if (i < 0) it else it.substring(0, i) + " and " + it.substring(i + 2)
                }
                Text("$list ${if (healthy.size == 1) "is" else "are"} good", color = p.green, fontSize = 14.sp)
            }
        }

        item { GroupLabel("Making music") }
        item {
            GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
                ListRow(Icons.Rounded.Memory, "Engine and models",
                    (if (s.isFlash) "ACE Music Flash" else "ACE-Step 1.5") + " on the " + runsOnName(s.backend) + " · " +
                        when {
                            s.isFlash && flashMissing.isNotEmpty() -> "${flashMissing.size} missing"
                            s.isFlash -> "models ready"
                            missing.isNotEmpty() -> "${missing.size} missing"
                            else -> "DiT ${dit.removeSuffix(".gguf").ifBlank { "first found" }}"
                        }) { onGo(PhoneNav.ENGINE) }
            }
        }

        item { GroupLabel("This app") }
        item {
            GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
                val theme = PRESETS.firstOrNull { it.id == ui.themeId }?.label ?: if (ui.themeId == "custom") "Custom" else ui.themeId
                ListRow(Icons.Rounded.Palette, "Theme and background", "$theme, ${if (ui.light) "Flashbang" else "dark"}") {
                    OverlayRequest.pending = Overlay.CUSTOMIZE
                }
                ListDivider()
                SwitchListRow(Icons.Rounded.MusicNote, "Play songs when they finish",
                    if (ui.autoPlay) "On: a finished song starts playing" else "Off: they wait in the player", ui.autoPlay) { v ->
                    app.ui.update { it.copy(autoPlay = v) }
                }
            }
        }

        item { GroupLabel("Under the hood") }
        item {
            GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
                ListRow(Icons.Rounded.MonitorHeart, "Diagnostics and logs", "Test the NPU, copy the engine log") { onGo(PhoneNav.DIAG) }
                ListDivider()
                ListRow(Icons.Rounded.Tune, "Expert settings", "Precision, threads, tiles, debug flags") { onGo(PhoneNav.EXPERT) }
                ListDivider()
                SwitchListRow(Icons.Rounded.Science, "Let BYOB change the engine",
                    if (ui.byobEngine) "On: BYOB also teaches and applies engine settings. Copy the prompt again."
                    else "For A/B tests. Off for normal use.", ui.byobEngine) { v ->
                    app.ui.update { it.copy(byobEngine = v) }
                }
                ListDivider()
                ListRow(Icons.Rounded.Description, "Licenses", "Open source notices") { showNotices = true }
            }
        }
    }
}

/** Engine and models: which engine, what it runs on, the NPU setup, that engine's models, the debug env, Expert settings and Stop. */
@Composable
private fun EngineAndSpeed(onGo: (Int) -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by app.settings.state.collectAsStateWithLifecycle()
    val npu = NpuCheck.state
    val selectable = remember {
        listOfNotNull(Backend.HEXAGON.takeIf { EngineEnv.bundledModules(context, it).isNotEmpty() }) +
            listOf(Backend.OPENCL, Backend.VULKAN, Backend.CPU)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { GroupLabel("Music engine") }
        item {
            GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
                RadioListRow("ACE-Step 1.5", "Built in. Covers, repaints and extends too.", s.engineType == EngineSettings.ENGINE_ACESTEP) {
                    app.settings.update { it.copy(engineType = EngineSettings.ENGINE_ACESTEP) }
                }
                ListDivider()
                RadioListRow("ACE Music Flash", "Bring your own models. New songs only.", s.engineType == EngineSettings.ENGINE_ACEMUSIC) {
                    app.settings.update { it.copy(engineType = EngineSettings.ENGINE_ACEMUSIC) }
                }
            }
        }
        item { GroupLabel("Runs on") }
        item {
            GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
                selectable.forEachIndexed { i, b ->
                    if (i > 0) ListDivider()
                    val enabled = b != Backend.HEXAGON || npu == NpuCheck.State.AVAILABLE || s.backend == b
                    RadioListRow(
                        runsOnName(b),
                        when (b) {
                            Backend.HEXAGON -> when (npu) {
                                NpuCheck.State.AVAILABLE -> "A 2:30 song took 171 s on the S25."
                                NpuCheck.State.CHECKING, NpuCheck.State.UNKNOWN -> "Checking for a Hexagon NPU..."
                                else -> "Not available on this phone (${NpuCheck.detail}). Diagnostics can re-check."
                            }
                            Backend.OPENCL -> "Try this if a model is slow on the NPU."
                            Backend.VULKAN -> "Needs debug flags on this phone."
                            Backend.CPU -> "Slower. The safe fallback."
                        },
                        s.backend == b,
                        enabled = enabled,
                    ) {
                        // Picking the NPU applies the setup verified on the S25 (T14); Expert settings can change any of it.
                        app.settings.update { if (b == Backend.HEXAGON && it.backend != b) it.withNpuRecommended() else it.copy(backend = b) }
                    }
                }
            }
        }
        if (s.backend == Backend.HEXAGON) item {
            if (s.isNpuRecommended) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = p.green, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Recommended NPU settings are on", color = p.green, fontSize = 14.sp)
                }
            } else {
                GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Text("Recommended NPU settings are off", color = p.yellow, fontWeight = FontWeight.SemiBold)
                    DimText("Everything on HTP0, flash attention on, no FP16 clamp, batched CFG, HMX FP16 + F32, 8 threads, VAE 256/16.")
                    GhostButton("Apply recommended NPU settings", onClick = { app.settings.update { it.withNpuRecommended() } },
                        filled = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // The models of the engine picked above: switching the engine switches this list.
        item { GroupLabel(if (s.isFlash) "ACE Music Flash models" else "ACE-Step 1.5 models") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (s.isFlash) {
                    FlashAttribution(Modifier.padding(horizontal = 6.dp))
                    FlashPanel(s)
                }
                ModelsSection(flash = s.isFlash)
            }
        }

        item { GroupLabel("Testing") }
        item { EngineEnvPanel(s) }

        item { GroupLabel("Only if something is broken") }
        item {
            GlassCard(Modifier.fillMaxWidth(), padding = 4.dp) {
                ListRow(Icons.Rounded.Tune, "Expert settings", "Precision, threads, tiles, debug flags") { onGo(PhoneNav.EXPERT) }
                ListDivider()
                ListRow(Icons.Rounded.Close, "Stop the engine", "It starts again on Generate") {
                    scope.launch { app.engine.kill() }
                    Toast.makeText(context, "Engine stopped", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

private fun runsOnName(b: Backend): String = when (b) {
    Backend.HEXAGON -> "NPU"
    Backend.OPENCL -> "GPU (OpenCL)"
    Backend.VULKAN -> "GPU (Vulkan)"
    Backend.CPU -> "CPU"
}

@Composable
private fun GroupLabel(text: String) {
    Text(text, color = LocalPalette.current.text2, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp))
}

@Composable
private fun ProblemCard(pr: Problem) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.yellow.copy(alpha = 0.10f))
            .border(1.dp, p.yellow.copy(alpha = 0.7f), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(pr.title, color = p.yellow, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(pr.detail, color = p.text, fontSize = 13.sp)
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.defaultMinSize(minHeight = 44.dp, minWidth = 64.dp).clip(RoundedCornerShape(12.dp)).background(p.yellow)
                .clickable(onClick = pr.fix).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text(pr.action, color = Color.Black, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun ListRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp).clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(detail, color = p.text2, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.text2)
    }
}

@Composable
private fun SwitchListRow(icon: ImageVector, title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp).clip(RoundedCornerShape(12.dp))
            .clickable { onChange(!checked) }.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(detail, color = p.text2, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RadioListRow(title: String, detail: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = p.accent, unselectedColor = p.text2))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(detail, color = p.text2, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ListDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(LocalPalette.current.border))
}

private fun notificationsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun openNotificationSettings(context: Context) {
    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(i) }
}
