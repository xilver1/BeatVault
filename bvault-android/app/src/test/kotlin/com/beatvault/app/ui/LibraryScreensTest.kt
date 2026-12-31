package com.beatvault.app.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.track
import com.beatvault.app.ui.common.SyncState
import com.beatvault.app.ui.common.formatBpm
import com.beatvault.app.ui.common.formatDuration
import com.beatvault.app.ui.components.DialogTags
import com.beatvault.app.ui.components.QualityTags
import com.beatvault.app.ui.files.ExportFilesActions
import com.beatvault.app.ui.files.ExportFilesState
import com.beatvault.app.ui.files.ExportFilesTags
import com.beatvault.app.ui.library.LibraryActions
import com.beatvault.app.ui.library.LibraryScreen
import com.beatvault.app.ui.library.LibraryTags
import com.beatvault.app.ui.library.LibraryUiState
import com.beatvault.app.ui.playlists.PlaylistDetailActions
import com.beatvault.app.ui.playlists.PlaylistDetailScreen
import com.beatvault.app.ui.playlists.PlaylistDetailUiState
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.Sound
import com.beatvault.core.library.SoundQuality
import com.beatvault.core.library.TrackFilter
import com.beatvault.core.library.TrackSort
import com.beatvault.core.network.AppError
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** Milestone M4: what each state of the screens shows and which actions it offers (Robolectric). */
@RunWith(AndroidJUnit4::class)
class LibraryScreensTest {
    @get:Rule val compose = createComposeRule()

    private val techno = Playlist("p", "Techno", 2)

    private fun library(
        state: LibraryUiState,
        filter: TrackFilter = TrackFilter(),
        actions: LibraryActions = LibraryActions(),
    ) = compose.setContent { BvTheme { Surface { LibraryScreen(state, filter, actions) } } }

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun rowsShowBpmOrWhyThereIsNone() {
        library(
            LibraryUiState(
                listOf(track("a", bpm = 133.0), track("b", title = null, bpm = null, status = AnalysisStatus.Failed)),
            ),
        )
        shows("133")
        shows("Fallida")
        shows("Sin título")
        shows("2 pistas")
    }

