package com.beatvault.app.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.FakeLibraryRepository
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.track
import com.beatvault.app.ui.export.EditorTags
import com.beatvault.engine.export.KeptTrack
import androidx.compose.ui.test.hasTestTag

import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextInput
import com.beatvault.app.export.ExportRunner
import com.beatvault.app.export.SafUsbAccess
import com.beatvault.app.export.UsbAccess
import com.beatvault.app.ui.export.ExportActions
import com.beatvault.app.ui.export.ExportScreen
import com.beatvault.app.ui.export.ExportUiState
import com.beatvault.app.ui.export.ExportViewModel
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.export.ExportChoice
import com.beatvault.core.export.ExportJob
import com.beatvault.core.export.ExportPreview
import com.beatvault.core.export.ExportProblem
import com.beatvault.core.export.ExportStatus
import com.beatvault.core.export.ExportStopped
import com.beatvault.core.export.Exports
import com.beatvault.core.export.ServerCopy
import com.beatvault.core.export.UsbContents
import com.beatvault.core.export.UsbPlaylistInfo
import com.beatvault.core.library.Playlist
import com.beatvault.core.network.AppError
import com.beatvault.engine.export.UsbMerger.ChangeKind
import com.beatvault.engine.export.UsbMerger.PlaylistChange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Milestones M8 and M9: the export screen, from picking a stick to the result (Robolectric). */
@RunWith(AndroidJUnit4::class)
class ExportTest {
    @get:Rule val compose = createComposeRule()

    private class FakeExports : Exports {
        override val status = MutableStateFlow<ExportStatus>(ExportStatus.Idle)
        var onUsb = listOf(
            UsbPlaylistInfo("Warm up", 2, "p1", ServerCopy.Changed(added = 5, removed = 1, newName = "Calentar")),
            UsbPlaylistInfo("Vieja", 4, "gone", ServerCopy.Gone),
        )
        var kept = emptyList<KeptTrack>()
        var preview = Companion.preview
        var problem: ExportProblem? = null
        var gate: CompletableDeferred<Unit>? = null
        var asked: ExportChoice? = null
        var confirmed: ExportJob? = null

        override suspend fun contentsOf(usb: String): UsbContents {
            problem?.let { throw ExportStopped(it) }
            return UsbContents(onUsb, freeBytes = 12_000_000_000, kept = kept)
        }

        override suspend fun prepare(usb: String, choice: ExportChoice, onProgress: (Int, Int) -> Unit): ExportPreview {
            asked = choice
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
        val vm = ExportViewModel(exports, runner, FakeUsb(stick), repository, FakeLibraryRepository(track("aa", "Mía"), track("bb", "Otra mía")))
        compose.setContent {
            BvTheme {
                val state by vm.state.collectAsState()
                ExportScreen(
                    state,
                    ExportActions(
                        onReadUsb = vm::onReadUsb, onAdd = vm::onAdd, onUpdate = vm::onUpdate,
                        onRemove = vm::onRemove, onUpdateAll = vm::onUpdateAll, onPrepare = vm::onPrepare,
                        onBackToChoosing = vm::onBackToChoosing, onConfirm = vm::onConfirm,
                        onResume = vm::onResume, onFinish = vm::onFinish,
                        onEdit = vm::onEdit, onEditNew = vm::onEditNew, onEditing = vm::onEditing,
                        onEditDone = vm::onEditDone, onEditCancel = vm::onEditCancel, onDropNew = vm::onDropNew,
                    ),
                )
            }
        }
        compose.waitForIdle()
        return vm
    }

    /** The screen of the tests is small, and a list only has the rows that can be seen. */
    private fun find(what: SemanticsMatcher): SemanticsNodeInteraction {
        runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(what) }
        return compose.onNode(what).performScrollToIfNeeded()
    }

    private fun shows(text: String) = find(hasText(text, substring = true)).assertIsDisplayed()
    private fun tap(text: String) = find(hasText(text, substring = true)).performClick()
    private fun chip(name: String) = find(hasContentDescription(name)).performClick()
    private fun review(changes: Int) =
        compose.onNodeWithContentDescription("Revisar $changes cambio" + if (changes > 1) "s" else "").performClick()
    private fun SemanticsNodeInteraction.performScrollToIfNeeded() = apply {
        runCatching { performScrollTo() }
    }

