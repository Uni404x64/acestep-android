package io.github.uni404x64.synthkit404.data

import android.content.Context
import android.os.Build
import io.github.uni404x64.synthkit404.BuildConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crash reports without adb. A fatal crash is written to last-crash.txt
 * before Android kills the app, and the app shows it on the next launch.
 * Problems the app survives (a foreground service Android refused, a failed
 * background task) are appended to non-fatal.txt and shown in Diagnostics.
 */
object CrashLog {
    private var dir: File? = null
    private val stamp get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())

    /** Extra context for a report, e.g. the engine log tail. Set by the app. */
    @Volatile var context: (() -> String)? = null

    val coroutineHandler = CoroutineExceptionHandler { _, e -> nonFatal("background task", e) }

    fun install(appContext: Context) {
        dir = File(appContext.filesDir, "crash").apply { mkdirs() }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(dir, "last-crash.txt").writeText(report("CRASH", "thread ${thread.name}", error))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun nonFatal(where: String, error: Throwable) {
        val d = dir ?: return
        runCatching {
            val f = File(d, "non-fatal.txt")
            if (f.length() > 200_000) f.delete()
            f.appendText(report("NON-FATAL", where, error) + "\n\n")
        }
    }

    fun lastCrash(): String? = dir?.let { File(it, "last-crash.txt") }?.takeIf { it.exists() }?.readText()

    fun nonFatals(): String? = dir?.let { File(it, "non-fatal.txt") }?.takeIf { it.exists() }?.readText()

    fun clearCrash() { dir?.let { File(it, "last-crash.txt").delete() } }

    fun clearNonFatals() { dir?.let { File(it, "non-fatal.txt").delete() } }

    private fun report(kind: String, where: String, error: Throwable): String {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val extra = runCatching { context?.invoke() }.getOrNull().orEmpty()
        return buildString {
            appendLine("SynthKit 404 $kind report")
            appendLine("Time: $stamp")
            appendLine("App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Where: $where")
            appendLine()
            append(sw.toString().trimEnd())
            if (extra.isNotBlank()) {
                appendLine()
                appendLine()
                appendLine("Engine log (last lines):")
                append(extra)
            }
        }
    }
}
