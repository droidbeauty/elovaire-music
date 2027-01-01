package elovaire.music.droidbeauty.app.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.AudiobookPart
import elovaire.music.droidbeauty.app.domain.model.Song
import android.net.TestUri

class AudiobookDescriptionMatchingTest {
    @Test
    fun matchingDoesNotTreatUnrelatedAuthorsWithSharedInitialsAsTheSamePerson() {
        val candidate = AudiobookDescriptionCandidate("Book", authors = listOf("Jane Smith"), description = "A")
        fun match(author: String) = AudiobookDescriptionMatcher.select(
            AudiobookLookupMetadata("Book", author, null), listOf(candidate),
        )
        assertNull(match("John Smith"))
        assertNull(match("Jane Stone"))
        assertEquals(candidate, match("J. Smith"))
        assertEquals(candidate, match("Smith Jane"))
    }

    @Test
    fun missingAuthorCannotSelectASequelByPrefix() {
        val metadata = AudiobookLookupMetadata("The Book", null, 2019)
        assertNull(AudiobookDescriptionMatcher.select(metadata, listOf(
            AudiobookDescriptionCandidate("The Book Two", releaseYear = 2019, description = "Sequel"),
        )))
    }

    @Test
    fun matchingKeepsEditionExclusionsIdentifierPriorityAndTieOrder() {
        val request = AudiobookLookupMetadata("Café & Sea", "A. Morgan", 2024, setOf("9781234567897"))
        val first = AudiobookDescriptionCandidate("Cafe Sea", authors = listOf("A Morgan"), description = "First")
        val second = first.copy(description = "Second")
        val study = first.copy(subtitle = "Study Guide")
        val identified = first.copy(title = "Other title", identifier = "9781234567897", description = null)
        val candidates = listOf(study, first, second, identified)
        assertEquals(first, AudiobookDescriptionMatcher.select(request, candidates))
        assertEquals(identified, AudiobookDescriptionMatcher.selectWithoutDescription(request, candidates))
    }

    @Test
    fun lookupUsesYearOnlyWhenAllKnownPartYearsAgree() = runBlocking {
        val google = FakeProvider(AudiobookDescriptionProviderResult.NoMatch)
        val reader = GoogleBooksAudiobookDescriptionReader(google, FakeProvider(AudiobookDescriptionProviderResult.NoMatch))
        val song = Song(
            id = 1, title = "Part", isExplicit = false, artist = "Author", album = "Book",
            releaseYear = 2020, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "part.mp3", albumId = 1, durationMs = 1, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 0, uri = TestUri(), artUri = null,
        )
        val book = Audiobook("book", "Book", "Author", null, 1, listOf(
            AudiobookPart(song, 1), AudiobookPart(song.copy(releaseYear = null), 2),
        ))
        reader.description(book)
        assertEquals(2020, google.lastMetadata?.releaseYear)
        reader.description(book.copy(parts = book.parts + AudiobookPart(song.copy(releaseYear = 2021), 3)))
        assertNull(google.lastMetadata?.releaseYear)
    }
    @Test
    fun normalizationIsStableAcrossDiacriticsAndPunctuation() {
        assertEquals(
            "the little prince",
            normalizeAudiobookMetadataText("  Thé-Little Prince! "),
        )
    }

    @Test
    fun exactTitleAndAuthorBeatsUnrelatedDescribedResult() {
        val metadata = AudiobookLookupMetadata("The Hobbit", "J. R. R. Tolkien", 1937)
        val result = AudiobookDescriptionMatcher.select(
            metadata,
            listOf(
                AudiobookDescriptionCandidate(
                    title = "The Hobbit Study Guide",
                    authors = listOf("J. R. R. Tolkien"),
                    description = "Wrong description",
                ),
                AudiobookDescriptionCandidate(
                    title = "The Hobbit",
                    authors = listOf("J.R.R. Tolkien"),
                    releaseYear = 1937,
                    description = "Correct description",
                ),
            ),
        )

        assertEquals("Correct description", result?.description)
    }

    @Test
    fun mismatchedAuthorIsRejectedEvenWhenTitleIsExact() {
        val result = AudiobookDescriptionMatcher.select(
            AudiobookLookupMetadata("Dune", "Frank Herbert", 1965),
            listOf(
                AudiobookDescriptionCandidate(
                    title = "Dune",
                    authors = listOf("Brian Herbert"),
                    releaseYear = 1965,
                    description = "Wrong author",
                ),
            ),
        )

        assertNull(result)
    }

