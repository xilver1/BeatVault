package com.beatvault.core.server

import com.beatvault.core.server.ServerUrl.ParseError
import com.beatvault.core.server.ServerUrl.Result
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerUrlTest {

    private fun ok(input: String): String =
        (ServerUrl.parse(input) as? Result.Ok)?.url?.value
            ?: throw AssertionError("expected '$input' to be valid, got ${ServerUrl.parse(input)}")

    private fun err(input: String): ParseError =
        (ServerUrl.parse(input) as? Result.Invalid)?.error
            ?: throw AssertionError("expected '$input' to be invalid")

    @Test fun defaultIsValid() = assertEquals(ServerUrl.DEFAULT, ok(ServerUrl.DEFAULT))
    @Test fun bareHostGetsHttps() = assertEquals("https://192.168.0.200.nip.io", ok("192.168.0.200.nip.io"))
    @Test fun trailingSlashRemoved() = assertEquals("https://example.org", ok("https://example.org/"))
    @Test fun whitespaceTrimmed() = assertEquals("https://example.org", ok("  https://example.org  "))
    @Test fun hostLowercased() = assertEquals("https://example.org", ok("https://Example.ORG"))
    @Test fun schemeCaseInsensitive() = assertEquals("https://example.org", ok("HTTPS://example.org"))
    @Test fun customPortKept() = assertEquals("https://example.org:8443", ok("https://example.org:8443"))
    @Test fun defaultPortDropped() = assertEquals("https://example.org", ok("https://example.org:443"))
    @Test fun ipAddressAccepted() = assertEquals("https://192.168.0.200", ok("192.168.0.200"))

    @Test fun emptyRejected() = assertEquals(ParseError.Empty, err("   "))
    @Test fun httpRejected() = assertEquals(ParseError.NotHttps, err("http://example.org"))
    @Test fun otherSchemeRejected() = assertEquals(ParseError.NotHttps, err("ftp://example.org"))
    @Test fun pathRejected() = assertEquals(ParseError.HasPath, err("https://example.org/api"))
    @Test fun queryRejected() = assertEquals(ParseError.HasQueryOrFragment, err("https://example.org?x=1"))
    @Test fun fragmentRejected() = assertEquals(ParseError.HasQueryOrFragment, err("https://example.org#x"))
    @Test fun credentialsRejected() = assertEquals(ParseError.HasCredentials, err("https://u:p@example.org"))
    @Test fun spacesInsideRejected() = assertEquals(ParseError.Malformed, err("https://exa mple.org"))
    @Test fun missingHostRejected() = assertEquals(ParseError.MissingHost, err("https://"))

    @Test
    fun resolveJoinsPaths() {
        val url = ServerUrl.fromTrusted("https://example.org")
        assertEquals("https://example.org/auth/login", url.resolve("/auth/login"))
        assertEquals("https://example.org/health", url.resolve("health"))
    }
}
