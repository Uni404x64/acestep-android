package io.github.uni404x64.synthkit404.ui

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.uni404x64.synthkit404.engine.EngineDefaults
import io.github.uni404x64.synthkit404.engine.ProbeResult
import io.github.uni404x64.synthkit404.ui.theme.Bad
import io.github.uni404x64.synthkit404.ui.theme.Ok
import kotlinx.coroutines.launch

/**
 * Phase 1 screen: proves the bundled ace-server executes on this phone and
 * probes each backend in its own subprocess to show which compute devices
 * ggml can use. Phase 2 replaces this with the Create screen and moves it to
 * Settings -> Diagnostics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineCheckScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<ProbeResult>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    val device = remember { deviceSummary(context) }

    fun runProbe() {
        if (running) return
        running = true
        scope.launch {
            results = Backend.entries.map { BackendProbe.probe(context, it) }
            running = false
        }
    }

    LaunchedEffect(Unit) { runProbe() }

    Scaffold(
        topBar = {
            // Scaffold + TopAppBar consume the status bar inset, so nothing
            // draws under it (spec section 6).
            TopAppBar(
                title = { Text("SynthKit 404") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Section("This phone") {
                    device.forEach { (k, v) -> KeyValue(k, v) }
                    KeyValue("App", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                }
            }
            item {
                Button(onClick = { runProbe() }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text(if (running) "Probing backends..." else "Probe backends again")
                }
            }
            items(results, key = { it.backend.name }) { r -> ProbeCard(r) }
            item {
                Section("Engine defaults") {
                    KeyValue("Backend", EngineDefaults.BACKEND.label)
                    KeyValue("CPU threads", EngineDefaults.CPU_THREADS.toString())
                    KeyValue("VAE tiles", "${EngineDefaults.VAE_CHUNK} / ${EngineDefaults.VAE_OVERLAP}")
                }
            }
        }
    }
}

@Composable
private fun ProbeCard(r: ProbeResult) {
    Section(r.backend.label) {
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
            Text(
                r.output,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(key, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
        Text(value, modifier = Modifier.weight(0.6f))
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
        ?.let { f ->
            val v = f.version
            "${v ushr 22}.${(v ushr 12) and 0x3FF}.${v and 0xFFF}"
        } ?: "not reported"
    fun gb(b: Long) = "%.1f GB".format(b / 1_073_741_824.0)
    return listOf(
        "Model" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "SoC" to soc,
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "RAM" to "${gb(mem.totalMem)} total, ${gb(mem.availMem)} free",
        "Vulkan" to vulkan,
    )
}
