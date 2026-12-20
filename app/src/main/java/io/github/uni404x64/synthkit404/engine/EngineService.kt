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
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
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
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        // Always enter the foreground first: a service started with
        // startForegroundService() that skips this is killed by the system.
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(this), type)
        if (reasons.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SynthKit404:engine").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L) // hard cap; released as soon as work ends
            }
        }
        return START_NOT_STICKY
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

        fun acquire(context: Context, reason: Reason) {
            reasons.add(reason)
            val app = context.applicationContext
            runCatching {
                ContextCompat.startForegroundService(app, Intent(app, EngineService::class.java))
            }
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
