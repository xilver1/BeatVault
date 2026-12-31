package com.beatvault.app.ui

import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.beatvault.app.Place
import com.beatvault.app.ui.account.AccountMenu
import com.beatvault.app.ui.account.DevicesRoute
import com.beatvault.app.ui.add.AddRoute
import com.beatvault.app.ui.components.BvBottomBar
import com.beatvault.app.ui.components.BvTab
import com.beatvault.app.ui.downloads.DownloadsRoute
import com.beatvault.app.ui.export.ExportRoute
import com.beatvault.app.ui.imports.ImportRoute
import com.beatvault.app.ui.dj.DjModeButton
import com.beatvault.app.ui.dj.DjRoute
import com.beatvault.app.ui.lab.LabRoute
import com.beatvault.app.ui.library.LibraryRoute
import com.beatvault.app.ui.login.LoginRoute
import com.beatvault.app.ui.ongoing.Corner
import com.beatvault.app.ui.ongoing.FollowOngoingWork
import com.beatvault.app.ui.ongoing.LocalCorner
import com.beatvault.app.ui.ongoing.Ongoing
import com.beatvault.app.ui.ongoing.OngoingViewModel
import com.beatvault.app.ui.player.MiniPlayer
import com.beatvault.app.ui.player.PlayerRoute
import com.beatvault.app.ui.playlists.PlaylistDetailRoute
import com.beatvault.app.ui.playlists.PlaylistsRoute
import com.beatvault.app.ui.soulseek.SoulseekRoute
import com.beatvault.app.ui.soundcloud.SoundCloudRoute
import com.beatvault.app.ui.start.StartDestination
import com.beatvault.app.ui.start.StartViewModel
import com.beatvault.app.ui.welcome.WelcomeRoute
import com.beatvault.app.ui.youtube.YouTubeRoute
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable data object WelcomeDestination
@Serializable data object LoginDestination
@Serializable data object LibraryDestination
@Serializable data object PlaylistsDestination
@Serializable data object AddDestination
@Serializable data object DownloadsDestination
@Serializable data class PlaylistDestination(val id: String)
@Serializable data object PlayerDestination
@Serializable data object DevicesDestination
@Serializable data object YouTubeDestination
@Serializable data object ExportDestination
@Serializable data object LabDestination

/** The DJ mode: sideways, full screen, apart from the rest. */
@Serializable data object DjDestination
/** [prompt] fills in what to look for: the soulseek screen keeps it under that name. */
@Serializable data class SoulseekDestination(val prompt: String = "")
/** The user's SoundCloud, open at [link] if there is one. The view model keeps it under that name. */
@Serializable data class SoundCloudDestination(val link: String = "")
/** A Spotify playlist to import from its [url], or the import [id], open at the track at [position]. */
@Serializable data class ImportDestination(val url: String = "", val id: String = "", val position: Int = -1)

