package com.beatvault.app

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import javax.inject.Inject

/** The "Share" entry point. Logged out here, so the text has to wait. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SharedTextTest {
    @get:Rule val hiltRule = HiltAndroidRule(this)
    @Inject lateinit var sharedText: SharedText

    @Before
    fun setUp() = hiltRule.inject()

    private fun share(text: String?) =
        Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    @Test
    fun sharedTextWaitsForTheLoginAndRotationDoesNotRepeatIt() {
        ActivityScenario.launch<MainActivity>(share("https://youtu.be/x")).use { activity ->
            assertEquals("https://youtu.be/x", sharedText.pending.value)
            sharedText.taken()
            activity.recreate()
            assertNull(sharedText.pending.value)
        }
    }

    @Test
    fun reopeningFromRecentsDoesNotRepeatIt() {
        val replayed = share("https://youtu.be/x").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        ActivityScenario.launch<MainActivity>(replayed).use { assertNull(sharedText.pending.value) }
    }

    @Test
    fun nothingUsableIsNothingPending() {
        ActivityScenario.launch<MainActivity>(share(null)).use { assertNull(sharedText.pending.value) }
        sharedText.offer("   ")
        assertNull(sharedText.pending.value)
    }
}
