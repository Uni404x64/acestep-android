package io.github.uni404x64.synthkit404.engine

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.uni404x64.synthkit404.data.CrashLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Whether this phone can run the Hexagon backend. The one APK carries the
 * NPU libraries for everyone, so "the .so is in the APK" means nothing; the
 * answer comes from the isolated backend probe (a short ace-server run that
 * lists the devices ggml found), cached per app version. Non-Qualcomm SoCs
 * are ruled out without launching anything.
 */
object NpuCheck {
    enum class State { UNKNOWN, CHECKING, AVAILABLE, UNAVAILABLE }

    var state by mutableStateOf(State.UNKNOWN)
        private set
    var detail by mutableStateOf("")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.coroutineHandler)

    val available: Boolean get() = state == State.AVAILABLE

    /** Qualcomm SoC as far as Android says (QTI on API 31+, else the board/hardware strings). */
    fun qualcommSoc(): Boolean {
        val mfr = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else ""
        if (mfr.isNotBlank() && mfr != "unknown") return mfr.equals("QTI", true) || mfr.contains("qualcomm", true)
        val hw = (Build.HARDWARE + " " + Build.BOARD).lowercase()
        return listOf("qcom", "sm8", "sm7", "sm6", "kona", "lahaina", "taro", "kalama", "pineapple", "sun", "canoe")
            .any { it in hw }
    }

    /** Run once per app version; later calls return the cached answer. */
    fun ensure(context: Context) {
        if (state != State.UNKNOWN) return
        val prefs = context.getSharedPreferences("npu", Context.MODE_PRIVATE)
        val ver = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).let {
                if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
            }
        }.getOrDefault(0L)
        if (prefs.getLong("version", -1) == ver && prefs.contains("available")) {
            state = if (prefs.getBoolean("available", false)) State.AVAILABLE else State.UNAVAILABLE
            detail = prefs.getString("detail", "").orEmpty()
            return
        }
        if (EngineEnv.bundledModules(context, Backend.HEXAGON).isEmpty()) {
            state = State.UNAVAILABLE; detail = "not in this build"; return
        }
        if (!qualcommSoc()) {
            save(prefs, ver, false, "no Qualcomm SoC")
            return
        }
        state = State.CHECKING
        scope.launch {
            val r = BackendProbe.probe(context, Backend.HEXAGON)
            val ok = r.works
            save(prefs, ver, ok, if (ok) r.devices.joinToString(" ") else (r.error ?: if (r.crashed) "probe crashed" else "no HTP device"))
        }
    }

    /** Diagnostics re-ran the probe: take its verdict. */
    fun record(context: Context, r: ProbeResult) {
        if (r.backend != Backend.HEXAGON || !r.bundled) return
        val prefs = context.getSharedPreferences("npu", Context.MODE_PRIVATE)
        save(prefs, prefs.getLong("version", 0), r.works, if (r.works) r.devices.joinToString(" ") else "no HTP device")
    }

    private fun save(prefs: android.content.SharedPreferences, ver: Long, ok: Boolean, why: String) {
        prefs.edit().putLong("version", ver).putBoolean("available", ok).putString("detail", why).apply()
        detail = why
        state = if (ok) State.AVAILABLE else State.UNAVAILABLE
    }
}
