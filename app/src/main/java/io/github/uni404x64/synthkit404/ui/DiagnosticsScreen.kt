package io.github.uni404x64.synthkit404.ui

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.uni404x64.synthkit404.BuildConfig
import io.github.uni404x64.synthkit404.engine.Backend
import io.github.uni404x64.synthkit404.engine.BackendProbe
import io.github.uni404x64.synthkit404.engine.ProbeResult
import io.github.uni404x64.synthkit404.ui.theme.Bad
import io.github.uni404x64.synthkit404.ui.theme.Ok
import kotlinx.coroutines.launch

/**
 * Settings -> Diagnostics: phone info, an isolated probe per backend (each in
 * its own short ace-server process, so a bad driver only kills the probe),
 * and the engine log console.
 */
@Composable
fun DiagnosticsScreen(padding: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<ProbeResult>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    val device = remember { deviceSummary(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text("‹ Back to Settings") }
        }
        item {
            Panel("This phone") {
                device.forEach { (k, v) -> KeyValue(k, v) }
                KeyValue("App", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
        }
        item {
            Button(
                onClick = {
                    running = true
                    scope.launch {
                        results = Backend.entries.map { BackendProbe.probe(context, it) }
                        results.forEach { io.github.uni404x64.synthkit404.engine.NpuCheck.record(context, it) }
                        running = false
                    }
                },
                enabled = !running,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (running) "Probing backends..." else "Probe backends") }
        }
        items(results, key = { it.backend.name }) { r -> ProbeCard(r) }
        item { CrashPanel() }
        item { EngineConsole() }
    }
}

@Composable
private fun ProbeCard(r: ProbeResult) {
    Panel(r.backend.label) {
        val (status, color) = when {
            !r.bundled -> "Not in this build" to MaterialTheme.colorScheme.onSurfaceVariant
            r.error != null -> "Could not launch" to Bad
            r.crashed -> "Probe crashed (exit ${r.exitCode ?: "timeout"}), app is fine" to Bad
            r.works -> "Works on this phone" to Ok
            else -> "Loaded no device (driver missing?)" to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Text(status, color = color, fontWeight = FontWeight.SemiBold)
        if (r.modules.isNotEmpty()) KeyValue("Modules", r.modules.size.toString())
        r.version?.let { KeyValue("acestep.cpp", it) }
        if (r.devices.isNotEmpty()) KeyValue("Devices", r.devices.joinToString(", "))
        r.error?.let { KeyValue("Error", it) }
        if (r.output.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(r.output, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun deviceSummary(context: Context): List<Pair<String, String>> {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
    } else {
        Build.HARDWARE
    }
    val vulkan = context.packageManager.systemAvailableFeatures
        .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
        ?.let { f -> val v = f.version; "${v ushr 22}.${(v ushr 12) and 0x3FF}.${v and 0xFFF}" }
        ?: "not reported"
    return listOf(
        "Model" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "SoC" to soc,
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "RAM" to "${formatBytes(mem.totalMem)} total, ${formatBytes(mem.availMem)} free",
        "Vulkan" to vulkan,
    )
}
