package com.beatvault.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.app.ui.welcome.WelcomeTags
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Milestone M1: the app starts and shows the welcome screen (Robolectric). */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class AppLaunchTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    /** It first reads the session from disk, which Compose doesn't know to wait for. */
    @Before
    fun waitForTheStart() = compose.waitUntil(10_000) {
        compose.onAllNodesWithTag(WelcomeTags.SERVER_FIELD).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun showsWelcomeWithDefaultServer() {
        compose.onNodeWithText("Conecta con tu servidor").assertIsDisplayed()
        compose.onNodeWithText("https://192.168.0.200.nip.io").assertIsDisplayed()
    }

    @Test
    fun rejectsPlainHttp() {
        compose.onNodeWithTag(WelcomeTags.SERVER_FIELD).performTextReplacement("http://example.org")
        compose.onNodeWithTag(WelcomeTags.CONTINUE).performClick()
        compose.onNodeWithText("Solo se admiten conexiones seguras (https)").assertIsDisplayed()
    }
}
