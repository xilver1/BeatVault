package com.beatvault.core.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Milestone M12b: what reaches the server out of a browser's cookies. */
class CookiesTest {
    private val signedIn = "YSC=abc; SAPISID=s/1; __Secure-3PAPISID=s/1; __Host-X=h; LOGIN_INFO=AFm:QUQ=="

    @Test
    fun aBrowserSessionBecomesACookiesFile() {
        val lines = cookiesOfBrowser(signedIn, nowSecs = 1_000)!!.lines()
        assertEquals("# Netscape HTTP Cookie File", lines[0])
        assertEquals(".youtube.com\tTRUE\t/\tTRUE\t31537000\tYSC\tabc", lines[1])
        assertEquals("one host only", "www.youtube.com\tFALSE\t/\tTRUE\t31537000\t__Host-X\th", lines[4])
        assertEquals("values keep their equals signs", "AFm:QUQ==", lines[5].substringAfterLast('\t'))
        assertEquals("", lines[6])
    }

    @Test
    fun aVisitorOrAnUnfinishedSignInIsNotAnAccount() {
        assertNull(cookiesOfBrowser(null, 0))
        assertNull(cookiesOfBrowser("", 0))
        assertNull(cookiesOfBrowser("YSC=abc; VISITOR_INFO1_LIVE=x", 0))
        assertNull("not settled yet", cookiesOfBrowser("SAPISID=s", 0))
        assertNull(cookiesOfBrowser("LOGIN_INFO=x", 0))
    }

    private fun line(domain: String, name: String) = "$domain\tTRUE\t/\tTRUE\t1800000000\t$name\tv"

    @Test
    fun onlyYouTubesCookiesLeaveThePhone() {
        val file = listOf(
            "# Netscape HTTP Cookie File",
            "",
            line(".youtube.com", "SAPISID"),
            line("#HttpOnly_.youtube.com", "LOGIN_INFO"),
            line(".mibanco.es", "session"),
            line(".notyoutube.com", "SAPISID"),
            line(".google.com", "SID"),
            "broken line",
        ).joinToString("\r\n")
        assertEquals(
            listOf("# Netscape HTTP Cookie File", line(".youtube.com", "SAPISID"), line("#HttpOnly_.youtube.com", "LOGIN_INFO"), ""),
            cookiesOfFile(file)!!.split("\n"),
        )
    }

    @Test
    fun aFileWithoutAnAccountIsRefused() {
        assertNull(cookiesOfFile(""))
        assertNull(cookiesOfFile("Lista de la compra"))
        assertNull(cookiesOfFile(line(".youtube.com", "YSC")))
        assertNull(cookiesOfFile(line(".google.com", "SAPISID")))
    }
}
