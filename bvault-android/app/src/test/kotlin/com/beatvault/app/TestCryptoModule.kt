package com.beatvault.app

import com.beatvault.core.di.CryptoModule
import com.google.crypto.tink.Aead
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

/** Robolectric has no Android Keystore: use an in-memory AES-256-GCM key instead. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [CryptoModule::class])
object TestCryptoModule {
    @Provides @Singleton
    fun sessionAead(): Aead {
        AeadConfig.register()
        return KeysetHandle.newBuilder()
        .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM).withRandomId().makePrimary())
        .build()
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
}
