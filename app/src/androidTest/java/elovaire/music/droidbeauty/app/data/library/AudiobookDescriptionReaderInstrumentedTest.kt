package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.Audiobook
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookDescriptionReaderInstrumentedTest {
    @Test
    fun cancelledOwnerDoesNotCancelOtherBookReaders() = runBlocking {
        var calls = 0
        val provider = object : AudiobookDescriptionProvider {
            override suspend fun lookup(metadata: AudiobookLookupMetadata): AudiobookDescriptionProviderResult {
                if (++calls == 1) kotlinx.coroutines.awaitCancellation()
                return AudiobookDescriptionProviderResult.Found("Recovered")
            }
        }
        val reader = GoogleBooksAudiobookDescriptionReader(provider, provider)
        val book = Audiobook("id", "Book", "Author", null, 1000, emptyList())
        val owner = async(start = CoroutineStart.UNDISPATCHED) { reader.description(book) }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { reader.description(book) }
        owner.cancel()
        assertEquals("Recovered", withTimeout(3000) { waiter.await() })
        assertEquals(2, calls)
    }

    @Test
    fun relatedBooksDoNotSupplyAFalseSynopsis() {
        val book = AudiobookLookupMetadata("The Journey", "Sam Doe", 2021)
        val candidate = AudiobookDescriptionCandidate("The Journey", authors = listOf("Sam Doe"), description = "Plot")
        assertEquals(null, AudiobookDescriptionMatcher.select(book, listOf(candidate.copy(title = "The Journey Returns"))))
        assertEquals(null, AudiobookDescriptionMatcher.select(book.copy(author = null), listOf(candidate)))
        assertEquals(candidate, AudiobookDescriptionMatcher.select(book, listOf(candidate)))
        val dated = candidate.copy(releaseYear = 2021)
        assertEquals(dated, AudiobookDescriptionMatcher.select(book.copy(author = null), listOf(dated)))
    }

    @Test
    fun mismatchedOrDamagedWorkDataIsRetryable() = runBlocking {
        val metadata = AudiobookLookupMetadata("Book", null, null)
        for (body in listOf(
            """{"key":"/works/OL2W","description":"Wrong book"}""",
            """{"description":{"value":true}}""",
            """{"description":false}""",
        )) {
            val provider = OpenLibraryDescriptionProvider(transport {
                if (it.path.endsWith("search.json")) """{"docs":[{"title":"Book","key":"/works/OL1W"}]}""" else body
            })
            assertEquals(AudiobookDescriptionProviderResult.TemporaryFailure, provider.lookup(metadata))
        }
    }

    @Test
    fun incompleteSearchPagesDoNotPoisonTheMissCache() = runBlocking {
        val metadata = AudiobookLookupMetadata("Book", null, null)
        val open = OpenLibraryDescriptionProvider(transport { """{"numFound":2,"docs":[]}""" })
        assertEquals(AudiobookDescriptionProviderResult.TemporaryFailure, open.lookup(metadata))
        val google = GoogleBooksDescriptionProvider(transport { """{"items":[{"volumeInfo":{"title":"Book","description":{}}}]}""" })
        assertEquals(AudiobookDescriptionProviderResult.TemporaryFailure, google.lookup(metadata))
    }

    private fun transport(body: (java.net.URL) -> String) =
        elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport(openConnection = { url ->
            object : java.net.HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 200
                override fun getHeaderField(name: String?): String? = null
                override fun getInputStream() = body(url).byteInputStream()
            }
        })

    @Test
    fun htmlBreaksEntitiesAndMissingDescriptionsAreHandledPerResult() {
        val rows = parseGoogleBooksCandidates("""{"items":[
            {"volumeInfo":{"title":"First","description":"One<br/>Two</p>&#x1F3A7; &#99999999; &amp;lt;"}},
            {"volumeInfo":{"title":"Second","authors":[null,"Jane"],"description":null}}
        ]}""")
        assertEquals("One\nTwo\n🎧 &#99999999; &lt;", rows.first().description)
        assertEquals(null, rows.last().description)
        assertEquals(listOf("Jane"), rows.last().authors)
        assertTrue(parseGoogleBooksCandidates("""{"totalItems":0}""").isEmpty())
        for (invalid in listOf("{}", """{"items":[null]}""", """{"totalItems":1,"items":[]}""")) {
            org.junit.Assert.assertThrows(org.json.JSONException::class.java) { parseGoogleBooksCandidates(invalid) }
        }
    }

    @Test
    fun disablingLookupBetweenSearchAndWorkStopsTheSecondRequest() = runBlocking {
        var requests = 0
        val transport = elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport(openConnection = { url ->
            requests++
            object : java.net.HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 200
                override fun getHeaderField(name: String?): String? = null
                override fun getInputStream() = """{"docs":[{"title":"Book","key":"/works/OL1W"}]}""".byteInputStream()
            }
        })
        val result = OpenLibraryDescriptionProvider(transport) { requests == 0 }
            .lookup(AudiobookLookupMetadata("Book", null, null))
        assertEquals(AudiobookDescriptionProviderResult.TemporaryFailure, result)
        assertEquals(1, requests)
    }

    @Test
    fun caughtLookupFailureReleasesWaitersBeforeOwnerJobEnds() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var attempts = 0
        val provider = object : AudiobookDescriptionProvider {
            override suspend fun lookup(metadata: AudiobookLookupMetadata): AudiobookDescriptionProviderResult {
                if (++attempts == 1) {
                    release.await()
                    throw IOException("Interrupted lookup")
                }
                return AudiobookDescriptionProviderResult.Found("Recovered")
            }
        }
        val reader = GoogleBooksAudiobookDescriptionReader(provider, provider)
        val book = Audiobook("id", "Book", "Author", null, 1000, emptyList())
        val owner = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { reader.description(book) }.exceptionOrNull()
        }
        val waiter = async(Dispatchers.Unconfined) {
            try {
                reader.description(book)
                error("Expected the shared lookup to fail")
            } catch (_: IOException) {
                reader.description(book)
            }
        }
        release.complete(Unit)
        withTimeout(3_000) {
            assertTrue(owner.await() is IOException)
            assertEquals("Recovered", waiter.await())
        }
        assertEquals("Recovered", reader.description(book))
        assertEquals(2, attempts)
    }
}
