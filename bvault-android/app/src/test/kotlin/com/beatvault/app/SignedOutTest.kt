package com.beatvault.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/** A session closed from another device, or expired while the app was not in use. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SignedOutTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Inject lateinit var sessions: SessionManager

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { sessions.save(StoredSession("https://beatvault.invalid", "dj", token = "t1", userId = "u1")) }
    }

    @Test
    fun goesToTheLogin() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Buscar por título").assertIsDisplayed()
            sessions.onUnauthorized("t1")
            compose.onNodeWithText("Inicia sesión").assertIsDisplayed()
        }
    }

    /** The server can answer before the first screen has got as far as listening. */
    @Test
    fun alsoWhenTheServerIsFasterThanTheScreen() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            it.onActivity { sessions.onUnauthorized("t1") }
            compose.mainClock.autoAdvance = true
            compose.onNodeWithText("Inicia sesión").assertIsDisplayed()
        }
    }
}
