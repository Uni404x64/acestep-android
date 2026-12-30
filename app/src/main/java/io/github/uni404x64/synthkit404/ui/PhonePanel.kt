package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.uni404x64.synthkit404.SynthKitApp
import io.github.uni404x64.synthkit404.engine.EngineState
import io.github.uni404x64.synthkit404.models.ModelCatalog
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono

/** Which Phone tab to open next (Get models jumps straight to Models). */
object PhoneNav {
    const val SETUP = 0
    const val MODELS = 1
    const val ENGINE = 2
    const val DIAG = 3
    var startTab by mutableIntStateOf(SETUP)
}

private val PHONE_TABS = listOf("📋" to "Setup", "📦" to "Models", "⚙" to "Engine", "🩺" to "Diagnostics")

/**
 * 📱 Phone settings: the full-screen, bottom-nav layout from the pre-overlay
 * UI. Setup is a checklist of everything this phone needs, Models swaps
 * packs and files, Engine holds backend / threads / VAE / battery, and
 * Diagnostics has the backend probe and the engine log.
 */
@Composable
fun PhonePanel() {
    var tab by rememberSaveable { mutableIntStateOf(PhoneNav.startTab) }
    Column(Modifier.fillMaxSize()) {
        // Section switcher on top: the app's own tab bar is already at the bottom.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PHONE_TABS.forEachIndexed { i, (icon, label) ->
                Pill(label, tab == i, { tab = i; PhoneNav.startTab = i }, leading = icon)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                PhoneNav.SETUP -> SetupTab(onGo = { tab = it; PhoneNav.startTab = it })
                PhoneNav.MODELS -> ModelsScreen(PaddingValues(0.dp))
                PhoneNav.ENGINE -> SettingsScreen(PaddingValues(0.dp), onOpenDiagnostics = { tab = PhoneNav.DIAG })
                else -> DiagnosticsScreen(PaddingValues(0.dp), onBack = { tab = PhoneNav.ENGINE })
            }
        }
    }
}

/** One line per thing the phone needs, with the fix one tap away. */
@Composable
private fun SetupTab(onGo: (Int) -> Unit) {
    val app = SynthKitApp.instance
    val p = LocalPalette.current
    val context = LocalContext.current
    val s by app.settings.state.collectAsStateWithLifecycle()
    val engine by app.engine.state.collectAsStateWithLifecycle()
    val dl by app.downloader.state.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    var showNotices by remember { mutableStateOf(false) }
    if (showNotices) NoticesDialog(onDismiss = { showNotices = false })

    val missing = remember(dl, s.sharedModelDir, s.packId, tick) { app.models.missingRoles() }
    val battery = remember(tick) { isIgnoringBattery(context) }
    val notifications = remember(tick) { notificationsAllowed(context) }
    val sharedOk = remember(s.sharedModelDir, tick) {
        s.sharedModelDir == null || app.models.hasAllFilesAccess()
    }
    val dit = ModelCatalog.ditInUse(s.ditModel, s.packId)

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SetupRow(
                ok = missing.isEmpty(),
                title = if (missing.isEmpty()) "Models ready" else "Models needed",
                detail = if (missing.isEmpty()) "DiT: ${dit.removeSuffix(".gguf").ifBlank { "first found" }}"
                else "Missing: ${missing.joinToString { it.label }}. The Mobile Fast Pack is about 3.5 GB.",
                action = if (missing.isEmpty()) "Swap models" else "Get models",
                onAction = { onGo(PhoneNav.MODELS) },
            )
        }
        item {
            SetupRow(
                ok = sharedOk,
                title = "Model folder",
                detail = s.sharedModelDir?.let {
                    if (sharedOk) "Shared folder: $it" else "Shared folder picked, but All files access is off, so the engine can't open it."
                } ?: "App storage (private to SynthKit 404)",
                action = "Change",
                onAction = { onGo(PhoneNav.MODELS) },
            )
        }
        item {
            SetupRow(
                ok = battery,
                title = "Battery optimization",
                detail = if (battery) "Off for SynthKit 404, so Doze won't pause a long render."
                else "On. Android can pause a long render when the screen goes off.",
                action = if (battery) null else "Turn off",
                onAction = { requestIgnoreBattery(context) },
            )
        }
        item {
            SetupRow(
                ok = notifications,
                title = "Notifications",
                detail = if (notifications) "Allowed: render progress shows while you're in another app."
                else "Blocked: renders still run, but you won't see progress outside the app.",
                action = if (notifications) null else "Allow",
                onAction = { openNotificationSettings(context) },
            )
        }
        item {
            SetupRow(
                ok = engine !is EngineState.Crashed && engine !is EngineState.Failed,
                title = "Engine: ${s.backend.label}",
                detail = buildString {
                    append(
                        when (val st = engine) {
                            EngineState.Stopped -> "Stopped (starts on Generate)"
                            EngineState.Starting -> "Starting..."
                            is EngineState.Ready -> "Running"
                            is EngineState.Crashed -> "Crashed (exit ${st.exitCode ?: "?"}). Diagnostics has the log."
                            is EngineState.Failed -> st.message
                        },
                    )
                    append(" · ${s.threads} threads · VAE tiles ${s.vaeChunk}/${s.vaeOverlap}")
                },
                action = "Engine settings",
                onAction = { onGo(PhoneNav.ENGINE) },
            )
        }
        item {
            val ui by app.ui.state.collectAsStateWithLifecycle()
            GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Play songs when they finish", color = p.text, fontWeight = FontWeight.SemiBold)
                        Text(if (ui.autoPlay) "On: a finished song starts playing" else "Off: they wait in the player",
                            color = p.text2, fontSize = 13.sp)
                    }
                    androidx.compose.material3.Switch(
                        checked = ui.autoPlay,
                        onCheckedChange = { v -> app.ui.update { it.copy(autoPlay = v) } },
                    )
                }
            }
        }
        item {
            GhostButton("📜 Licenses & Third-Party Notices", onClick = { showNotices = true }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SetupRow(ok: Boolean, title: String, detail: String, action: String?, onAction: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (ok) "✓" else "!", color = if (ok) p.green else p.yellow, fontFamily = Mono,
                fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(end = 10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = p.text, fontWeight = FontWeight.SemiBold)
                Text(detail, color = p.text2, fontSize = 13.sp)
            }
        }
        if (action != null) {
            GhostButton(action, onClick = onAction, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }
}

private fun notificationsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun openNotificationSettings(context: Context) {
    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(i) }
}
