package com.beatvault.app.ui.youtube

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.beatvault.app.R
import com.beatvault.app.ui.components.BvIconButton

private const val SIGN_IN = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"
private const val YOUTUBE = "https://www.youtube.com"

/**
 * Google's own sign-in page. The password goes to Google and nowhere else; what the
 * app takes is the session it leaves behind. [onCookies] gets what YouTube would be
 * sent after each page, and says whether that was it.
 */
@SuppressLint("SetJavaScriptEnabled") // Google's page doesn't work without it.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeSignIn(onCookies: (String?) -> Boolean, onClose: () -> Unit) {
    val cookiesFound by rememberUpdatedState(onCookies)
    var loading by remember { mutableStateOf(true) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    BackHandler { browser?.takeIf { it.canGoBack() }?.goBack() ?: onClose() }
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.youtube_connect)) },
                navigationIcon = { BvIconButton(R.drawable.ic_close, stringResource(R.string.action_cancel), onClose) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        // Google turns away browsers embedded in apps, which is what these two marks say.
                        settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
                        webViewClient = object : WebViewClient() {
                            private var done = false

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { loading = true }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                if (done || !cookiesFound(CookieManager.getInstance().getCookie(YOUTUBE))) return
                                done = true
                                forgetEverything()
                            }
                        }
                        loadUrl(SIGN_IN)
                        browser = this
                    }
                },
                onRelease = { view ->
                    browser = null
                    view.stopLoading()
                    view.destroy()
                    forgetEverything()
                },
            )
        }
    }
}

/** The session now belongs to the server, or was abandoned half way. */
private fun forgetEverything() {
    CookieManager.getInstance().apply {
        removeAllCookies(null)
        flush()
    }
    WebStorage.getInstance().deleteAllData()
}
