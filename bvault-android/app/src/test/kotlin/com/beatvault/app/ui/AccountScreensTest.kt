package com.beatvault.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.ui.account.DevicesScreen
import com.beatvault.app.ui.account.DevicesUiState
import com.beatvault.app.ui.account.DevicesViewModel
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.app.ui.youtube.YouTubeActions
import com.beatvault.app.ui.youtube.YouTubeScreen
import com.beatvault.app.ui.youtube.YouTubeUiState
import com.beatvault.core.auth.Device
import com.beatvault.core.auth.Devices
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.youtube.YouTubePlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** Milestones M3 and M12b: devices and the YouTube account (Robolectric). */
@RunWith(AndroidJUnit4::class)
class AccountScreensTest {
    @get:Rule val compose = createComposeRule()

    private val phone = Device("1", "Pixel", Instant.now(), current = true)
    private val tablet = Device("2", "Tablet", Instant.now().minusSeconds(7200), current = false)

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun anotherDeviceIsSignedOutAfterAsking() {
        val out = mutableListOf<Device>()
        compose.setContent { BvTheme { DevicesScreen(DevicesUiState(listOf(phone, tablet)), {}, {}, { out += it }) } }
        shows("Este móvil")
        // One only: this phone has none.
        compose.onAllNodesWithText("Cerrar sesión").assertCountEquals(1)
        compose.onNodeWithText("Cerrar sesión").performClick()
        shows("¿Cerrar la sesión de «Tablet»?")
        assertTrue(out.isEmpty())
        compose.onAllNodesWithText("Cerrar sesión")[1].performClick()
        assertEquals(listOf(tablet), out)
    }

    @Test
    fun aDeviceAlreadyGoneIsAlsoTakenOffTheList() {
        var answer: Outcome<Unit> = Outcome.Failure(AppError.Network)
        val vm = DevicesViewModel(
            object : Devices {
                override suspend fun list() = Outcome.Success(listOf(phone, tablet))
                override suspend fun signOut(id: String) = answer
            },
        )
        compose.waitForIdle()
        vm.onSignOut(tablet)
        compose.waitForIdle()
        assertEquals(2, vm.state.value.devices!!.size)
        assertEquals(UiMessage.Failed(AppError.Network), vm.message.value)
        answer = Outcome.Failure(AppError.NotFound)
        vm.onSignOut(tablet)
        compose.waitForIdle()
        assertEquals(listOf(phone), vm.state.value.devices)
        assertEquals(UiMessage.SignedOut("Tablet"), vm.message.value)
    }

    @Test
    fun theAccountExplainsItselfAndListsItsPlaylists() {
        var signIns = 0
        compose.setContent { BvTheme { YouTubeScreen(YouTubeUiState.Disconnected(expired = true), YouTubeActions(onSignIn = { signIns++ })) } }
        shows("YouTube ha cerrado la sesión")
        shows("La contraseña solo la ve Google")
        compose.onNodeWithText("Conectar con YouTube").performClick()
        assertEquals(1, signIns)
    }

    @Test
    fun aPlaylistCanBeOpened() {
        val list = YouTubePlaylist("Techno 2026", "u", 48)
        var opened: YouTubePlaylist? = null
        compose.setContent { BvTheme { YouTubeScreen(YouTubeUiState.Connected(listOf(list)), YouTubeActions(onOpenPlaylist = { opened = it })) } }
        shows("48 vídeos")
        shows("Desconectar")
        compose.onNodeWithText("Techno 2026").performClick()
        assertEquals(list, opened)
    }
}
