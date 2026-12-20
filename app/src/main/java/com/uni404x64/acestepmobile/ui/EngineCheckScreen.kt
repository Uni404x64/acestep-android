package com.uni404x64.acestepmobile.ui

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
import com.uni404x64.acestepmobile.BuildConfig
import com.uni404x64.acestepmobile.engine.EngineBinaries
import com.uni404x64.acestepmobile.engine.EngineVariant
import com.uni404x64.acestepmobile.engine.ProbeResult
import com.uni404x64.acestepmobile.ui.theme.Bad
import com.uni404x64.acestepmobile.ui.theme.Ok
import kotlinx.coroutines.launch

/**
 * Phase 1 screen: proves the bundled ace-server binaries execute on this
 * phone and shows which compute devices ggml can see. Phase 2 replaces this
 * with the Create screen and moves this into Settings -> Diagnostics.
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
            results = EngineVariant.entries.map { EngineBinaries.probe(context, it) }
            running = false
        }
    }

    LaunchedEffect(Unit) { runProbe() }

    Scaffold(
        topBar = {
            // Scaffold + TopAppBar consume the status bar inset, so nothing
            // draws under it (spec section 6).
            TopAppBar(
                title = { Text("ACE-Step Mobile") },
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
                    Text(if (running) "Checking engine..." else "Run engine check")
                }
            }
            items(results, key = { it.variant.name }) { r -> ProbeCard(r) }
        }
    }
}

@Composable
private fun ProbeCard(r: ProbeResult) {
    val ok = r.present && r.launched && r.devices.isNotEmpty()
    Section(r.variant.label) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                text = when {
                    !r.present -> "Not bundled in this build"
                    !r.launched -> "Failed to launch"
                    ok -> "Runs on this phone"
                    else -> "Launched, but no compute device found"
                },
                color = if (ok) Ok else if (!r.present) MaterialTheme.colorScheme.onSurfaceVariant else Bad,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (r.present) {
            KeyValue("Binary size", "%.1f MB".format(r.sizeBytes / 1_048_576.0))
        }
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
