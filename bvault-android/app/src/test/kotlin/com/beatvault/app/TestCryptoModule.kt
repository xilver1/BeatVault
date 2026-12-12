package com.beatvault.app

import com.beatvault.core.di.CryptoModule
import com.google.crypto.tink.Aead
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

/** No encryption: Robolectric has neither the Keystore nor a working Tink. `:core` tests the real thing. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [CryptoModule::class])
object TestCryptoModule {
    @Provides @Singleton
    fun sessionAead(): Aead = object : Aead {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?) = plaintext
        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?) = ciphertext
    }
}