@Composable
fun BeatVaultNavHost(startViewModel: StartViewModel = hiltViewModel(), ongoing: OngoingViewModel = hiltViewModel()) {
    val start by startViewModel.start.collectAsStateWithLifecycle()
    val initial = start
    if (initial == null) {
        Surface(Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        return
    }

    val navController = rememberNavController()
    val destination = navController.currentBackStackEntryAsState().value?.destination
    val insideApp = destination != null &&
        !destination.hasRoute<WelcomeDestination>() && !destination.hasRoute<LoginDestination>()
    LaunchedEffect(insideApp) {
        if (!insideApp) return@LaunchedEffect
        startViewModel.signedIn.first { !it }
        navController.resetTo(LoginDestination)
    }

    // Shared text goes to the Add tab, after logging in if that is what's on screen.
    val sharedText by startViewModel.sharedText.collectAsStateWithLifecycle()
    LaunchedEffect(sharedText, destination) {
        if (sharedText != null && insideApp && !destination.hasRoute<AddDestination>()) {
            // Back to it if it is only covered by another screen: switching tab would restore that screen too.
            if (!navController.popBackStack<AddDestination>(inclusive = false)) navController.selectTab(BvTab.Add)
        }
    }

    FollowOngoingWork(ongoing)
    val goingOn by ongoing.state.collectAsStateWithLifecycle()
    val seeRecent = {
        ongoing.onSeeRecent()
        navController.goTo<LibraryDestination>(BvTab.Library)
    }
    val openExport = {
        // It may be covered by the player.
        if (!navController.popBackStack<ExportDestination>(inclusive = false)) navController.navigate(ExportDestination)
    }
    val requestedPlace by startViewModel.requestedPlace.collectAsStateWithLifecycle()
    LaunchedEffect(requestedPlace, insideApp) {
        val place = requestedPlace
        if (place == null || !insideApp) return@LaunchedEffect
        when (place) {
            Place.Library -> seeRecent()
            Place.Downloads -> navController.goTo<DownloadsDestination>(BvTab.Downloads)
            Place.Export -> openExport()
        }
        startViewModel.onPlaceReached()
    }

    val openPlayer = { navController.navigate(PlayerDestination) { launchSingleTop = true } }
    val openYouTube = { navController.navigate(YouTubeDestination) { launchSingleTop = true } }
    val openDownloads = { navController.selectTab(BvTab.Downloads) }
    val openSoundCloud = { link: String -> navController.navigate(SoundCloudDestination(link)) { launchSingleTop = true } }
    val accountMenu = @Composable {
        DjModeButton(onClick = { navController.navigate(DjDestination) { launchSingleTop = true } })
        AccountMenu(
            onOpenDevices = { navController.navigate(DevicesDestination) { launchSingleTop = true } },
            onOpenYouTube = openYouTube,
            onOpenLab = { navController.navigate(LabDestination) { launchSingleTop = true } },
            onLoggedOut = { navController.resetTo(LoginDestination) },
        )
    }
    // For the screens above the tabs.
    val player = @Composable { Box(Modifier.navigationBarsPadding()) { MiniPlayer(openPlayer) } }
    val bottomBar = @Composable { tab: BvTab ->
        Column {
            MiniPlayer(openPlayer)
            BvBottomBar(tab, navController::selectTab)
        }
    }

    val corner = Corner(if (insideApp) goingOn else Ongoing(), openExport, openDownloads, seeRecent, ongoing::onFilesSeen)
    CompositionLocalProvider(LocalCorner provides corner) { NavHost(
        navController = navController,
        startDestination = when (initial) {
            StartDestination.Welcome -> WelcomeDestination
            StartDestination.Login -> LoginDestination
            StartDestination.Home -> LibraryDestination
        },
    ) {
        composable<WelcomeDestination> {
            WelcomeRoute(onServerConfirmed = { navController.resetTo(LoginDestination) })
        }
        composable<LoginDestination> {
            LoginRoute(
                onLoggedIn = { navController.resetTo(LibraryDestination) },
                onChangeServer = { navController.resetTo(WelcomeDestination) },
            )
        }
        composable<LibraryDestination> {
            LibraryRoute(
                bottomBar = { bottomBar(BvTab.Library) },
                accountMenu = accountMenu,
            )
        }
        composable<PlaylistsDestination> {
            PlaylistsRoute(
                onOpen = { navController.navigate(PlaylistDestination(it)) { launchSingleTop = true } },
                onExport = { navController.navigate(ExportDestination) { launchSingleTop = true } },
                bottomBar = { bottomBar(BvTab.Playlists) },
                accountMenu = accountMenu,
            )
        }
        composable<AddDestination> {
            AddRoute(
                sharedText = sharedText,
                onSharedTextTaken = startViewModel::onSharedTextTaken,
                onOpenYouTubeAccount = openYouTube,
                onOpenSoulseek = { navController.navigate(SoulseekDestination()) { launchSingleTop = true } },
                onImportSpotify = { navController.navigate(ImportDestination(url = it)) },
                onOpenSpotify = { navController.navigate(ImportDestination()) { launchSingleTop = true } },
                onOpenSoundCloud = openSoundCloud,
                onOpenDownloads = openDownloads,
                bottomBar = { bottomBar(BvTab.Add) },
                accountMenu = accountMenu,
            )
        }
        composable<DownloadsDestination> {
            DownloadsRoute(
                onOpenYouTubeAccount = openYouTube,
                onOpenSoundCloud = { openSoundCloud("") },
                onAdd = { navController.selectTab(BvTab.Add) },
                onOpenTrack = {
                    ongoing.onSeeTrack(it)
                    navController.selectTab(BvTab.Library)
                },
                onSearchSoulseek = { navController.navigate(SoulseekDestination(it)) { launchSingleTop = true } },
                onOpenImport = { id, position -> navController.navigate(ImportDestination(id = id, position = position)) },
                bottomBar = { bottomBar(BvTab.Downloads) },
                accountMenu = accountMenu,
            )
        }
        composable<PlaylistDestination> {
            PlaylistDetailRoute(
                // Not popBackStack(): asked twice, that would also close the screen below.
                onBack = { navController.popBackStack<PlaylistDestination>(inclusive = true) },
                onOpenLibrary = { navController.selectTab(BvTab.Library) },
                bottomBar = player,
            )
        }
        composable<DevicesDestination> {
            DevicesRoute(onBack = { navController.popBackStack<DevicesDestination>(inclusive = true) }, bottomBar = player)
        }
        composable<DjDestination> {
            DjRoute(onExit = { navController.popBackStack<DjDestination>(inclusive = true) })
        }
        composable<LabDestination> {
            LabRoute(onBack = { navController.popBackStack<LabDestination>(inclusive = true) })
        }
        composable<YouTubeDestination> {
            YouTubeRoute(onBack = { navController.popBackStack<YouTubeDestination>(inclusive = true) }, bottomBar = player)
        }
        composable<SoulseekDestination> {
            SoulseekRoute(
                onBack = { navController.popBackStack<SoulseekDestination>(inclusive = true) },
                onOpenDownloads = openDownloads,
                bottomBar = player,
            )
        }
        composable<SoundCloudDestination> {
            SoundCloudRoute(
                onBack = { navController.popBackStack<SoundCloudDestination>(inclusive = true) },
                onOpenDownloads = openDownloads,
                bottomBar = player,
            )
        }
        composable<ImportDestination> {
            ImportRoute(
                onBack = { navController.popBackStack<ImportDestination>(inclusive = true) },
                onOpenDownloads = openDownloads,
                bottomBar = player,
            )
        }
        composable<ExportDestination> {
            ExportRoute(onBack = { navController.popBackStack<ExportDestination>(inclusive = true) }, bottomBar = player)
        }
        composable<PlayerDestination>(
            enterTransition = { slideInVertically { it } },
            popExitTransition = { slideOutVertically { it } },
        ) {
            PlayerRoute(onClose = { navController.popBackStack<PlayerDestination>(inclusive = true) })
        }
    } }
}

/** Like [selectTab], but closing what covers the tab, which changing to it would bring back. */
private inline fun <reified T : Any> NavHostController.goTo(tab: BvTab) {
    val onATab = BvTab.entries.any { currentDestination?.hasRoute(it.route()::class) == true }
    if (onATab || !popBackStack<T>(inclusive = false)) selectTab(tab)
}

private fun BvTab.route(): Any = when (this) {
    BvTab.Library -> LibraryDestination
    BvTab.Playlists -> PlaylistsDestination
    BvTab.Add -> AddDestination
    BvTab.Downloads -> DownloadsDestination
}

/** Switches tab, keeping each tab's scroll position and search; Back goes to the library. */
private fun NavHostController.selectTab(tab: BvTab) {
    navigate(tab.route()) {
        popUpTo<LibraryDestination> { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Navigates to [route] and clears the back stack (auth transitions are not "back"-able). */
private fun NavHostController.resetTo(route: Any) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
