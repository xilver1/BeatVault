package com.beatvault.core.youtube

/** Any of these identifies a Google account; visitors get cookies too, but not these. */
private val accountCookies = setOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID")

private const val HEADER = "# Netscape HTTP Cookie File\n"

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
