package com.beatvault.app.files

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.beatvault.app.Place
import com.beatvault.app.R
import com.beatvault.app.WorkNotifications
import com.beatvault.app.ui.files.AppFileExport
import com.beatvault.app.ui.files.FileExport
import com.beatvault.core.files.FileCopies
import com.beatvault.core.files.FileCopyStatus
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

/** Saves the files the user asked for in their folder, also with the app closed. */
fun interface FileCopyRunner {
    fun start()
}

class WorkFileCopyRunner(private val context: Context) : FileCopyRunner {
    override fun start() {
        // After one that is just ending, if any. With nothing left to copy, it does nothing.
        WorkManager.getInstance(context)
            .enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<FileCopyWorker>().build())
    }

    private companion object {
        const val NAME = "file-copies"
    }
}

@Module
@InstallIn(SingletonComponent::class)
object FileCopyModule {
    @Provides
    fun runner(@ApplicationContext context: Context): FileCopyRunner = WorkFileCopyRunner(context)

    @Provides
    fun export(export: AppFileExport): FileExport = export
}

class FileCopyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun copies(): FileCopies
    }

    private val notifications =
        WorkNotifications(context, "files", R.string.files_channel, R.drawable.ic_download, progressId = 3001, resultId = 3002)

    override suspend fun doWork(): Result {
        val copies = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).copies()
        notifications.begin()
        coroutineScope {
            val notifier = launch {
                copies.status.collect {
                    showProgress(it)
                    delay(1_000)
                }
            }
            copies.runPending()
            notifier.cancel()
        }
        showResult(copies.status.value)
        return Result.success()
    }

    private suspend fun showProgress(status: FileCopyStatus) {
        val (done, total, waiting) = when (status) {
            is FileCopyStatus.Copying -> Triple(status.done, status.total, false)
            is FileCopyStatus.Waiting -> Triple(status.done, status.total, true)
            else -> return
        }
        notifications.progress(
            worker = this,
            title = applicationContext.getString(if (waiting) R.string.files_waiting else R.string.files_saving),
            text = applicationContext.getString(R.string.ongoing_count, done, total),
            place = Place.Library,
            progress = if (total > 0) done.toFloat() / total else null,
            moving = !waiting,
        )
    }

    private fun showResult(status: FileCopyStatus) {
        val done = status as? FileCopyStatus.Done ?: return
        notifications.result(doneText(applicationContext, done), done.failed.takeIf { it.isNotEmpty() }?.joinToString(", "), Place.Library)
    }
}

/** «12 archivos guardados», and what went wrong, if anything did. */
fun doneText(context: Context, done: FileCopyStatus.Done): String = when {
    done.folderGone -> context.getString(R.string.files_folder_gone)
    done.failed.isNotEmpty() -> context.resources.getQuantityString(R.plurals.files_failed, done.failed.size, done.failed.size)
    else -> context.resources.getQuantityString(R.plurals.files_saved, done.copied, done.copied)
}