    @Test
    fun rowsSayOnlyWhatWasMeasured() {
        val mp3 = { kbps: Int -> Sound.Lossy("mp3", kbps) }
        library(
            LibraryUiState(
                listOf(
                    track("a").copy(quality = SoundQuality(mp3(128), mp3(320), cutoffHz = 16_800, reaches320 = false)),
                    track("b").copy(
                        format = "flac",
                        quality = SoundQuality(mp3(192), Sound.Lossless, cutoffHz = 18_900, reaches320 = false),
                    ),
                ),
            ),
        )
        seen("⚠ MP3 320 · agudos hasta 16,8 kHz, como un MP3 128")
        seen("⚠ FLAC · agudos hasta 18,9 kHz, como un MP3 192")
        compose.onAllNodesWithText("suena", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun anAacIsComparedOnlyByWhereItsTrebleStops() {
        val mp3 = { kbps: Int -> Sound.Lossy("mp3", kbps) }
        library(
            LibraryUiState(
                listOf(
                    // SoundCloud's older AAC: cut where an MP3 128 is, which is all that can be said.
                    track("c").copy(quality = SoundQuality(mp3(128), Sound.Lossy("aac", 160), cutoffHz = 16_521, reaches320 = false)),
                    // An MP3 cut where its own rate cuts is not compared with itself.
                    track("d").copy(quality = SoundQuality(mp3(192), mp3(192), cutoffHz = 19_000, reaches320 = false)),
                ),
            ),
        )
        seen("⚠ AAC 160 · agudos hasta 16,5 kHz, como un MP3 128")
        seen("⚠ MP3 192 · agudos hasta 19 kHz")
        compose.onNodeWithText("19 kHz, como", substring = true).assertDoesNotExist()
        compose.onAllNodesWithTag(QualityTags.LINE)[0].performClick()
        seen("un AAC suele sonar más limpio")
    }

    @Test
    fun rowsSayWhenTheSoundIsAllTheFileSays() {
        library(
            LibraryUiState(
                listOf(
                    track("c").copy(format = "wav", quality = SoundQuality(Sound.Lossless, Sound.Lossless, reaches320 = true)),
                    track("f").copy(quality = SoundQuality(Sound.Lossy("mp3", 320), Sound.Lossy("mp3", 320), cutoffHz = 20_480, reaches320 = true)),
                ),
            ),
        )
        seen("WAV · agudos completos")
        seen("MP3 320 · agudos hasta 20,5 kHz")
        compose.onNodeWithText("⚠", substring = true).assertDoesNotExist()
    }

    @Test
    fun whatCantBeMeasuredIsNotGuessed() {
        library(LibraryUiState(listOf(track("e").copy(quality = SoundQuality(Sound.Unknown, Sound.Lossy("mp3", 320))))))
        seen("Calidad: no se puede saber")
        compose.onNodeWithText("⚠", substring = true).assertDoesNotExist()
    }

    @Test
    fun opusConvertedSaysSo() {
        library(
            LibraryUiState(
                listOf(
                    track("a").copy(
                        quality = SoundQuality(Sound.Opus, Sound.Lossy("mp3", 320), cutoffHz = 20_000, reaches320 = false),
                    ),
                    track("b").copy(
                        format = "flac",
                        quality = SoundQuality(Sound.Opus, Sound.Lossless, cutoffHz = 20_000, reaches320 = false),
                    ),
                ),
            ),
        )
        seen("⚠ MP3 320 · pasó por Opus")
        seen("⚠ FLAC · pasó por Opus")
        compose.onAllNodesWithTag(QualityTags.LINE)[0].performClick()
        seen("Tiene la huella de Opus")
    }

    @Test
    fun theQualityLineOpensItsCard() {
        library(
            LibraryUiState(
                listOf(
                    track("a").copy(
                        format = "flac",
                        quality = SoundQuality(
                            soundsLike = Sound.Lossy("mp3", 128),
                            claims = Sound.Lossless,
                            cutoffHz = 16_812,
                            sampleRate = 96_000,
                            realSampleRate = 44_100,
                            bits = 24,
                            realBits = 16,
                            clipped = 1,
                            reaches320 = false,
                        ),
                    ),
                ),
            ),
        )
        compose.onNodeWithTag(QualityTags.LINE).performClick()
        compose.onNodeWithTag(QualityTags.SHEET).assertExists()
        seen("El archivo dice: FLAC")
        seen("Hasta 16,8 kHz")
        seen("Por encima de 16,8 kHz no hay nada")
        seen("96 kHz, pero no tiene nada más de lo que cabe en 44,1")
        seen("24, pero usa 16")
        seen("1 momento aplanado")
    }

    /** On a small test screen the rows and facts lower down are there, scrolled away. */
    private fun seen(text: String) {
        compose.onNodeWithText(text, substring = true).assertExists()
    }

    @Test
    fun offlineKeepsTheListAndSaysSo() {
        library(LibraryUiState(listOf(track("a")), sync = SyncState(error = AppError.Network)))
        shows("Track a")
        shows("Mostrando la última copia guardada")
    }

    @Test
    fun offlineWithNothingCachedOffersToRetry() {
        var retried = false
        library(
            LibraryUiState(emptyList(), sync = SyncState(error = AppError.Network)),
            actions = LibraryActions(onRefresh = { retried = true }),
        )
        compose.onNodeWithText("Reintentar").performClick()
        assertEquals(true, retried)
    }

    @Test
    fun aNewOrderStartsFromTheTopButARefreshStaysPut() {
        val tracks = (10..60).map { track("$it") }
        var state by mutableStateOf(LibraryUiState(tracks))
        compose.setContent { BvTheme { LibraryScreen(state, TrackFilter(), LibraryActions()) } }
        compose.onNodeWithTag(LibraryTags.LIST).performScrollToNode(hasText("Track 60"))

        state = state.copy(tracks = tracks + track("61"))
        shows("Track 60")

        state = state.copy(tracks = tracks.reversed(), appliedFilter = TrackFilter(sort = TrackSort.Bpm))
        shows("Track 60")
        compose.onNodeWithText("Track 10").assertDoesNotExist()

        state = state.copy(tracks = tracks, appliedFilter = TrackFilter())
        shows("Track 10")
    }

    @Test
    fun atTheTopANewTrackComesIntoView() {
        val tracks = (10..60).map { track("$it") }
        var state by mutableStateOf(LibraryUiState(tracks))
        compose.setContent { BvTheme { LibraryScreen(state, TrackFilter(), LibraryActions()) } }
        shows("Track 10")

        state = state.copy(tracks = listOf(track("new")) + tracks)
        shows("Track new")
    }

    @Test
    fun aTapPlaysALongPressSelectsAndThenTapsSelectToo() {
        val (played, toggled) = mutableListOf<String>() to mutableListOf<String>()
        var state by mutableStateOf(LibraryUiState(listOf(track("a"), track("b")), playing = "b"))
        val actions = LibraryActions(onPlay = { played += it }, onToggle = { toggled += it })
        compose.setContent { BvTheme { LibraryScreen(state, TrackFilter(), actions) } }
        compose.onNodeWithContentDescription("Sonando").assertIsDisplayed()
        compose.onNodeWithText("Track a").performClick()
        assertEquals(listOf("a") to emptyList<String>(), played to toggled)

        compose.onNodeWithText("Track a").performTouchInput { longClick() }
        assertEquals(listOf("a"), toggled)
        state = state.copy(selection = setOf("a"))
        compose.onNodeWithText("Track a").assertIsOn()
        compose.onNodeWithText("Track b").assertIsOff().performClick()
        assertEquals(listOf("a") to listOf("a", "b"), played to toggled)
    }

    @Test
    fun noResultsIsNotAnEmptyLibrary() {
        library(LibraryUiState(emptyList()), TrackFilter(query = "zzz"))
        shows("Sin resultados")
    }

    @Test
    fun addsTheSelectionToAnExistingPlaylist() {
        var chosen = ""
        library(
            LibraryUiState(listOf(track("a")), playlists = listOf(techno), selection = setOf("a")),
            actions = LibraryActions(onAddSelectionTo = { chosen = it }),
        )
        shows("1 seleccionada")
        compose.onNodeWithText("Track a").assertIsOn()
        compose.onNodeWithContentDescription("Añadir a una playlist").performClick()
        compose.onNodeWithText("Techno").performClick()
        assertEquals("Techno", chosen)
    }

    @Test
    fun aNewPlaylistCannotTakeAnExistingName() {
        var chosen = ""
        library(
            LibraryUiState(listOf(track("a")), playlists = listOf(techno), selection = setOf("a")),
            actions = LibraryActions(onAddSelectionTo = { chosen = it }),
        )
        compose.onNodeWithContentDescription("Añadir a una playlist").performClick()
        compose.onNodeWithText("Nueva playlist").performClick()
        compose.onNodeWithText("Crear").assertIsNotEnabled()

        compose.onNodeWithTag(DialogTags.NAME).performTextReplacement(" Techno ")
        shows("Ya tienes una playlist con ese nombre")
        compose.onNodeWithText("Crear").assertIsNotEnabled()

        compose.onNodeWithTag(DialogTags.NAME).performTextReplacement(" House ")
        compose.onNodeWithText("Crear").assertIsEnabled().performClick()
        assertEquals("House", chosen)
    }

    @Test
    fun selectedTracksCanBeSharedOrSaved() {
        var shared = 0
        library(
            LibraryUiState(listOf(track("a"), track("b")), selection = setOf("a")),
            actions = LibraryActions(
                export = ExportFilesActions(onShare = { shared++ }),
            ),
        )
        compose.onNodeWithContentDescription("Compartir los archivos").performClick()
        compose.onNodeWithTag(ExportFilesTags.SHARE).performClick()
        assertEquals(1, shared)
        compose.onNodeWithContentDescription("Compartir los archivos").performClick()
        // It opens Android's folder picker, which is not the app's to test.
        compose.onNodeWithTag(ExportFilesTags.SAVE).assertIsDisplayed()
        shows("Guardar en el móvil")
    }

    @Test
    fun aWholePlaylistCanBeSharedWithoutSelectingAndWhileItIsPreparedItSaysSo() {
        var cancelled = false
        compose.setContent {
            BvTheme {
                PlaylistDetailScreen(
                    PlaylistDetailUiState(loaded = true, playlist = techno, tracks = listOf(track("a"), track("b"))),
                    PlaylistDetailActions(export = ExportFilesActions(onCancelShare = { cancelled = true })),
                    exportFiles = ExportFilesState(preparing = 1 to 2),
                )
            }
        }
        compose.onNodeWithContentDescription("Compartir los archivos de la playlist").assertIsDisplayed()
        shows("Preparando los archivos")
        shows("1/2")
        compose.onNodeWithText("Cancelar").performClick()
        assertEquals(true, cancelled)
    }

    @Test
    fun deletingAPlaylistAsksFirst() {
        var deleted = false
        compose.setContent {
            BvTheme {
                PlaylistDetailScreen(
                    PlaylistDetailUiState(loaded = true, playlist = techno, tracks = listOf(track("a"), track("b"))),
                    PlaylistDetailActions(onDelete = { deleted = true }),
                )
            }
        }
        shows("12:00")
        compose.onNodeWithContentDescription("Eliminar playlist").performClick()
        shows("¿Eliminar «Techno»?")
        assertEquals(false, deleted)
        compose.onNodeWithText("Eliminar").performClick()
        assertEquals(true, deleted)
    }

    @Test
    fun formats() {
        assertEquals("6:12", formatDuration(372.4))
        assertEquals("1:00:00", formatDuration(3599.6))
        assertEquals("0:05", formatDuration(5.0))
        assertEquals("128", formatBpm(127.98, Locale.forLanguageTag("es")))
        assertEquals("127,5", formatBpm(127.5, Locale.forLanguageTag("es")))
    }

    @Test
    fun theNewestAreToldApartByDay() {
        val today = java.time.Instant.now()
        val tracks = listOf(track("a").copy(addedAt = today), track("b").copy(addedAt = today.minusSeconds(86_400)))
        val recent = mutableListOf<Boolean>()
        var state by mutableStateOf(LibraryUiState(tracks))
        compose.setContent {
            BvTheme { Surface { LibraryScreen(state, state.appliedFilter, LibraryActions(onOnlyRecentChange = { recent += it })) } }
        }
        shows("Hoy")
        shows("Ayer")
        compose.onNodeWithText("Últimos 7 días").performClick()
        assertEquals(listOf(true), recent)
        state = LibraryUiState(tracks, TrackFilter(sort = TrackSort.Title))
        compose.onNodeWithText("Hoy").assertDoesNotExist()
    }

    @Test
    fun goesToTheTrackTheUserCameToSee() {
        var shown = false
        library(
            LibraryUiState((1..80).map { track("$it") }, highlighted = "70"),
            actions = LibraryActions(onHighlightShown = { shown = true }),
        )
        shows("Track 70")
        compose.waitUntil(6_000) { shown }
    }
}
