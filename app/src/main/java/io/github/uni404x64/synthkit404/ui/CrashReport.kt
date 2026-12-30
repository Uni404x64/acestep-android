package io.github.uni404x64.synthkit404.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.uni404x64.synthkit404.data.CrashLog

fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

fun shareText(context: Context, subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, subject)) }
}

/** Shown once on launch when the previous run crashed. */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.lastCrash()) }
    val text = report ?: return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("SynthKit 404 crashed last time") },
        text = {
            Column {
                Text("Here's the report. Copy or share it so the bug can be fixed.",
                    style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(text, fontFamily = FontFamily.Monospace, fontSize = 10.sp) }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { copyText(context, "SynthKit 404 crash", text) }) { Text("Copy") }
                TextButton(onClick = { shareText(context, "SynthKit 404 crash report", text) }) { Text("Share") }
            }
        },
        dismissButton = {
            TextButton(onClick = { CrashLog.clearCrash(); report = null }) { Text("Close") }
        },
    )
}

/** Diagnostics panel: last crash plus problems the app recovered from. */
@Composable
fun CrashPanel() {
    val context = LocalContext.current
    var crash by remember { mutableStateOf(CrashLog.lastCrash()) }
    var nonFatal by remember { mutableStateOf(CrashLog.nonFatals()) }
    Panel("Crash reports") {
        if (crash == null && nonFatal == null) {
            Text("None recorded.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        crash?.let { c ->
            Text("Last crash", style = MaterialTheme.typography.labelLarge)
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(c.take(4000), fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        nonFatal?.let { n ->
            Text("Recovered problems", style = MaterialTheme.typography.labelLarge)
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(n.takeLast(4000), fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (crash != null || nonFatal != null) {
            val all = listOfNotNull(crash, nonFatal).joinToString("\n\n")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { copyText(context, "SynthKit 404 reports", all) }) { Text("Copy") }
                TextButton(onClick = { shareText(context, "SynthKit 404 reports", all) }) { Text("Share") }
                TextButton(onClick = {
                    CrashLog.clearCrash(); CrashLog.clearNonFatals(); crash = null; nonFatal = null
                }) { Text("Clear") }
            }
        }
    }
}
