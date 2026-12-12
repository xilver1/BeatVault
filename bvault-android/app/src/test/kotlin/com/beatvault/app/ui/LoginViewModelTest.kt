package com.beatvault.app.ui

import com.beatvault.app.FakeAuthService
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.sessionManager
import com.beatvault.app.ui.login.LoginViewModel
import com.beatvault.app.ui.start.StartDestination
import com.beatvault.app.ui.start.StartViewModel
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.session.StoredSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val server = "https://192.168.0.200.nip.io"
    private val loggedIn = StoredSession(server, "dj", "t".repeat(64), "u", "2027-01-01T00:00:00Z")

    @Test
    fun prefillsServerAndLastUsername() = runTest(main.dispatcher) {
        val sessions = sessionManager(StoredSession(server, username = "dj"), backgroundScope)
        val vm = LoginViewModel(FakeAuthService(sessions), sessions)
        advanceUntilIdle()
        assertEquals(server, vm.state.value.server)
        assertEquals("dj", vm.state.value.username)
    }

    @Test
    fun cannotSubmitWithEmptyFields() = runTest(main.dispatcher) {
        val sessions = sessionManager(StoredSession(server), backgroundScope)
        val auth = FakeAuthService(sessions)
        val vm = LoginViewModel(auth, sessions)
        advanceUntilIdle()
        vm.onUsernameChange("   ")
        vm.onPasswordChange("secret123")
        assertFalse(vm.state.value.canSubmit)
        vm.onSubmit()
        advanceUntilIdle()
        assertTrue(auth.logins.isEmpty())
    }

    @Test
    fun successClearsPasswordAndSignalsLoggedIn() = runTest(main.dispatcher) {
        val sessions = sessionManager(StoredSession(server), backgroundScope)
        val auth = FakeAuthService(sessions).apply { loginResult = Outcome.Success(loggedIn) }
        val vm = LoginViewModel(auth, sessions)
        advanceUntilIdle()
        vm.onUsernameChange("dj")
        vm.onPasswordChange("secret123")
        vm.onSubmit()
        assertTrue("shows progress while waiting", vm.state.value.loading)
        advanceUntilIdle()
        assertTrue(vm.state.value.loggedIn)
        assertEquals("", vm.state.value.password)
        assertFalse(vm.state.value.loading)
        assertEquals("secret123", auth.logins.single().third)
    }

    @Test
    fun wrongCredentialsShowError() = runTest(main.dispatcher) {
        val sessions = sessionManager(StoredSession(server), backgroundScope)
        val auth = FakeAuthService(sessions).apply { loginResult = Outcome.Failure(AppError.Unauthorized) }
        val vm = LoginViewModel(auth, sessions)
        advanceUntilIdle()
        vm.onUsernameChange("dj")
        vm.onPasswordChange("wrong-pass")
        vm.onSubmit()
        advanceUntilIdle()
        assertEquals(AppError.Unauthorized, vm.state.value.error)
        assertFalse(vm.state.value.loggedIn)
    }

    @Test
    fun startDestinationFollowsStoredSession() {
        assertEquals(StartDestination.Welcome, StartViewModel.destinationFor(null))
        assertEquals(StartDestination.Login, StartViewModel.destinationFor(StoredSession(server)))
        assertEquals(StartDestination.Home, StartViewModel.destinationFor(loggedIn))
    }
}
