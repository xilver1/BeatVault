package com.beatvault.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.beatvault.app.playback.PlayerConnection
import com.beatvault.app.ui.BeatVaultNavHost
import com.beatvault.app.ui.theme.BvTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sharedText: SharedText
    @Inject lateinit var requestedPlace: RequestedPlace
    @Inject lateinit var player: PlayerConnection

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, whatever the system theme, so the bar icons must be light.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        // Recreated (rotation, process death): the intent was already dealt with.
        if (savedInstanceState == null) take(intent)
        setContent {
            BvTheme {
                BeatVaultNavHost()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        player.connect()
    }

    override fun onStop() {
        player.release()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        // Reopening from recents delivers the last intent again.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        requestedPlace.offer(intent)
        if (intent.action != Intent.ACTION_SEND) return
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { sharedText.offer(it.toString()) }
    }
}
