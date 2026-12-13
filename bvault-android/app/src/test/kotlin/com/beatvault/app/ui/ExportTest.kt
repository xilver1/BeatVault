package com.beatvault.app.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.export.ExportRunner
import com.beatvault.app.export.SafUsbAccess
import com.beatvault.app.export.UsbAccess
import com.beatvault.app.ui.export.ExportActions
import com.beatvault.app.ui.export.ExportScreen
import com.beatvault.app.ui.export.ExportUiState
import com.beatvault.app.ui.export.ExportViewModel
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.export.ExportJob
import com.beatvault.core.export.ExportPreview
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.ExportStopped
import com.beatvault.core.export.Exports
import com.beatvault.core.export.UsbPlaylistInfo
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Milestone M8: the export screen, from picking a stick to the result (Robolectric). */
@RunWith(AndroidJUnit4::class)
class ExportTest {
    @get:Rule val compose = createComposeRule()

    private class FakeExports : Exports {
        override val status = MutableStateFlow<ExportStatus>(ExportStatus.Idle)
        var onUsb = listOf(UsbPlaylistInfo("Warm up", 2, "p1"))
        var problem: ExportProblem? = null
        var gate: CompletableDeferred<Unit>? = null
        var asked: List<String>? = null
        var confirmed: ExportJob? = null

        override suspend fun playlistsOn(usb: String): List<UsbPlaylistInfo> {
            problem?.let { throw ExportStopped(it) }
            return onUsb
        }

        override suspend fun prepare(usb: String, playlistIds: List<String>, onProgress: (Int, Int) -> Unit): ExportPreview {
            asked = playlistIds
            onProgress(3, 40)
            gate?.await()
            problem?.let { throw ExportStopped(it) }
            return preview
        }

        override fun confirm(job: ExportJob) {
            confirmed = job
            status.value = ExportStatus.Copying()
        }

        override suspend fun discard() {
            status.value = ExportStatus.Idle
        }
    }

    private class FakeRunner : ExportRunner {
        val calls = mutableListOf<String>()
        override fun start() { calls += "start" }
        override fun cancel() { calls += "cancel" }
    }

    private class FakeUsb(var stick: String?) : UsbAccess {
        override fun remembered() = stick
        override fun remember(picked: Uri) = SafUsbAccess.isStickRoot(picked)
        override fun pickerStart(): Uri? = null
    }

    private val exports = FakeExports()
    private val runner = FakeRunner()
    private val repository = FakePlaylistRepository(
        mapOf(Playlist("p1", "Warm up", 2) to emptyList(), Playlist("p2", "Peak", 3) to emptyList(), Playlist("p3", "Vacía", 0) to emptyList()),
    )

    private fun tree(id: String, authority: String = "com.android.externalstorage.documents") =
        DocumentsContract.buildTreeDocumentUri(authority, id)

