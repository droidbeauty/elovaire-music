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