    /** In the editor, which is over the screen and has a list of its own. */
    private fun inEditor(what: SemanticsMatcher): SemanticsNodeInteraction {
        runCatching { compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(what) }
        return compose.onNode(what)
    }

    /** Milestone M24: whoever made it, a playlist on the stick can be edited. */
    @Test
    fun anyPlaylistOnTheStickCanBeEdited() {
        exports.kept = listOf(KeptTrack(1, "Contents/a.mp3", "De rekordbox A"), KeptTrack(2, "Contents/b.mp3", "De rekordbox B"))
        exports.onUsb = listOf(UsbPlaylistInfo("Rekordbox", 2, null, ServerCopy.None, listOf("kept:1", "kept:2")))
        open()
        shows("2 pistas · no viene de BeatVault")
        chip("Editar Rekordbox")
        inEditor(hasContentDescription("Bajar De rekordbox A")).performClick()
        inEditor(hasContentDescription("Quitar De rekordbox A")).performClick()
        inEditor(hasContentDescription("Añadir Mía")).performClick()
        compose.onNodeWithText("Listo").performClick()
        shows("2 pistas · editada a mano")
        review(1)
        assertEquals(ExportChoice(edits = mapOf("Rekordbox" to listOf("kept:2", "aa"))), exports.asked)
    }

    @Test
    fun aNewPlaylistMixesBothAndNeedsItsOwnName() {
        exports.kept = listOf(KeptTrack(1, "Contents/a.mp3", "De rekordbox A"))
        exports.onUsb = listOf(UsbPlaylistInfo("Rekordbox", 1, null, ServerCopy.None, listOf("kept:1")))
        open()
        tap("Nueva playlist en el USB")
        compose.onNodeWithText("Listo").assertIsNotEnabled()
        inEditor(hasTestTag(EditorTags.NAME)).performTextInput("Rekordbox")
        inEditor(hasText("Ya hay una playlist con ese nombre")).assertExists()
        inEditor(hasTestTag(EditorTags.NAME)).performTextInput(" y mías")
        inEditor(hasContentDescription("Añadir Otra mía")).performClick()
        inEditor(hasContentDescription("Añadir De rekordbox A")).performClick()
        compose.onNodeWithText("Listo").performClick()
        shows("2 pistas · nueva")
        review(1)
        assertEquals(ExportChoice(created = mapOf("Rekordbox y mías" to listOf("bb", "kept:1"))), exports.asked)
    }

    @Test
    fun fromChoosingToDone() {
        open()
        shows("En este USB")
        shows("12 GB libres")
        shows("2 pistas · 5 nuevas · 1 quitada · ahora se llama «Calentar»")
        find(hasText("Vacía")).assertIsNotEnabled()
        tap("Peak")
        chip("Actualizar Warm up")
        review(2)
        assertEquals(ExportChoice(add = setOf("p2"), update = setOf("Warm up")), exports.asked)

        shows("Se copiarán 3 pistas")
        shows("2 pistas ya están en el USB")
        shows("1 pista se queda fuera porque aún no está analizada")
        shows("Se añade · 3 pistas · con otro nombre, porque ya hay una «Peak»")
        shows("5 nuevas · 1 quitada · antes se llamaba «Warm up»")
        shows("Se quita del USB")
        shows("1 playlist se queda como está")
        shows("4 pistas están en un formato que muchos reproductores no leen")
        shows("Uno · Dos · Tres y 1 más")
        assertNull("nothing happens until it is confirmed", exports.confirmed)
        tap("Copiar al USB")
        assertEquals(listOf("start"), runner.calls)
        assertEquals(false, exports.confirmed?.overwriteChangedOutside)

        exports.status.value = ExportStatus.Copying(50_000_000, 100_000_000, secondsLeft = 61)
        shows("Copiando al USB")
        shows("Quedan unos 2 min")
        exports.status.value = ExportStatus.Copying(99_000_000, 100_000_000, secondsLeft = 3)
        shows("Queda un minuto o menos")
        exports.status.value = ExportStatus.Waiting(ExportProblem.UsbGone)
        shows("Vuelve a conectar el USB")
        exports.status.value = ExportStatus.Done(playlists = 2, tracks = 14)
        shows("Contiene 14 pistas en 2 playlists")
        shows("Expúlsalo")
        tap("Hecho")
        shows("En este USB")
    }

