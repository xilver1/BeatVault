package com.beatvault.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import kotlinx.coroutines.CancellationException

/** One kind of work that goes on with the app closed, as Android shows it: how it goes, and how it ended. */
class WorkNotifications(
    private val context: Context,
    private val channel: String,
    @param:StringRes private val channelName: Int,
    @param:DrawableRes private val icon: Int,
    private val progressId: Int,
    private val resultId: Int,
) {
    private val manager = NotificationManagerCompat.from(context)

    /** Takes away how the previous one ended. */
    fun begin() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(channel, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(channelName)).build(),
        )
        manager.cancel(resultId)
    }

    /** [progress] from 0 to 1, or null if it isn't known. Keeps [worker] alive in return. */
    suspend fun progress(worker: CoroutineWorker, title: String, text: String?, place: Place, progress: Float?, moving: Boolean = true) {
        val notification = builder(title, text, place).setOngoing(true).setOnlyAlertOnce(true)
            // Otherwise Android waits ten seconds before showing it.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (moving) setProgress(100, ((progress ?: 0f) * 100).toInt(), progress == null) }
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            worker.setForeground(ForegroundInfo(progressId, notification, type))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            // Restarted by Android with the app in the background. It goes on, only with less time.
        }
    }

    fun result(title: String, text: String?, place: Place) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) manager.notify(resultId, builder(title, text, place).setAutoCancel(true).build())
    }

    private fun builder(title: String, text: String?, place: Place) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(icon)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(RequestedPlace.open(context, place))
}
