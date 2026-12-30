package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen, offline view of assets/THIRD_PARTY_NOTICES.md (copied from the
 * repo root at build time). Plain text with light heading styling; long-press
 * to select and copy.
 */
@Composable
fun NoticesDialog(onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var lines by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        lines = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("THIRD_PARTY_NOTICES.md").bufferedReader().readLines()
            }.getOrElse { listOf("THIRD_PARTY_NOTICES.md is missing from this build.") }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(p.panelBase).statusBarsPadding().navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Licenses & Third-Party Notices", color = p.accent, fontWeight = FontWeight.Bold,
                    fontSize = 16.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) { Text("✕", color = p.text2, fontSize = 18.sp) }
            }
            SelectionContainer {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    itemsIndexed(lines.orEmpty()) { _, raw ->
                        val heading = raw.startsWith("#")
                        val text = if (heading) raw.trimStart('#').trim() else raw
                        Text(
                            text,
                            color = if (heading) p.accent else p.text,
                            fontWeight = if (heading) FontWeight.Bold else FontWeight.Normal,
                            fontFamily = if (heading) null else Mono,
                            fontSize = if (heading) 15.sp else 11.sp,
                            lineHeight = if (heading) 20.sp else 15.sp,
                            modifier = if (heading) Modifier.padding(top = 10.dp, bottom = 2.dp) else Modifier,
                        )
                    }
                }
            }
        }
    }
}