    /** The real view model behind the real screen. */
    private fun open(stick: String? = tree("1A2B-3C4D:").toString()): ExportViewModel {
        val vm = ExportViewModel(exports, runner, FakeUsb(stick), repository)
        compose.setContent {
            BvTheme {
                val state by vm.state.collectAsState()
                ExportScreen(
                    state,
                    ExportActions(
                        onReadUsb = vm::onReadUsb, onToggle = vm::onToggle, onPrepare = vm::onPrepare,
                        onBackToChoosing = vm::onBackToChoosing, onConfirm = vm::onConfirm,
                        onResume = vm::onResume, onFinish = vm::onFinish,
                    ),
                )
            }
        }
        compose.waitForIdle()
        return vm
    }

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).performScrollToIfNeeded().assertIsDisplayed()
    private fun tap(text: String) = compose.onNodeWithText(text, substring = true).performScrollToIfNeeded().performClick()
    private fun SemanticsNodeInteraction.performScrollToIfNeeded() = apply {
        runCatching { performScrollTo() }
    }

    @Test
    fun fromChoosingToDone() {
        open()
        shows("En este USB: Warm up")
        shows("ya en el USB")
        compose.onNodeWithText("Vacía").assertIsNotEnabled()
        tap("Peak")
        compose.onNodeWithContentDescription("Preparar 1 playlist").performClick()
        assertEquals(listOf("p2"), exports.asked)

        shows("Se copiarán 3 pistas")
        shows("2 pistas ya están en el USB")
        shows("1 pista se queda fuera porque aún no está analizada")
        assertNull("nothing happens until it is confirmed", exports.confirmed)
        tap("Copiar al USB")
        assertEquals(listOf("start"), runner.calls)
        assertEquals(false, exports.confirmed?.overwriteChangedOutside)

        exports.status.value = ExportStatus.Copying(50_000_000, 100_000_000)
        shows("Copiando al USB")
        exports.status.value = ExportStatus.Waiting(ExportProblem.UsbGone)
        shows("Vuelve a conectar el USB")
        exports.status.value = ExportStatus.Done
        shows("Expúlsalo")
        tap("Hecho")
        shows("En este USB")
    }

    @Test
    fun changesFromAPlayerAreOnlyReplacedIfAsked() {
        open()
        tap("Peak")
        compose.onNodeWithContentDescription("Preparar 1 playlist").performClick()
        shows("1 pista tiene cambios, como cue points")
        compose.onNodeWithText("Sustituir los cambios", substring = true).assertIsOff()
        tap("Sustituir los cambios")
        tap("Copiar al USB")
        assertEquals(true, exports.confirmed?.overwriteChangedOutside)
    }

    @Test
    fun goingBackWhilePreparingForgetsIt() {
        exports.gate = CompletableDeferred()
        val vm = open()
        tap("Peak")
        compose.onNodeWithContentDescription("Preparar 1 playlist").performClick()
        compose.onNodeWithContentDescription("Preparando 3 de 40").assertIsDisplayed()
        compose.onNodeWithContentDescription("Atrás").performClick()
        exports.gate!!.complete(Unit)
        compose.waitForIdle()
        val state = vm.state.value as ExportUiState.Choosing
        assertNull(state.preparing)
        assertEquals("and keeps the choice", setOf("p2"), state.selected)
    }

    @Test
    fun aStoppedCopyCanBeResumedOrLeft() {
        exports.status.value = ExportStatus.Stopped(ExportProblem.Server(AppError.Network))
        open()
        shows("La copia no ha terminado")
        shows("No se puede conectar con el servidor")
        tap("Continuar")
        tap("Dejarlo así")
        compose.waitForIdle()
        assertEquals(listOf("start", "cancel"), runner.calls)
        shows("En este USB")
    }

    @Test
    fun everyReasonNotToUseAStickIsExplained() {
        exports.problem = ExportProblem.ForeignLibrary
        open()
        shows("no la puso BeatVault")
        exports.problem = ExportProblem.UsbGone
        tap("Reintentar")
        shows("No se encuentra el USB")
        exports.problem = null
        tap("Reintentar")
        shows("En este USB")
    }

    @Test
    fun whatDoesNotFitCannotBeCopied() {
        compose.setContent { BvTheme { ExportScreen(ExportUiState.Confirming(preview.copy(bytesMissing = 5_000_000)), ExportActions()) } }
        shows("No cabe")
        compose.onNodeWithText("Copiar al USB").assertIsNotEnabled()
    }

    @Test
    fun onlyTheRootOfAStickWillDo() {
        val vm = open(stick = null)
        shows("Conecta un USB")
        vm.onUsbPicked(null)
        shows("Conecta un USB")
        vm.onUsbPicked(tree("1A2B-3C4D:Contents"))
        shows("Eso no es la raíz")
        vm.onUsbPicked(tree("1A2B-3C4D:"))
        shows("En este USB")

        assertFalse(SafUsbAccess.isStickRoot(tree("primary:")))
        assertFalse(SafUsbAccess.isStickRoot(tree("1A2B-3C4D:", authority = "com.example.cloud")))
    }

    private companion object {
        val preview = ExportPreview(
            job = ExportJob("https://bv.example", "u1", "usb", "e1", emptyList(), emptyMap()),
            newTracks = 3, knownTracks = 2, bytesToWrite = 45_000_000, bytesMissing = 0,
            notAnalyzed = 1, notInLibrary = 0, changedOnPlayer = 1,
        )
    }
}
