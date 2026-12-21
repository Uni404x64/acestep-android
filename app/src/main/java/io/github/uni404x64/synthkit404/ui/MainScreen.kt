package io.github.uni404x64.synthkit404.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.vector.ImageVector

private enum class Tab(val label: String, val icon: ImageVector) {
    CREATE("Create", Icons.Filled.MusicNote),
    MODELS("Models", Icons.Filled.Download),
    SETTINGS("Settings", Icons.Filled.Settings),
}

/**
 * Bottom navigation in place of the v8 WebUI's mouse-proximity corner panels
 * (docs/ui-inspiration.md). Scaffold applies the status and navigation bar
 * insets, so nothing draws under the system bars on any screen.
 */
@Composable
fun MainScreen() {
    var tab by rememberSaveable { mutableStateOf(Tab.CREATE) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = diagnostics || tab != Tab.CREATE) {
        if (diagnostics) diagnostics = false else tab = Tab.CREATE
    }

    CrashReportDialog()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t; diagnostics = false },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { inner ->
        when {
            tab == Tab.SETTINGS && diagnostics -> DiagnosticsScreen(inner, onBack = { diagnostics = false })
            tab == Tab.CREATE -> CreateScreen(inner, onOpenModels = { tab = Tab.MODELS })
            tab == Tab.MODELS -> ModelsScreen(inner)
            else -> SettingsScreen(inner, onOpenDiagnostics = { diagnostics = true })
        }
    }
}
