package com.beatvault.app.ui.soundcloud

import android.annotation.SuppressLint
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.beatvault.app.R
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.soundcloud.soundCloudTokenOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val SIGN_IN_PAGE = "https://soundcloud.com/signin"

/** Where SoundCloud may leave the session: its mobile site is where it comes back to. */
private val SESSION_HOSTS = listOf("https://m.soundcloud.com", "https://soundcloud.com", "https://secure.soundcloud.com")

/**
 * SoundCloud's own sign-in page, by e-mail or with Google, in a window of the
 * app's (milestone M25). The user only signs in: the session is taken from the
 * window's cookies and [onSession] is called once with it. The window's cookies
 * go before and after, so the session lives only on the server.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SoundCloudSignIn(expired: Boolean, onSession: (String) -> Unit, onLeave: () -> Unit, modifier: Modifier = Modifier) {
    var main by remember { mutableStateOf<WebView?>(null) }
    // Google's sign-in opens in a window of its own, over SoundCloud's.
    var popup by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var cleared by remember { mutableStateOf(false) }

    // A session left from before would be taken at once, maybe the one SoundCloud just refused.
    LaunchedEffect(Unit) {
        clearCookies()
        cleared = true
    }
    LaunchedEffect(cleared) {
        if (!cleared) return@LaunchedEffect
        snapshotFlow { main }.filterNotNull().first().loadUrl(SIGN_IN_PAGE)
        while (true) {
            val token = SESSION_HOSTS.firstNotNullOfOrNull { soundCloudTokenOf(CookieManager.getInstance().getCookie(it)) }
            if (token != null) {
                onSession(token)
                break
            }
            delay(500)
        }
    }
    DisposableEffect(Unit) {
        onDispose { CookieManager.getInstance().removeAllCookies(null) }
    }
    BackHandler {
        val open = popup
        val page = main
        when {
            open != null -> popup = null
            page != null && page.canGoBack() -> page.goBack()
            else -> onLeave()
        }
    }

    Column(modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Text(
                stringResource(if (expired) R.string.soundcloud_sign_in_expired else R.string.soundcloud_sign_in_body),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
            )
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f)) {
            AndroidView(
                factory = { context ->
                    WebView(context).also { web ->
                        web.prepare()
                        web.webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                            }
                        }
                        web.webChromeClient = object : WebChromeClient() {
                            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                                val child = WebView(view.context)
                                child.prepare()
                                child.webViewClient = WebViewClient()
                                child.webChromeClient = object : WebChromeClient() {
                                    override fun onCloseWindow(window: WebView) {
                                        if (popup === window) popup = null
                                    }
                                }
                                popup = child
                                (resultMsg.obj as WebView.WebViewTransport).webView = child
                                resultMsg.sendToTarget()
                                return true
                            }
                        }
                        main = web
                    }
                },
                modifier = Modifier.fillMaxSize().testTag(SoundCloudTags.SIGN_IN),
                onRelease = WebView::destroy,
            )
            popup?.let { window ->
                key(window) { AndroidView(factory = { window }, modifier = Modifier.fillMaxSize(), onRelease = WebView::destroy) }
            }
        }
    }
}

/** What SoundCloud's page and Google's window need: scripts, storage, windows and their cookies. */
@SuppressLint("SetJavaScriptEnabled")
private fun WebView.prepare() {
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.setSupportMultipleWindows(true)
    settings.javaScriptCanOpenWindowsAutomatically = true
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
}

private suspend fun clearCookies() = suspendCancellableCoroutine { done ->
    CookieManager.getInstance().removeAllCookies { done.resume(Unit) }
}
