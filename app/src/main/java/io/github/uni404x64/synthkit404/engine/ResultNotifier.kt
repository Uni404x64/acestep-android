package io.github.uni404x64.synthkit404.engine

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.uni404x64.synthkit404.MainActivity
import io.github.uni404x64.synthkit404.R
import io.github.uni404x64.synthkit404.data.CrashLog

/**
 * "Your track is ready" when a render finishes while the app is in the
 * background, so a long render never ends silently. Tapping it opens the
 * app on Create, where the result card waits at the top.
 */
object ResultNotifier {
    private const val CHANNEL_ID = "results"
    private const val NOTIFICATION_ID = 405
    const val EXTRA_OPEN_RESULT = "open_result"

    fun trackReady(context: Context, track: Track, tookMs: Long) = runCatching {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return@runCatching
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Finished tracks", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_RESULT, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_engine)
            .setContentTitle("Your track is ready")
            .setContentText("${track.title.ifBlank { "New track" }} · done in ${tookMs / 1000}s")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }.onFailure { CrashLog.nonFatal("ResultNotifier.trackReady", it) }

    fun clear(context: Context) = runCatching {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }
}
