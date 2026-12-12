package com.beatvault.app.ui

import com.beatvault.app.FakeAuthService
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.ui.welcome.WelcomeViewModel
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.server.ServerUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WelcomeViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    @Test
    fun invalidUrlShowsErrorWithoutTouchingTheNetwork() = runTest(main.dispatcher) {
        val auth = FakeAuthService()
        val vm = WelcomeViewModel(auth)
        vm.onServerInputChange("http://example.org")
        vm.onContinue()
        advanceUntilIdle()
        assertEquals(ServerUrl.ParseError.NotHttps, vm.state.value.error)
        assertEquals(emptyList<ServerUrl>(), auth.checked)
    }

    @Test
    fun reachableServerIsRememberedAndConfirmed() = runTest(main.dispatcher) {
        val auth = FakeAuthService()
        val vm = WelcomeViewModel(auth)
        vm.onServerInputChange("example.org")
        vm.onContinue()
        advanceUntilIdle()
        val url = ServerUrl.fromTrusted("https://example.org")
        assertEquals(listOf(url), auth.selected)
        assertEquals(url, vm.state.value.confirmed)
        assertFalse(vm.state.value.checking)
    }

    @Test
    fun untrustedCertificateIsReportedAndNotConfirmed() = runTest(main.dispatcher) {
        val auth = FakeAuthService().apply { health = Outcome.Failure(AppError.Tls) }
        val vm = WelcomeViewModel(auth)
        vm.onContinue()
        advanceUntilIdle()
        assertEquals(AppError.Tls, vm.state.value.connectionError)
        assertNull(vm.state.value.confirmed)
        assertEquals(emptyList<ServerUrl>(), auth.selected)
    }

    @Test
    fun editingClearsPreviousErrors() = runTest(main.dispatcher) {
        val auth = FakeAuthService().apply { health = Outcome.Failure(AppError.Network) }
        val vm = WelcomeViewModel(auth)
        vm.onContinue()
        advanceUntilIdle()
        vm.onServerInputChange("other.example.org")
        assertNull(vm.state.value.connectionError)
        assertNull(vm.state.value.error)
    }
}
