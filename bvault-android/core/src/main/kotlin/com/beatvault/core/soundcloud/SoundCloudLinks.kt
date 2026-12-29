package com.beatvault.core.soundcloud

/** The cookie that holds a SoundCloud session, the only one the server needs. */
private const val SESSION_COOKIE = "oauth_token"

/**
 * The session in a `Cookie` header as Android's cookie store gives it
 * (`name=value; name=value`), or null if the user hasn't signed in yet.
 */
fun soundCloudTokenOf(cookies: String?): String? = cookies
    ?.split(';')
    ?.map { it.trim() }
    ?.firstOrNull { it.startsWith("$SESSION_COOKIE=") }
    ?.substringAfter('=')
    ?.trim('"')
    ?.takeIf { it.length >= 20 }

private val PAGE = Regex("""https://(?:m\.|www\.)?soundcloud\.com/[\w-]+(?:/[\w:%.-]+)*/?""")
private val SHORT = Regex("""https://on\.soundcloud\.com/\w+/?""")
private val TRACK = Regex("""https://soundcloud\.com/([\w-]+)/([\w-]+)(?:/s-[\w-]+)?""")
private val NOT_TRACKS = setOf("sets", "likes", "reposts", "tracks", "albums", "popular-tracks", "spotlight", "comments")

/** A track's page, which the server downloads; a set, a profile or a short link is not. */
fun isSoundCloudTrack(url: String): Boolean =
    TRACK.matchEntire(url)?.let { it.groupValues[2] !in NOT_TRACKS && it.groupValues[1] != "discover" } == true

/**
 * The SoundCloud link in text shared from its app or pasted, made canonical: the
 * site without the mobile host, query or fragment. Short `on.soundcloud.com` links
 * are kept as they are, for the server to follow. Null if there is none.
 */
fun findSoundCloudLink(text: String): String? {
    for (word in text.split(Regex("\\s+"))) {
        val clean = word.trim().trimEnd('.', ',', ')', '"', '\'').substringBefore('#')
        SHORT.matchEntire(clean.substringBefore('?'))?.let { return it.value.trimEnd('/') }
        val page = clean.substringBefore('?')
        if (PAGE.matches(page)) {
            return page.replaceFirst("https://m.", "https://").replaceFirst("https://www.", "https://").trimEnd('/')
        }
    }
    return null
}
