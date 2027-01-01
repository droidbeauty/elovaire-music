package elovaire.music.droidbeauty.app.data.artist

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtistInformationInstrumentedTest {
    @Test
    fun shutdownCancelsArtworkAndKeepsLocalFallbackForLaterCollectors() = runBlocking {
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val repository = ArtistImageRepository(scope = this, client = ArtistImageClient {
            calls.incrementAndGet()
            started.complete(Unit)
            awaitCancellation()
        })
        try {
            withTimeout(5_000) {
                val task = async { repository.imageState("Artist", null).last() }
                started.await()
                repository.release()
                task.join()
                assertTrue(task.isCancelled)
                val local = android.net.Uri.parse("content://fixture/cover")
                val result = repository.imageState("Artist", local).last() as ArtistBackdropState.Fallback
                assertEquals(local, result.artworkUri)
                assertEquals(1, calls.get())
            }
        } finally {
            repository.release()
        }
    }

    @Test
    fun oversizedCacheCannotSupplyOfflineArtistMetadata() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(target.cacheDir, "bounded-artist-${System.nanoTime()}")
        val context = object : ContextWrapper(target) {
            override fun getCacheDir(): File = root
        }
        try {
            val file = File(root, "artist-info-v2/${"artist".artistCacheKey()}.json")
            file.parentFile!!.mkdirs()
            file.writeText("""{"artist":"artist","status":"not_found"}""" + " ".repeat(2 * 1024 * 1024))
            val reader = CachedArtistDiscographyReader(context, fixture { error("Offline") }, onlineServicesEnabled = { false })
            assertEquals(ArtistDiscographyResult.Unavailable, reader.discography("Artist"))
            assertTrue(!file.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun fixture(body: (java.net.URL) -> String) = BoundedHttpTransport(openConnection = { url ->
        object : HttpURLConnection(url) {
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() = Unit
            override fun getResponseCode() = 200
            override fun getInputStream() = ByteArrayInputStream(body(url).toByteArray())
            override fun getOutputStream() = java.io.ByteArrayOutputStream()
            override fun getHeaderField(name: String?): String? = null
        }
    })

    @Test
    fun artistImagesSkipBrokenLargerCandidates() = runBlocking {
        val client = YouTubeMusicArtistImageClient(transport = fixture {
            """{"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{
              "sectionListRenderer":{"contents":[{"musicCardShelfRenderer":{
              "title":{"simpleText":"Artist"},"subtitle":{"simpleText":null,"runs":[{"text":"Artist"}]},
              "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
              {"width":800,"height":800,"url":null},
              {"width":700,"height":700,"url":"https://example.org/other"},
              {"width":200,"height":200,"url":"https://lh3.googleusercontent.com/cover"}]}}}
            }}]}}}}]}}}"""
        })
        val result = client.findArtistImage("Artist") as ArtistImageLookup.Found
        assertEquals("https://lh3.googleusercontent.com/cover", result.uri.toString())
    }

    @Test
    fun malformedReleaseIdsAndCountsNeverProduceDetailsForAnotherAlbum() = runBlocking {
        var requests = 0
        val id = "12345678-1234-1234-1234-123456789abc"
        for (tracks in listOf("4294967297", "2147483647", "1.5")) {
            val client = MusicBrainzArtistDiscographyClient(fixture {
                requests++
                """{"first-release-date":"2002","releases":[{"date":"2002",
                    "media":[{"track-count":$tracks},{"track-count":2}]}]}"""
            }) {}
            assertEquals(null, client.albumDetails("-".repeat(36)))
            assertEquals(null, client.albumDetails(id)?.songCount)
        }
        assertEquals(3, requests)
    }

    @Test
    fun nullFieldsAndLiteralPlusInArticlePathsAreHandled() = runBlocking {
        val client = MusicBrainzArtistDiscographyClient(fixture { url ->
            when {
                url.host == "en.wikipedia.org" -> {
                    assertTrue(url.path.endsWith("/A+B"))
                    """{"extract":"Biography"}"""
                }
                url.path.contains("release-group") -> """{"release-groups":[
                    {"title":null,"primary-type":"Album","artist-credit":[{"name":"Example"}]}]}"""
                url.path.endsWith("/artist/") -> """{"artists":[{"name":"Example","id":null},
                    {"name":"Example","id":"12345678-1234-1234-1234-123456789abc"}]}"""
                else -> """{"genres":[{"name":null},{"name":"Pop"}],
                    "relations":[{"type":"wikipedia","url":{"resource":"https://en.wikipedia.org/wiki/A+B"}}]}"""
            }
        }) {}
        val artist = client.lookup("Example") as ArtistDiscographyResult.Found
        assertTrue(artist.albums.isEmpty())
        assertEquals(listOf("Pop"), artist.genres)
        assertEquals("Biography", artist.description)
    }

    @Test
    fun releaseDetailsRespectConsentAndCountOnlyFirstEditionDiscs() = runBlocking {
        var enabled = false
        var calls = 0
        val transport = BoundedHttpTransport(openConnection = { url ->
            calls++
            val body = if (url.host == "en.wikipedia.org") {
                """{"extract":"A debut album"}"""
            } else {
                """{"first-release-date":"2002-05-01","releases":[
                    {"date":"2003","media":[{"track-count":24}]},
                    {"date":"2002-05-01","media":[{"track-count":8},{"track-count":4}]}],
                    "relations":[{"type":"wikipedia","url":{"resource":"https://en.wikipedia.org/wiki/Debut"}}]}"""
            }
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = 200
                override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
                override fun getHeaderField(name: String?): String? = null
            }
        })
        val reader = CachedArtistDiscographyReader(null, transport, onlineServicesEnabled = { enabled })
        val id = "12345678-1234-1234-1234-123456789abc"
        assertEquals(null, reader.albumDetails(id))
        assertEquals(0, calls)
        enabled = true
        val details = reader.albumDetails(id)
        assertEquals(12, details?.songCount)
        assertEquals("A debut album", details?.description)
        assertEquals(2, calls)
    }

    @Test
    fun disablingOnlineServicesWhileWaitingForRetryStopsNetworkAccess() = runBlocking {
        var enabled = true
        var slots = 0
        val requests = AtomicInteger()
        val transport = BoundedHttpTransport(openConnection = { url ->
            requests.incrementAndGet()
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = 503
                override fun getHeaderField(name: String?): String? = null
            }
        })
        val client = MusicBrainzArtistDiscographyClient(transport, { enabled }) {
            if (++slots == 2) enabled = false
        }
        assertEquals(ArtistDiscographyResult.Unavailable, client.lookup("Example"))
        assertEquals(2, slots)
        assertEquals(1, requests.get())
    }

    @Test
    fun malformedAlbumResponseIsNotCachedAsAnEmptyDiscography() = runBlocking {
        val transport = BoundedHttpTransport(openConnection = { url ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = 200
                override fun getInputStream() = ByteArrayInputStream("{}".toByteArray())
                override fun getHeaderField(name: String?): String? = null
            }
        })
        val client = MusicBrainzArtistDiscographyClient(transport) {}
        assertEquals(ArtistDiscographyResult.Unavailable, client.lookup("Example"))
    }

    @Test
    fun descriptionGenresAndAlbumsAreReadFromTheirSources() = runBlocking {
        val artistSearchAttempts = AtomicInteger()
        val transport = BoundedHttpTransport(openConnection = { url ->
            val busy = url.path == "/ws/2/artist/" && artistSearchAttempts.getAndIncrement() == 0
            val body = when {
                url.host == "en.wikipedia.org" -> """{"extract":"An artist biography","content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Example"}}}"""
                url.host == "www.wikidata.org" -> """{"entities":{"Q123":{"sitelinks":{"enwiki":{"title":"Example"}}}}}"""
                url.path.contains("release-group") -> """{"release-groups":[{"title":"First album","primary-type":"Album","first-release-date":"2020","artist-credit":[{"name":"Example"}]}]}"""
                url.path.contains("12345678-1234-1234-1234-123456789abc") -> """{"genres":[{"name":"rock"}],"relations":[{"type":"wikipedia","url":{"resource":"https://en.wikipedia.org/wiki/Missing"}},{"type":"wikidata","url":{"resource":"https://www.wikidata.org/wiki/Q123"}}]}"""
                else -> """{"artists":[{"name":"Example","id":"12345678-1234-1234-1234-123456789abc"}]}"""
            }
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = when {
                    busy -> 503
                    url.path.endsWith("/Missing") -> 404
                    else -> 200
                }
                override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
                override fun getHeaderField(name: String?): String? = null
            }
        })
        val result = MusicBrainzArtistDiscographyClient(transport) {}.lookup("Example")
        assertTrue(result is ArtistDiscographyResult.Found)
        result as ArtistDiscographyResult.Found
        assertEquals("An artist biography", result.description)
        assertEquals(listOf("rock"), result.genres)
        assertEquals(listOf(ArtistDiscographyAlbum("First album", "2020")), result.albums)
        assertEquals("https://en.wikipedia.org/wiki/Example", result.descriptionSourceUrl)
        assertEquals(2, artistSearchAttempts.get())
    }

    @Test
    fun wikipediaSearchProvidesBiographyWhenMusicBrainzIsUnavailable() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val transport = BoundedHttpTransport(openConnection = { url ->
            requestedUrls += url.toString()
            val response = when {
                url.host == "musicbrainz.org" -> 500 to "{}"
                url.path == "/w/rest.php/v1/search/page" ->
                    200 to """{"pages":[{"title":"Example Artist","key":"Example_Artist"}]}"""
                url.path == "/api/rest_v1/page/summary/Example_Artist" ->
                    200 to """{"extract":"An artist biography found through Wikipedia search","content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Example_Artist"}}}"""
                else -> error("Unexpected metadata URL: $url")
            }
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = response.first
                override fun getInputStream() = ByteArrayInputStream(response.second.toByteArray())
                override fun getHeaderField(name: String?): String? = null
            }
        })

        val result = MusicBrainzArtistDiscographyClient(transport) {}.lookup("Example Artist")

        assertTrue(result is ArtistDiscographyResult.Found)
        result as ArtistDiscographyResult.Found
        assertEquals("An artist biography found through Wikipedia search", result.description)
        assertEquals("https://en.wikipedia.org/wiki/Example_Artist", result.descriptionSourceUrl)
        assertTrue(requestedUrls.any { it.contains("/w/rest.php/v1/search/page") })
    }

    @Test
    fun artistInformationIsReadFromDiskCacheForLaterReaders() = runBlocking {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val isolatedCache = File(targetContext.cacheDir, "artist-info-test-${System.nanoTime()}")
        val cacheContext = object : ContextWrapper(targetContext) {
            override fun getCacheDir(): File = isolatedCache
        }
        val requestCount = AtomicInteger()
        val transport = BoundedHttpTransport(openConnection = { url ->
            requestCount.incrementAndGet()
            val body = when {
                url.host == "en.wikipedia.org" ->
                    """{"extract":"A cached artist biography","content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Cache_Artist"}}}"""
                url.path.contains("release-group") ->
                    """{"release-groups":[{"title":"Cache album","primary-type":"Album","first-release-date":"2020","artist-credit":[{"name":"Cache Artist"}]}]}"""
                url.path.endsWith("/12345678-1234-1234-1234-123456789abc") ->
                    """{"genres":[{"name":"rock"}],"relations":[{"type":"wikipedia","url":{"resource":"https://en.wikipedia.org/wiki/Cache_Artist"}}]}"""
                url.query?.contains("query=") == true ->
                    """{"artists":[{"name":"Cache Artist","id":"12345678-1234-1234-1234-123456789abc"}]}"""
                else -> error("Unexpected metadata URL: $url")
            }
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = 200
                override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
                override fun getHeaderField(name: String?): String? = null
            }
        })

        try {
            val firstResult = CachedArtistDiscographyReader(cacheContext, transport)
                .discography("Cache Artist")
            assertTrue(firstResult is ArtistDiscographyResult.Found)
            val requestCountAfterFirstRead = requestCount.get()

            val secondResult = CachedArtistDiscographyReader(cacheContext, transport)
                .discography("Cache Artist")

            assertEquals(firstResult, secondResult)
            assertEquals(requestCountAfterFirstRead, requestCount.get())
            assertEquals(listOf("rock"), (secondResult as ArtistDiscographyResult.Found).genres)
        } finally {
            isolatedCache.deleteRecursively()
        }
    }
}
