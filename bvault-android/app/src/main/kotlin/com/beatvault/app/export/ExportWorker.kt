package com.beatvault.app.export

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.beatvault.app.Place
import com.beatvault.app.R
import com.beatvault.app.WorkNotifications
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

    private val notifications =
        WorkNotifications(context, "export", R.string.export_title, R.drawable.ic_usb, progressId = 2001, resultId = 2002) // Media3 uses 1001

    override suspend fun doWork(): Result {
        val exports = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).exports()
        notifications.begin()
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
        val title = when ((status as? ExportStatus.Waiting)?.problem) {
            null -> R.string.export_copying
            ExportProblem.UsbGone -> R.string.export_waiting_usb
            else -> R.string.export_waiting_network
        }
        val copying = status as? ExportStatus.Copying
        notifications.progress(
            worker = this,
            title = applicationContext.getString(title),
            text = copying?.progressText(applicationContext),
            place = Place.Export,
            progress = copying?.fraction,
            moving = copying != null,
        )
    }

    private fun showResult(status: ExportStatus) {
        val title = when (status) {
            is ExportStatus.Done -> R.string.export_done
            is ExportStatus.Stopped -> R.string.export_stopped
            else -> return
        }
        notifications.result(applicationContext.getString(title), null, Place.Export)
    }
}

/** From 0 to 1, or null until it is known how much there is to copy. */
val ExportStatus.Copying.fraction: Float? get() = if (bytesTotal > 0) bytesDone.toFloat() / bytesTotal else null

/** «45 % · Quedan unos 3 min», as far as it is known. */
internal fun ExportStatus.Copying.progressText(context: Context): String? = listOfNotNull(
    fraction?.let { context.getString(R.string.ongoing_percent, (it * 100).toInt()) },
    secondsLeft?.let { timeLeft(context, it) },
).joinToString(" · ").ifEmpty { null }

fun timeLeft(context: Context, seconds: Long): String {
    val minutes = ((seconds + 59) / 60).toInt()
    return if (minutes <= 1) context.getString(R.string.export_almost_done) else context.getString(R.string.export_minutes_left, minutes)
}
