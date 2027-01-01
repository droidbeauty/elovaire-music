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
    fun albumUsesOfficialEditionInDiscOrderAndRejectsMismatchedCredits() = runBlocking {
        val group = "11111111-1111-1111-1111-111111111111"
        val edition = "22222222-2222-2222-2222-222222222222"
        var returnedGroup = group
        val client = MusicBrainzArtistDiscographyClient(fixture { url ->
            when (url.path) {
                "/ws/2/release-group/$group" -> """{"id":"$group","releases":[
                    {"status":"Bootleg","date":"1990","id":"$group"},
                    {"status":"Official","date":"2001","id":"$edition"}]}"""
                "/ws/2/release/$edition" -> """{"id":"$edition","release-group":{"id":"$returnedGroup"},
                    "relations":[{"type":"producer","artist":{"name":"Studio"}}],
                    "media":[{"position":2,"tracks":[{"title":"Outro","length":-1}]},
                    {"position":1,"tracks":[{"position":2,"title":"Middle","length":100000},
                    {"position":1,"recording":{"title":"Intro","length":60000,"relations":[
                    {"type":"producer","artist":{"name":"Studio"}},
                    {"type":"performance","work":{"relations":[{"type":"composer","artist":{"name":"Writer"}}]}}]}}]}]}"""
                else -> error("Unexpected lookup $url")
            }
        }) {}
        val details = requireNotNull(client.albumDetails(group))
        assertEquals(listOf(AlbumTrack("Intro", 60000), AlbumTrack("Middle", 100000), AlbumTrack("Outro", null)), details.tracks)
        assertEquals(listOf("Writer"), details.composers)
        assertEquals(listOf("Studio"), details.producers)
        returnedGroup = edition
        val mismatch = requireNotNull(client.albumDetails(group))
        assertTrue(mismatch.tracks.isEmpty() && mismatch.producers.isEmpty())
    }

    @Test
    fun albumSearchFallbackChecksArtistBeforeUsingDescription() = runBlocking {
        val group = "11111111-1111-1111-1111-111111111111"
        var artist = "Example"
        val client = MusicBrainzArtistDiscographyClient(fixture { url ->
            when (url.path) {
                "/ws/2/release-group/$group" -> """{"title":"Debut","artist-credit":[{"name":"Example"}]}"""
                "/w/rest.php/v1/search/page" -> """{"pages":[{"title":"Debut (album)","key":"Debut_(album)"}]}"""
                else -> """{"extract":"Debut is an album by $artist."}"""
            }
        }) {}
        assertEquals("Debut is an album by Example.", client.albumDetails(group)?.description)
        artist = "Someone Else"
        assertEquals(null, client.albumDetails(group)?.description)
    }

    @Test
    fun partialBiographyRetriesOnlyTheMissingAlbums() = runBlocking {
        var summaries = 0
        var searches = 0
        val reader = CachedArtistDiscographyReader(null, fixture { url ->
            when {
                url.path.contains("summary") -> {
                    summaries++
                    """{"extract":"Biography"}"""
                }
                url.host == "en.wikipedia.org" -> """{"pages":[{"title":"Example","key":"Example"}]}"""
                url.path.contains("release-group") -> if (++searches == 1) "{}" else
                    """{"release-groups":[{"title":"Album","primary-type":"Album","first-release-date":"2020","artist-credit":[{"name":"Example"}]}]}"""
                else -> """{"artists":[]}"""
            }
        })
        assertEquals("Biography", (reader.discography("Example") as ArtistDiscographyResult.Found).description)
        assertEquals(1, (reader.discography("Example") as ArtistDiscographyResult.Found).albums.size)
        assertEquals(1, summaries)
        assertEquals(2, searches)
    }

    private fun imageResponse(title: String, subtitle: String, firstTab: String = "") = """
        {"contents":{"tabbedSearchResultsRenderer":{"tabs":[$firstTab{"tabRenderer":{"content":{
            "sectionListRenderer":{"contents":[{"musicCardShelfRenderer":{
                "title":{"simpleText":"$title"},"subtitle":{"simpleText":"$subtitle"},
                "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
                    {"width":200,"height":200,"url":"https://lh3.googleusercontent.com/cover"}]}}}
            }}]}}}}]}}}
    """.trimIndent()

    @Test
    fun onlyAnActualMatchingArtistCanReplaceLocalArt() = runBlocking {
        for (body in listOf(imageResponse("Other", "Artist"), imageResponse("Example", "Song • Another Artist"))) {
            val client = YouTubeMusicArtistImageClient(transport = fixture { body })
            assertEquals(ArtistImageLookup.NotFound, client.findArtistImage("Example"))
        }
        val emptyTab = """{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[]}}}},"""
        val client = YouTubeMusicArtistImageClient(transport = fixture { imageResponse("Example", "Artist", emptyTab) })
        assertTrue(client.findArtistImage("Example") is ArtistImageLookup.Found)
    }

    @Test
    fun missingImageSearchResultsAreRetryable() = runBlocking {
        val client = YouTubeMusicArtistImageClient(transport = fixture { """{"error":{"code":503}}""" })
        assertEquals(ArtistImageLookup.Failed, client.findArtistImage("Example"))
    }

    @Test
    fun corruptDiskArtworkIsNeverReturnedAsAValidImage() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "image-retry").toFile()
        val context = object : ContextWrapper(app) { override fun getCacheDir() = root }
        var lookups = 0
        val repository = ArtistImageRepository(scope = this, appContext = context, client = ArtistImageClient {
            lookups++
            ArtistImageLookup.NotFound
        })
        try {
            val file = File(root, "artist-images/${"example".artistCacheKey()}.img")
            file.parentFile!!.mkdirs()
            file.writeText("not an image")
            val state = repository.imageState("Example", null).last() as ArtistBackdropState.Fallback
            assertEquals(null, state.remoteArtworkUri)
            assertEquals(1, lookups)
        } finally {
            repository.release()
            root.deleteRecursively()
        }
    }

    @Test
    fun artistAndReleaseResponsesMustMatchTheRequestedId() = runBlocking {
        val id = "12345678-1234-1234-1234-123456789abc"
        val client = MusicBrainzArtistDiscographyClient(fixture { url ->
            when {
                url.path.endsWith("/artist/") -> """{"artists":[{"name":"Example","id":"$id"}]}"""
                url.path.endsWith(id) -> """{"id":"other","genres":[{"name":"Wrong"}]}"""
                url.path.contains("release-group") -> """{"release-groups":[]}"""
                else -> """{"pages":[]}"""
            }
        }) {}
        assertEquals(null, client.albumDetails(id))
        assertEquals(ArtistDiscographyResult.NotFound, client.lookup("Example"))
    }

    @Test
    fun biographyCannotBeADisambiguationPageOrEndInHalfAnEmoji() = runBlocking {
        var summary = """{"type":"disambiguation","extract":"This may refer to several people"}"""
        val client = MusicBrainzArtistDiscographyClient(fixture { url ->
            when {
                url.path.contains("summary") -> summary
                url.host == "en.wikipedia.org" -> """{"pages":[{"title":"Example","key":"Example"}]}"""
                url.path.contains("release-group") -> """{"release-groups":[]}"""
                else -> """{"artists":[]}"""
            }
        }) {}
        assertEquals(ArtistDiscographyResult.NotFound, client.lookup("Example"))
        val prefix = "A".repeat(1999)
        summary = """{"extract":"${prefix}🎵more"}"""
        assertEquals(prefix, (client.lookup("Example") as ArtistDiscographyResult.Found).description)
    }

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

    @Test
    fun albumCoverFollowsArchiveRedirectAndReusesDecodedFileOnlyWithConsent() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(target.cacheDir, "cover-${System.nanoTime()}")
        val context = object : ContextWrapper(target) {
            override fun getCacheDir(): File = root
        }
        val id = "11111111-1111-1111-1111-111111111111"
        val bytes = java.io.ByteArrayOutputStream().apply {
            android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        var enabled = true
        val requests = AtomicInteger()
        val transport = BoundedHttpTransport(openConnection = { url ->
            requests.incrementAndGet()
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = if (url.host == "archive.org") 200 else 307
                override fun getHeaderField(name: String?) = if (name == "Location") {
                    "https://archive.org/download/mbid-$id/mbid-$id-123_thumb250.jpg"
                } else null
                override fun getInputStream() = ByteArrayInputStream(bytes)
            }
        })
        val repository = ArtistImageRepository(
            scope = this, appContext = context, onlineServicesEnabled = { enabled }, artworkTransport = transport,
        )
        try {
            val cover = requireNotNull(repository.albumArtwork(id))
            assertTrue(File(requireNotNull(cover.path)).readBytes().contentEquals(bytes))
            assertEquals(cover, repository.albumArtwork(id))
            enabled = false
            assertEquals(null, repository.albumArtwork(id))
            assertEquals(2, requests.get())
        } finally {
            repository.release()
            root.deleteRecursively()
        }
        Unit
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