    @Test
    fun subtitlePreservesTheBaseTitleMatchWithoutUsingContains() {
        val result = AudiobookDescriptionMatcher.select(
            AudiobookLookupMetadata("The Hobbit", "J. R. R. Tolkien", null),
            listOf(
                AudiobookDescriptionCandidate(
                    title = "The Hobbit: There and Back Again",
                    authors = listOf("J. R. R. Tolkien"),
                    description = "Usable description",
                ),
            ),
        )

        assertEquals("Usable description", result?.description)
    }

    @Test
    fun missingAuthorRequiresAnUnambiguousExactTitle() {
        val metadata = AudiobookLookupMetadata("The Martian", null, null)
        assertTrue(
            AudiobookDescriptionMatcher.select(
                metadata,
                listOf(
                    AudiobookDescriptionCandidate(
                        title = "The Martian",
                        description = "Usable description",
                    ),
                ),
            ) != null,
        )
        assertNull(
            AudiobookDescriptionMatcher.select(
                metadata,
                listOf(
                    AudiobookDescriptionCandidate(
                        title = "The Martian",
                        authors = listOf("Andy Weir"),
                        description = "Ambiguous description",
                    ),
                ),
            ),
        )
    }

    @Test
    fun providerFallbackIsCachedButEmbeddedDescriptionSkipsProviders() = runBlocking {
        val google = FakeProvider(AudiobookDescriptionProviderResult.NoMatch)
        val openLibrary = FakeProvider(AudiobookDescriptionProviderResult.Found("Open Library synopsis"))
        val reader = GoogleBooksAudiobookDescriptionReader(google, openLibrary)
        val book = Audiobook("book", "The Hobbit", "J. R. R. Tolkien", null, 1L, emptyList())

        assertEquals("Open Library synopsis", reader.description(book))
        assertEquals("Open Library synopsis", reader.description(book))
        assertEquals(1, google.calls)
        assertEquals(1, openLibrary.calls)

        val embedded = book.copy(description = "Local synopsis")
        assertEquals("Local synopsis", reader.description(embedded))
        assertEquals(1, google.calls)
        assertEquals(1, openLibrary.calls)
    }

    @Test
    fun temporaryProviderFailureIsNotCachedAsNoMatch() = runBlocking {
        val google = FakeProvider(AudiobookDescriptionProviderResult.TemporaryFailure)
        val openLibrary = FakeProvider(AudiobookDescriptionProviderResult.NoMatch)
        val reader = GoogleBooksAudiobookDescriptionReader(google, openLibrary)
        val book = Audiobook("book", "The Hobbit", "J. R. R. Tolkien", null, 1L, emptyList())

        assertNull(reader.description(book))
        assertNull(reader.description(book))
        assertEquals(2, google.calls)
        assertEquals(2, openLibrary.calls)
    }

    @Test
    fun disabledOnlineServicesDoNotCallEitherDescriptionProvider() = runBlocking {
        val google = FakeProvider(AudiobookDescriptionProviderResult.NoMatch)
        val openLibrary = FakeProvider(AudiobookDescriptionProviderResult.NoMatch)
        val reader = GoogleBooksAudiobookDescriptionReader(google, openLibrary, onlineServicesEnabled = { false })
        val book = Audiobook("book", "The Hobbit", "J. R. R. Tolkien", null, 1L, emptyList())

        assertNull(reader.description(book))
        assertEquals(0, google.calls)
        assertEquals(0, openLibrary.calls)
    }

    @Test
    fun disablingOnlineServicesAfterPrimaryLookupPreventsFallbackAndCaching() = runBlocking {
        var enabled = true
        val google = FakeProvider(AudiobookDescriptionProviderResult.NoMatch) { enabled = false }
        val openLibrary = FakeProvider(AudiobookDescriptionProviderResult.Found("late fallback"))
        val reader = GoogleBooksAudiobookDescriptionReader(google, openLibrary, onlineServicesEnabled = { enabled })
        val book = Audiobook("book", "The Hobbit", "J. R. R. Tolkien", null, 1L, emptyList())

        assertNull(reader.description(book))
        enabled = true
        assertNull(reader.description(book))
        assertEquals(2, google.calls)
        assertEquals(0, openLibrary.calls)
    }

    private class FakeProvider(
        private val result: AudiobookDescriptionProviderResult,
        private val afterLookup: () -> Unit = {},
    ) : AudiobookDescriptionProvider {
        var calls: Int = 0
            private set
        var lastMetadata: AudiobookLookupMetadata? = null
            private set

        override suspend fun lookup(metadata: AudiobookLookupMetadata): AudiobookDescriptionProviderResult {
            calls += 1
            lastMetadata = metadata
            afterLookup()
            return result
        }
    }

}
