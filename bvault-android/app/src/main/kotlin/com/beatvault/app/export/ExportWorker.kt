package com.beatvault.app.export

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.beatvault.app.MainActivity
import com.beatvault.app.R
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.UsbExports
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Copies the confirmed export, also with the app closed. */
interface ExportRunner {
    fun start()
    fun cancel()
}

class WorkExportRunner(private val context: Context) : ExportRunner {
    override fun start() {
        // After one that is just ending, if any. With nothing left to copy, it does nothing.
        WorkManager.getInstance(context)
            .enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<ExportWorker>().build())
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }

    private companion object {
        const val NAME = "usb-export"
    }
}

@Module
@InstallIn(SingletonComponent::class)
object ExportModule {
    @Provides
    fun runner(@ApplicationContext context: Context): ExportRunner = WorkExportRunner(context)

    @Provides
    fun usbAccess(@ApplicationContext context: Context): UsbAccess = SafUsbAccess(context)
}

/**
 * Keeps the copy alive, with the notification Android asks for in return. What
 * is copied, and how to resume it, is the business of [UsbExports].
 */
class ExportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun exports(): UsbExports
    }

    private val notifications = NotificationManagerCompat.from(context)

    override suspend fun doWork(): Result {
        val exports = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).exports()
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(applicationContext.getString(R.string.export_title)).build(),
        )
        notifications.cancel(RESULT_ID)
        coroutineScope {
            val notifier = launch {
                exports.status.collect {
                    showProgress(it)
                    delay(1_000)
                }
            }
            exports.runPending()
            notifier.cancel()
        }
        showResult(exports.status.value)
        return Result.success()
    }

    private suspend fun showProgress(status: ExportStatus) {
        val copying = status as? ExportStatus.Copying
        val percent = copying?.takeIf { it.bytesTotal > 0 }?.let { (it.bytesDone * 100 / it.bytesTotal).toInt() }
        val title = when ((status as? ExportStatus.Waiting)?.problem) {
            null -> R.string.export_copying
            ExportProblem.UsbGone -> R.string.export_waiting_usb
            else -> R.string.export_waiting_network
        }
        val notification = notification(title).setOngoing(true).setOnlyAlertOnce(true).apply {
            if (copying != null) setProgress(100, percent ?: 0, percent == null)
        }.build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            setForeground(ForegroundInfo(PROGRESS_ID, notification, type))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            // Restarted by Android with the app in the background. It goes on, only with less time.
        }
    }

    private fun showResult(status: ExportStatus) {
        val title = when (status) {
            is ExportStatus.Done -> R.string.export_done
            is ExportStatus.Stopped -> R.string.export_stopped
            else -> return
        }
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) notifications.notify(RESULT_ID, notification(title).setAutoCancel(true).build())
    }

    private fun notification(title: Int) = NotificationCompat.Builder(applicationContext, CHANNEL)
        .setSmallIcon(R.drawable.ic_usb)
        .setContentTitle(applicationContext.getString(title))
        .setContentIntent(
            PendingIntent.getActivity(
                applicationContext, 0,
                Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    private companion object {
        const val CHANNEL = "export"
        const val PROGRESS_ID = 2001 // Media3 uses 1001
        const val RESULT_ID = 2002
    }
}
