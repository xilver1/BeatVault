package com.beatvault.core.youtube

/** Any of these identifies a Google account; visitors get cookies too, but not these. */
private val accountCookies = setOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID")

/** YouTube sets it last, once it has made the account its own. */
private const val SIGNED_IN = "LOGIN_INFO"

private const val HEADER = "# Netscape HTTP Cookie File\n"
private const val YEAR_SECS = 365L * 24 * 3600

/**
 * What a browser would send to youtube.com ([header], `name=value; …`) as a
 * cookies.txt, or null while nobody is signed in. A header doesn't carry expiry
 * dates; a year is as good as any, since YouTube ends the session when it wants.
 */
fun cookiesOfBrowser(header: String?, nowSecs: Long): String? {
    val cookies = header.orEmpty().split("; ").mapNotNull { pair ->
        val name = pair.substringBefore('=', "").trim()
        if (name.isEmpty()) null else name to pair.substringAfter('=')
    }.toMap()
    if (cookies.keys.none { it in accountCookies } || SIGNED_IN !in cookies) return null
    return HEADER + cookies.entries.joinToString("") { (name, value) ->
        // "__Host-" cookies belong to one host, not to its subdomains.
        val (domain, subdomains) = if (name.startsWith("__Host-")) "www.youtube.com" to "FALSE" else ".youtube.com" to "TRUE"
        listOf(domain, subdomains, "/", "TRUE", nowSecs + YEAR_SECS, name, value).joinToString("\t", postfix = "\n")
    }
}

/**
 * The part of an exported cookies.txt that matters, or null if it isn't one or has
 * no YouTube account in it. A browser exports the cookies of every site: the rest
 * are none of our business and stay on the phone.
 */
fun cookiesOfFile(text: String): String? {
    val lines = text.lineSequence().map { it.trimEnd('\r') }.filter { line ->
        // Cookies hidden from scripts are marked with a prefix that looks like a comment.
        val fields = line.removePrefix("#HttpOnly_").split('\t')
        val domain = fields.first().removePrefix(".")
        fields.size == 7 && (domain == "youtube.com" || domain.endsWith(".youtube.com"))
    }.toList()
    val names = lines.map { it.split('\t')[5] }
    if (names.none { it in accountCookies }) return null
    return HEADER + lines.joinToString("") { it + "\n" }
}
