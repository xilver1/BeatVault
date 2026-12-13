package com.beatvault.core.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Milestone M12b: what reaches the server out of an exported cookies.txt. */
class CookiesTest {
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
