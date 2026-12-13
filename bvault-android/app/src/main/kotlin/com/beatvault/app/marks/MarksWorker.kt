package com.beatvault.app.marks

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.beatvault.core.marks.MarksRepository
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

/** Takes the changes in cue points and beat grids to the server, when there is a connection. */
fun interface MarksSender {
    fun send()
}

class WorkMarksSender(private val context: Context) : MarksSender {
    override fun send() {
        val request = OneTimeWorkRequestBuilder<MarksWorker>()
            // Changes come in bursts: each starts the wait again.
            .setInitialDelay(2, TimeUnit.SECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("marks", ExistingWorkPolicy.REPLACE, request)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object MarksModule {
    @Provides
    fun sender(@ApplicationContext context: Context): MarksSender = WorkMarksSender(context)
}

class MarksWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun marks(): MarksRepository
    }

    private val marks = EntryPointAccessors.fromApplication(context, Dependencies::class.java).marks()

    override suspend fun doWork(): Result = when ((marks.sync() as? Outcome.Failure)?.error) {
        null -> Result.success()
        // They stay on the phone; the next change, or an export, tries again.
        AppError.Unauthorized -> Result.failure()
        else -> Result.retry()
    }
}
