package com.beatvault.app.transfers

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.beatvault.app.Place
import com.beatvault.app.R
import com.beatvault.app.WorkNotifications
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.downloads.Transfers
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Tells the user how the downloads and uploads go, also with the app closed. */
interface TransfersRunner {
    /** Does nothing if it already is. Only with the app in sight: Android doesn't allow it otherwise. */
    fun start()
}

class WorkTransfersRunner(private val context: Context) : TransfersRunner {
    override fun start() {
        WorkManager.getInstance(context)
            .enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<TransfersWorker>().build())
    }

    companion object {
        private const val NOW = "transfers"
        private const val LATER = "transfers-later"

        /** For downloads that may take hours, which is too long to keep the phone awake. */
        fun lookLater(context: Context) {
            val request = OneTimeWorkRequestBuilder<TransfersWorker>()
                .setInitialDelay(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf(TransfersWorker.ONE_LOOK to true))
                .build()
            // After the one that asks for it, when it is of this kind too.
            WorkManager.getInstance(context).enqueueUniqueWork(LATER, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun dontLookLater(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(LATER)
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object TransfersModule {
    @Provides
    fun runner(@ApplicationContext context: Context): TransfersRunner = WorkTransfersRunner(context)
}

class TransfersWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun monitor(): DownloadMonitor
    }

    private val monitor = EntryPointAccessors.fromApplication(context, Dependencies::class.java).monitor()
    private val notifications = WorkNotifications(context, "transfers", R.string.transfers_title, R.drawable.ic_download, 2101, 2102)

    override suspend fun doWork(): Result {
        if (inputData.getBoolean(ONE_LOOK, false)) return lookOnce()
        WorkTransfersRunner.dontLookLater(applicationContext)
        notifications.begin()
        // At once, before asking the server: Android expects it within seconds.
        showProgress(monitor.now ?: Transfers())
        val end = monitor.followToTheEnd(::showProgress)
        when (end) {
            DownloadMonitor.End.AllEnded -> monitor.now?.let(::showResult)
            DownloadMonitor.End.Stalled -> WorkTransfersRunner.lookLater(applicationContext)
            DownloadMonitor.End.SignedOut -> Unit
        }
        return Result.success()
    }

    private suspend fun lookOnce(): Result {
        val result = monitor.check()
        val now = monitor.now
        when {
            (result as? Outcome.Failure)?.error == AppError.Unauthorized -> Unit
            result is Outcome.Failure || now?.isActive == true -> WorkTransfersRunner.lookLater(applicationContext)
            now != null -> {
                notifications.begin()
                showResult(now)
            }
        }
        return Result.success()
    }

    private suspend fun showProgress(now: Transfers) = notifications.progress(
        worker = this,
        title = if (now.total > 0) {
            applicationContext.getString(R.string.transfers_progress, now.ended, now.total)
        } else {
            applicationContext.getString(R.string.transfers_title)
        },
        text = now.current,
        place = Place.Downloads,
        progress = if (now.ended > 0) now.ended.toFloat() / now.total else null,
    )

    private fun showResult(end: Transfers) {
        val resources = applicationContext.resources
        val ready = resources.getQuantityString(R.plurals.transfers_ready, end.ready, end.ready)
        val failed = resources.getQuantityString(R.plurals.transfers_failed, end.failed, end.failed)
        when {
            end.ready == 0 -> notifications.result(failed, null, Place.Downloads)
            end.failed == 0 -> notifications.result(ready, null, Place.Library)
            // There is something to be done about those.
            else -> notifications.result(ready, failed, Place.Downloads)
        }
    }

    internal companion object {
        const val ONE_LOOK = "oneLook"
    }
}
