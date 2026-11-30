package elovaire.music.droidbeauty.app.data.network

import java.net.IDN
import java.net.URL
import java.util.Locale

/** URL allowlists for app initiated public metadata and image requests. */
internal object PublicServiceUrlPolicy {
    fun lyrics(url: URL): Boolean = allowed(url, setOf("lrclib.net")) &&
        url.path == "/api/get"

    fun youtubeMusicSearch(url: URL): Boolean = allowed(url, setOf("music.youtube.com")) &&
        url.path == "/youtubei/v1/search"

    fun artistMetadata(url: URL): Boolean {
        if (!allowed(url, setOf("musicbrainz.org", "www.wikidata.org")) &&
            !allowedWikipediaHost(url)
        ) return false
        val path = url.path
        return when (canonicalHost(url.host)) {
            "musicbrainz.org" -> path.startsWith("/ws/2/artist/") || path.startsWith("/ws/2/release-group/")
            "www.wikidata.org" -> path == "/w/api.php"
            else -> path.startsWith("/api/rest_v1/page/summary/") ||
                path == "/w/rest.php/v1/search/page"
        }
    }

    fun audiobookMetadata(url: URL): Boolean {
        if (!allowed(url, setOf("www.googleapis.com", "openlibrary.org"))) return false
        return when (canonicalHost(url.host)) {
            "www.googleapis.com" -> url.path == "/books/v1/volumes"
            "openlibrary.org" -> url.path == "/search.json" ||
                OPEN_LIBRARY_WORK_PATH.matches(url.path)
            else -> false
        }
    }

    fun artistImage(url: URL): Boolean {
        if (!isAllowedHttpsUrl(url)) return false
        val host = canonicalHost(url.host) ?: return false
        return IMAGE_CDN_SUFFIXES.any { suffix -> host == suffix || host.endsWith(".$suffix") } &&
            url.path.startsWith("/") && !url.path.contains('\\')
    }

    private fun allowedWikipediaHost(url: URL): Boolean {
        if (!isAllowedHttpsUrl(url)) return false
        val host = canonicalHost(url.host) ?: return false
        return host.endsWith(".wikipedia.org") &&
            host.removeSuffix(".wikipedia.org").matches(WIKIPEDIA_LANGUAGE_LABEL)
    }

    private fun allowed(url: URL, hosts: Set<String>): Boolean {
        if (!isAllowedHttpsUrl(url)) return false
        return canonicalHost(url.host)?.let(hosts::contains) == true
    }

    private fun isAllowedHttpsUrl(url: URL): Boolean {
        val external = url.toExternalForm()
        if (external.any { it.isISOControl() || it.isWhitespace() }) return false
        val unsafeAuthority = url.userInfo != null || url.ref != null || !hasSupportedHttpsPort(url)
        if (!url.protocol.equals("https", ignoreCase = true) || unsafeAuthority || url.path.contains('\\')) return false
        return canonicalHost(url.host) != null
    }

    private fun hasSupportedHttpsPort(url: URL): Boolean = url.port == -1 || url.port == 443

    private fun canonicalHost(host: String): String? {
        if (host.isBlank() || host.endsWith("..")) return null
        val withoutRootDot = host.removeSuffix(".")
        if (withoutRootDot.isBlank() || withoutRootDot.contains("..")) return null
        return runCatching { IDN.toASCII(withoutRootDot, IDN.USE_STD3_ASCII_RULES) }
            .getOrNull()
            ?.lowercase(Locale.ROOT)
            ?.takeIf(String::isNotBlank)
    }

    private val IMAGE_CDN_SUFFIXES = setOf("ggpht.com", "googleusercontent.com", "ytimg.com")
    private val WIKIPEDIA_LANGUAGE_LABEL = Regex("[a-z0-9-]+")
    private val OPEN_LIBRARY_WORK_PATH = Regex("/works/[A-Za-z0-9_-]+\\.json")
}
