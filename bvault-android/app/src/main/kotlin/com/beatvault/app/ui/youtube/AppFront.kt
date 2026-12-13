package com.beatvault.app.ui.youtube

import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.beatvault.app.MainActivity
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first

/**
 * Puts the app back in front of the browser it opened, closing that page. Returns
 * once it is there, also if the user is the one who has to come back.
 */
fun interface AppFront {
    suspend fun show()
}

@Module
@InstallIn(SingletonComponent::class)
object AppFrontModule {
    @Provides
    fun appFront(@ApplicationContext context: Context) = AppFront {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        ProcessLifecycleOwner.get().lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
    }
}
