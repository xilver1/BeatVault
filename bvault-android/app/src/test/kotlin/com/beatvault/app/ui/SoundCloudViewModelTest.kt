package com.beatvault.app.ui

import androidx.lifecycle.SavedStateHandle
import com.beatvault.app.FakeDownloads
import com.beatvault.app.FakePlaylistRepository
import com.beatvault.app.FakeSoundCloud
import com.beatvault.app.MainDispatcherRule
import com.beatvault.app.monitor
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.components.VideoStatus
import com.beatvault.app.ui.soundcloud.SoundCloudAccount
import com.beatvault.app.ui.soundcloud.SoundCloudTab
import com.beatvault.app.ui.soundcloud.SoundCloudViewModel
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.soundcloud.SoundCloud
import com.beatvault.core.soundcloud.SoundCloudPlaylist
import com.beatvault.core.soundcloud.SoundCloudQuality
import com.beatvault.core.soundcloud.SoundCloudTrack
import com.beatvault.core.soundcloud.TrackList
import com.beatvault.core.soundcloud.TrackPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Milestone M25: SoundCloud with the user's own account. */
@OptIn(ExperimentalCoroutinesApi::class)
class SoundCloudViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val soundCloud = FakeSoundCloud()
    private val playlists = FakePlaylistRepository()

    private fun track(name: String, quality: SoundCloudQuality = SoundCloudQuality.Aac160) =
        SoundCloudTrack("https://soundcloud.com/a/$name", name, quality = quality)

    private val original = track("original", SoundCloudQuality.Original)
    private val stream = track("stream")
    private val drm = track("drm", SoundCloudQuality.Drm)
    private val preview = track("preview", SoundCloudQuality.Preview)

    private fun TestScope.viewModel(link: String? = null) =
        SoundCloudViewModel(soundCloud, FakeDownloads(), playlists, monitor(), SavedStateHandle(mapOf("link" to link))).also { vm ->
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
        }

    @Test
    fun withoutASessionTheWindowOpensAndItsSessionGoesToTheServer() = runTest {
        soundCloud.status = Outcome.Success(SoundCloud.Status.Missing)
        soundCloud.likes = mapOf(null to Outcome.Success(TrackPage(listOf(stream), null)))
        val vm = viewModel()
        assertEquals(SoundCloudAccount.SigningIn(expired = false), vm.state.value.account)
        assertEquals("nothing is read before", emptyList<String?>(), soundCloud.likesAsked)

        vm.onSignedIn("2-123456-789-abcdefghijkl")
        vm.onSignedIn("2-123456-789-abcdefghijkl") // the window may find it twice
        runCurrent()
        assertEquals(listOf("2-123456-789-abcdefghijkl"), soundCloud.tokens)
        assertEquals(SoundCloudAccount.Ready, vm.state.value.account)
        assertEquals(listOf(stream), vm.state.value.likes.tracks)
    }

    @Test
    fun aSessionSoundCloudEndsOpensTheWindowAgain() = runTest {
        soundCloud.status = Outcome.Success(SoundCloud.Status.Expired)
        assertEquals(SoundCloudAccount.SigningIn(expired = true), viewModel().state.value.account)

        soundCloud.status = Outcome.Success(SoundCloud.Status.Connected)
        soundCloud.likes = mapOf(null to Outcome.Failure(AppError.SoundCloudSignIn))
        assertEquals("ended halfway", SoundCloudAccount.SigningIn(expired = true), viewModel().state.value.account)
    }

    @Test
    fun likesComeAPageAtATime() = runTest {
        soundCloud.likes = mapOf(
            null to Outcome.Success(TrackPage(listOf(original, stream), "page2")),
            "page2" to Outcome.Success(TrackPage(listOf(stream, drm), null)),
        )
        val vm = viewModel()
        vm.onMoreLikes()
        runCurrent()
        vm.onMoreLikes() // there are no more
        runCurrent()
        assertEquals(listOf(null, "page2"), soundCloud.likesAsked)
        assertEquals("each once", listOf(original, stream, drm), vm.state.value.likes.tracks)
    }

    @Test
    fun onlyWhatCanBeDownloadedAndIsntHereCanBeChosen() = runTest {
        soundCloud.likes = mapOf(null to Outcome.Success(TrackPage(listOf(original, stream, drm, preview, track("owned")), null)))
        soundCloud.downloaded = setOf("https://soundcloud.com/a/owned")
        val vm = viewModel()
        listOf(drm, preview, track("owned")).forEach(vm::onToggle)
        runCurrent()
        assertEquals(emptySet<String>(), vm.state.value.selection)
        assertEquals(VideoStatus.Owned, vm.state.value.statusOf(track("owned")))

        vm.onToggleAll()
        runCurrent()
        assertEquals(setOf(original.url, stream.url), vm.state.value.selection)
        vm.onDownload(null)
        runCurrent()
        assertEquals(listOf(listOf(original.url, stream.url) to emptyList<String>()), soundCloud.downloads)
        assertTrue(vm.message.value is UiMessage.DownloadsStarted)
        assertEquals(emptySet<String>(), vm.state.value.selection)
    }

    @Test
    fun aPlaylistOpensAllChosenAndGoesWholeIntoOne() = runTest {
        val set = SoundCloudPlaylist("Warm up", "https://soundcloud.com/a/sets/warm-up", SoundCloudPlaylist.Kind.Liked, 3)
        soundCloud.playlists = Outcome.Success(listOf(set))
        soundCloud.lists = mapOf(set.url to Outcome.Success(TrackList("Warm up", set.url, listOf(original, drm, track("owned")))))
        soundCloud.downloaded = setOf("https://soundcloud.com/a/owned")
        val vm = viewModel()
        vm.onTab(SoundCloudTab.Playlists)
        runCurrent()
        assertEquals(listOf(set), vm.state.value.playlists)

        vm.onOpen(set)
        runCurrent()
        assertEquals(setOf(original.url), vm.state.value.selection)
        vm.onDownloadToNew("Warm up")
        runCurrent()
        // What is here already goes along, only to be filed in the playlist.
        assertEquals(listOf(listOf(original.url, "https://soundcloud.com/a/owned") to listOf("Warm up")), soundCloud.downloads)
        vm.onClose()
        runCurrent()
        assertEquals(null, vm.state.value.opened)
    }

    @Test
    fun theSearchFindsTracksOrOpensALink() = runTest {
        soundCloud.found = Outcome.Success(TrackPage(listOf(stream), "more"))
        val vm = viewModel()
        vm.onTab(SoundCloudTab.Search)
        vm.onQueryChange(" nu skool breaks ")
        vm.onSearch()
        runCurrent()
        vm.onMoreResults()
        runCurrent()
        assertEquals(listOf("nu skool breaks" to null, "nu skool breaks" to "more"), soundCloud.searches)

        val link = "https://soundcloud.com/a/sets/b"
        soundCloud.lists = mapOf(link to Outcome.Success(TrackList("B", link, listOf(original))))
        vm.onQueryChange("https://m.soundcloud.com/a/sets/b?si=1")
        vm.onSearch()
        runCurrent()
        assertEquals("B", vm.state.value.opened?.title)
        assertEquals(2, soundCloud.searches.size)
    }

    @Test
    fun aSharedLinkOpensOnceSignedIn() = runTest {
        val link = "https://soundcloud.com/a/original"
        soundCloud.lists = mapOf(link to Outcome.Success(TrackList("", link, listOf(original))))
        val vm = viewModel(link)
        assertEquals("a track has no title of its own", link, vm.state.value.opened?.title)
        assertEquals(listOf(original), vm.state.value.opened?.tracks)
    }

    @Test
    fun signingOutForgetsTheSession() = runTest {
        var left = false
        val vm = viewModel()
        vm.onSignOut { left = true }
        runCurrent()
        assertTrue(soundCloud.signedOut && left)
    }
}
