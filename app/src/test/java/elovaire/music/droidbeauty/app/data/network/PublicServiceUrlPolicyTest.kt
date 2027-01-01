package elovaire.music.droidbeauty.app.data.network

import java.net.URL
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicServiceUrlPolicyTest {
    @Test
    fun albumArtAllowsArchiveThumbnailRedirectsOnly() {
        val id = "11111111-1111-1111-1111-111111111111"
        val thumbnail = "mbid-$id/mbid-$id-123_thumb250.jpg"
        fun allowed(url: String) = PublicServiceUrlPolicy.albumCover(URL(url))
        assertTrue(allowed("https://coverartarchive.org/release-group/$id/front-250"))
        assertTrue(allowed("https://archive.org/download/$thumbnail"))
        assertTrue(allowed("https://dn721608.ca.archive.org/0/items/$thumbnail"))
        assertFalse(allowed("https://archive.org.example/download/$thumbnail"))
        assertFalse(allowed("http://archive.org/download/$thumbnail"))
        assertFalse(allowed("https://archive.org/download/$thumbnail?other=1"))
        assertFalse(allowed("https://archive.org/download/mbid-$id/unrelated.jpg"))
    }

    @Test
    fun providerPoliciesAllowOnlyExpectedHostsAndPaths() {
        assertTrue(PublicServiceUrlPolicy.lyrics(URL("https://lrclib.net/api/get?track_name=demo")))
        assertTrue(PublicServiceUrlPolicy.youtubeMusicSearch(URL("https://music.youtube.com/youtubei/v1/search")))
        assertTrue(PublicServiceUrlPolicy.artistMetadata(URL("https://musicbrainz.org/ws/2/artist/")))
        assertTrue(PublicServiceUrlPolicy.artistMetadata(URL("https://en.wikipedia.org/api/rest_v1/page/summary/Artist")))
        assertTrue(PublicServiceUrlPolicy.audiobookMetadata(URL("https://www.googleapis.com/books/v1/volumes?q=demo")))
        assertTrue(PublicServiceUrlPolicy.audiobookMetadata(URL("https://openlibrary.org/works/OL123W.json")))
        assertTrue(PublicServiceUrlPolicy.artistImage(URL("https://lh3.googleusercontent.com/a/photo.jpg")))
        assertTrue(PublicServiceUrlPolicy.artistImage(URL("https://yt3.ggpht.com/a/photo.jpg")))
    }

    @Test
    fun providerPoliciesRejectUnexpectedDestinationsAndAmbiguousAuthorities() {
        listOf(
            "http://lrclib.net/api/get",
            "https://lrclib.net.evil.test/api/get",
            "https://lrclib.net:8443/api/get",
            "https://user@lrclib.net/api/get",
            "https://lrclib.net/api/other",
            "https://lrclib.net/api/get#fragment",
            "https://127.0.0.1/api/get",
        ).forEach { value -> assertFalse(PublicServiceUrlPolicy.lyrics(URL(value))) }
        assertFalse(PublicServiceUrlPolicy.artistImage(URL("https://example.test/image.jpg")))
        assertFalse(PublicServiceUrlPolicy.artistImage(URL("https://googleusercontent.com.evil.test/image.jpg")))
        assertFalse(PublicServiceUrlPolicy.audiobookMetadata(URL("https://openlibrary.org/works/../../etc/passwd.json")))
    }

    @Test
    fun hostMatchingNormalizesCaseAndOneRootDotButUsesLabelBoundaries() {
        assertTrue(PublicServiceUrlPolicy.lyrics(URL("https://LRCLIB.NET./api/get")))
        assertFalse(PublicServiceUrlPolicy.lyrics(URL("https://lrclib.net../api/get")))
        assertFalse(PublicServiceUrlPolicy.artistImage(URL("https://evilgoogleusercontent.com/image.jpg")))
    }
}
