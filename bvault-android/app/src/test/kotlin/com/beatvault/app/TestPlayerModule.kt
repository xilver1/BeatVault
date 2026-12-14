package com.beatvault.app

import com.beatvault.app.playback.MusicPlayer
import com.beatvault.app.playback.PlayerConnection
import com.beatvault.app.playback.PlayerModule
import com.beatvault.app.playback.Scrubber
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [PlayerModule::class])
object TestPlayerModule {
    @Provides
    fun musicPlayer(): MusicPlayer = FakeMusicPlayer()

    @Provides
    fun scrubber(): Scrubber = FakeScrubber()

    @Provides
    fun connection(): PlayerConnection = object : PlayerConnection {
        override fun connect() = Unit
        override fun release() = Unit
    }
}
