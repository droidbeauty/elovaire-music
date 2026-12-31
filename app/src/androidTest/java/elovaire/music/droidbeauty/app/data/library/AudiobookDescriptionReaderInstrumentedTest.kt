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
