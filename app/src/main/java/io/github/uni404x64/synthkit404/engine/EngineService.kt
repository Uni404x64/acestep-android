package io.github.uni404x64.synthkit404.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import io.github.uni404x64.synthkit404.data.CrashLog
import io.github.uni404x64.synthkit404.MainActivity
import io.github.uni404x64.synthkit404.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Foreground service that keeps the app (and with it the ace-server child
 * process) alive while a render or a model download is running, with a
 * partial wake lock so Doze can't stall the CPU mid-job. It does no work
 * itself: EngineController and ModelDownloader acquire and release it.
 *
 * Type: dataSync, or mediaProcessing on Android 15+ (API 35).
 */
class EngineService : Service() {

    enum class Reason(val text: String) { RENDER("Rendering a track"), DOWNLOAD("Downloading models") }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (reasons.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Downloads are dataSync; renders are mediaProcessing on Android 15+.
        var type = 0
        if (Reason.DOWNLOAD in reasons) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (Reason.RENDER in reasons) {
            type = type or if (Build.VERSION.SDK_INT >= 35) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        }
        try {
            // Call the platform method directly (API 29+, = our minSdk).
            // androidx.core's ServiceCompat masks the type with the set of types
            // it knew about at release; core 1.15's API 34 mask lacks
            // MEDIA_PROCESSING (0x2000, API 35), so it passed "none" and
            // Android 15/16 rejected it with InvalidForegroundServiceTypeException.
            startForeground(NOTIFICATION_ID, buildNotification(this), type)
        } catch (t: Throwable) {
            // Android refused the foreground service. The work still runs while
            // the app is open; log it instead of taking the app down.
            CrashLog.nonFatal("EngineService.startForeground(type=$type)", t)
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            runCatching {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SynthKit404:engine").apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60 * 1000L) // hard cap; released as soon as work ends
                }
            }.onFailure { CrashLog.nonFatal("EngineService wake lock", it) }
        }
        return START_NOT_STICKY
    }

    /** Android 15+ foreground-service time limit: stop cleanly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        CrashLog.nonFatal("EngineService.onTimeout(type=$fgsType)", IllegalStateException("foreground service time limit reached"))
        stopSelf()
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "engine"
        private const val NOTIFICATION_ID = 404
        private val reasons: MutableSet<Reason> = ConcurrentHashMap.newKeySet()

        /**
         * Plain startService(), not startForegroundService(): the latter makes a
         * promise to call startForeground() within seconds, and if Android then
         * refuses the foreground type the app is killed with an exception no
         * code can catch. Work only starts from the open app, where
         * startService() is allowed, and the service promotes itself.
         */
        fun acquire(context: Context, reason: Reason) {
            reasons.add(reason)
            val app = context.applicationContext
            runCatching { app.startService(Intent(app, EngineService::class.java)) }
                .onFailure { CrashLog.nonFatal("EngineService.acquire($reason)", it) }
        }

        fun release(context: Context, reason: Reason) {
            reasons.remove(reason)
            val app = context.applicationContext
            if (reasons.isEmpty()) {
                app.stopService(Intent(app, EngineService::class.java))
            } else {
                // Refresh the notification text for the remaining work.
                val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(app))
            }
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Engine activity", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        private fun buildNotification(context: Context): Notification {
            ensureChannel(context)
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val text = reasons.joinToString(" + ") { it.text }.ifEmpty { "Working" }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_engine)
                .setContentTitle("SynthKit 404")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build()
        }
    }
}