    @Test
    fun changesFromAPlayerAreOnlyReplacedIfAsked() {
        open()
        tap("Peak")
        review(1)
        shows("1 pista tiene cambios, como cue points")
        compose.onNodeWithText("Sustituir los cambios", substring = true).assertIsOff()
        tap("Sustituir los cambios")
        tap("Copiar al USB")
        assertEquals(true, exports.confirmed?.overwriteChangedOutside)
        assertEquals("each has its own box", false, exports.confirmed?.removeOrphans)
    }

    @Test
    fun whatIsNoLongerUsedIsOnlyDeletedIfAsked() {
        exports.preview = preview.copy(orphanTracks = 2, orphanBytes = 20_000_000)
        open()
        chip("Quitar Vieja del USB")
        review(1)
        assertEquals(ExportChoice(remove = setOf("Vieja")), exports.asked)
        shows("2 pistas ya no estarán en ninguna playlist")
        compose.onNodeWithText("Borrar lo que ya no se usa (20 MB)", substring = true).assertIsOff()
        tap("Borrar lo que ya no se usa")
        tap("Copiar al USB")
        assertEquals(true, exports.confirmed?.removeOrphans)
        assertEquals(false, exports.confirmed?.overwriteChangedOutside)
    }

    @Test
    fun aPlaylistIsEitherUpdatedOrRemoved() {
        val vm = open()
        compose.onNodeWithContentDescription("Actualizar Vieja").assertDoesNotExist()
        fun choice() = (vm.state.value as ExportUiState.Choosing).choice
        chip("Actualizar Warm up")
        chip("Quitar Warm up del USB")
        assertEquals(ExportChoice(remove = setOf("Warm up")), choice())
        chip("Actualizar Warm up")
        assertEquals(ExportChoice(update = setOf("Warm up")), choice())
        chip("Actualizar Warm up")
        assertEquals("neither: it stays as it is", ExportChoice(), choice())
    }

    @Test
    fun allCanBeUpdatedAtOnce() {
        exports.onUsb = listOf("A", "B", "C").map {
            UsbPlaylistInfo(it, 1, it, if (it == "C") ServerCopy.Same else ServerCopy.Changed(1, 0))
        }
        open()
        chip("Quitar A del USB")
        tap("Actualizar todas")
        review(2)
        assertEquals(ExportChoice(update = setOf("A", "B")), exports.asked)
    }

    @Test
    fun theLastPlaylistCannotBeRemovedWithoutAnother() {
        open()
        chip("Quitar Warm up del USB")
        chip("Quitar Vieja del USB")
        shows("El USB necesita al menos una playlist")
        compose.onNodeWithContentDescription("Revisar 2 cambios").assertDoesNotExist()
        tap("Peak")
        review(3)
    }

    @Test
    fun goingBackWhilePreparingForgetsIt() {
        exports.gate = CompletableDeferred()
        val vm = open()
        tap("Peak")
        review(1)
        compose.onNodeWithContentDescription("Preparando 3 de 40").assertIsDisplayed()
        compose.onNodeWithContentDescription("Atrás").performClick()
        exports.gate!!.complete(Unit)
        compose.waitForIdle()
        val state = vm.state.value as ExportUiState.Choosing
        assertNull(state.preparing)
        assertEquals("and keeps the choice", setOf("p2"), state.choice.add)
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
        shows("No se entiende la biblioteca")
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
        compose.onNodeWithText("se borra al final", substring = true).assertDoesNotExist()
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
            changes = listOf(
                PlaylistChange("Calentar", ChangeKind.Updated, added = 5, removed = 1, renamedFrom = "Warm up"),
                PlaylistChange("Peak (2)", ChangeKind.Added, added = 3, renamedFrom = "Peak"),
                PlaylistChange("Vieja", ChangeKind.Removed),
                PlaylistChange("Otra", ChangeKind.Kept),
            ),
            newTracks = 3, knownTracks = 2, bytesToWrite = 45_000_000, bytesMissing = 0,
            notAnalyzed = listOf("h5"), notInLibrary = 0, unplayable = listOf("h1", "h2", "h3", "h4"), changedOnPlayer = listOf("h5"),
            orphanTracks = 0, orphanBytes = 0, titles = mapOf("h1" to "Uno", "h2" to "Dos", "h3" to "Tres"),
        )
    }
}
