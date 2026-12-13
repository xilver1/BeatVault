package com.beatvault.app.ui.youtube

import android.content.Context
import android.content.Intent
import com.beatvault.app.MainActivity
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

/** Puts the app back in front of the browser it opened, closing that page. */
fun interface AppFront {
    fun show()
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
    }
}
