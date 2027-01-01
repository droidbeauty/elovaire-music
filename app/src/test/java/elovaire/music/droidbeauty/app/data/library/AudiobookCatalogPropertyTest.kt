package elovaire.music.droidbeauty.app.data.library

import android.net.TestUri
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.localizedAudiobookAuthor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AudiobookCatalogPropertyTest {
    @Test
    fun consecutiveAlbumPartsKeepVolumeAndAuthorBoundaries() {
        val first = song(1, "Book", "Author", "/a/1.mp3", 1)
            .copy(albumId = 9L, uri = TestUri("content://media/ext/audio/media/1"))
        val next = first.copy(id = 2L, trackNumber = 2, uri = TestUri("content://media/ext/audio/media/2"))
        val other = next.copy(uri = TestUri("content://media/external/audio/media/2"))
        val author = other.copy(albumArtist = "Other")
        val books = AudiobookCatalog.build(listOf(first, next, other, author))
        assertEquals(3, books.size)
        assertEquals(listOf(first, next), books.single { it.parts.size == 2 }.parts.map { it.song })
    }


    @Test
    fun singleFileAndDuplicatePartsKeepTheSameKeyAndMetadata() {
        val single = song(1, "Title", "Author", "/a/1.mp3", 1).copy(durationMs = -1, description = "  Notes  ")
        val book = AudiobookCatalog.build(listOf(single)).single()
        assertEquals(0L, book.durationMs)
        assertEquals("Notes", book.description)
        assertEquals(book, AudiobookCatalog.build(listOf(single, single)).single())
        val cover = TestUri("file:///a/art.jpg")
        val later = song(2, "Title", "Author", "/a/2.mp3", 2).copy(artUri = cover, durationMs = Long.MAX_VALUE)
        val first = single.copy(durationMs = 10L)
        val multi = AudiobookCatalog.build(listOf(later, first, later)).single()
        assertEquals(multi, AudiobookCatalog.build(listOf(first, later)).single())
        assertEquals(cover, multi.artUri)
        assertEquals(Long.MAX_VALUE, multi.durationMs)
        assertEquals(listOf(1, 2), multi.parts.map { it.number })
        assertEquals(listOf(first, later), multi.parts.map { it.song })
    }

    @Test
    fun separateFieldsAndMixedCaseVolumesPreserveBookMembership() {
        val first = song(1, "A|B", "C", "/books/1.m4b", 1)
        val second = song(2, "A", "B|C", "/books/2.m4b", 2)
        val third = first.copy(id = 3, albumArtist = " ", uri = TestUri("file:///books/3.m4b"))
        val songs = listOf(first, second, third)
        assertEquals(2, AudiobookCatalog.build(songs).size)
        assertEquals(listOf(first, third), AudiobookCatalog.findContaining(songs, first)?.parts?.map { it.song })
        val volumes = listOf("external_primary", "sd").mapIndexed { index, volume ->
            first.copy(id = index + 1L, uri = TestUri("CONTENT://MEDIA/$volume/audio/media/$index"))
        }
        assertEquals(2, AudiobookCatalog.build(volumes).size)
    }

    @Test
    fun scannerUnknownArtistIsDisplayedAsLocalizedUnknownAuthor() {
        val input = song(1L, "Book", "Unknown Artist", "/books/book/part-1.m4b", 1)
        val book = AudiobookCatalog.build(listOf(input)).single()

        assertEquals("Unknown Artist", book.author)
        assertEquals("Nieznany autor", localizedAudiobookAuthor(book.author, AppLanguage.Polish))
        AppLanguage.entries.forEach { language ->
            assertEquals(
                localizedAudiobookAuthor("Unknown Author", language),
                localizedAudiobookAuthor(book.author, language),
            )
        }
        assertEquals(input, book.parts.single().song)
    }

    @Test
    fun stableBookKeysKeepTheirExistingSha256Encoding() {
        val songs = listOf(
            song(2L, "Book", "Author", "/books/book/part-2.m4b", 2),
            song(1L, "Book", "Author", "/books/book/part-1.m4b", 1),
        )
        fun digest(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        val book = AudiobookCatalog.build(songs).single()
        val anchor = songs.minOf(MediaIdentityResolver::stableKey)

        assertEquals("book:${digest(anchor)}", book.stableKey)
    }
    @Test
    fun groupingSeparatesSourcesAuthorsAndDuplicatePhysicalIds() {
        val firstBook = listOf(
            song(2L, "First", "Author", "/books/first/part-2.m4b", 2),
            song(1L, "First", "Author", "/books/first/part-1.m4b", 1),
            song(1L, "First", "Author", "/books/first/part-1-copy.m4b", 1),
        )
        val secondSource = song(3L, "First", "Author", "/books/second/part-1.m4b", 1)
        val secondAuthor = song(4L, "First", "Other Author", "/books/first/part-3.m4b", 3)

        val books = AudiobookCatalog.build(firstBook + secondSource + secondAuthor)

        assertEquals(3, books.size)
        assertEquals(
            listOf(1L, 1L, 2L),
            books.first { it.author == "Author" && it.parts.size == 3 }.parts.map { it.song.id },
        )
    }

    @Test
    fun orderingAndStableKeysDoNotDependOnScannerOrder() {
        val songs = listOf(
            song(2L, "Book", "Author", "/books/book/part-2.m4b", 2),
            song(1L, "Book", "Author", "/books/book/part-1.m4b", 1),
        )

        val forward = AudiobookCatalog.build(songs).single()
        val reversed = AudiobookCatalog.build(songs.reversed()).single()

        assertEquals(forward.stableKey, reversed.stableKey)
        assertEquals(listOf(1L, 2L), forward.parts.map { it.song.id })
        assertNotEquals(forward.parts.first().song.id, forward.parts.last().song.id)
    }

    @Test
    fun stableKeySurvivesEditableMetadataAndMediaStoreAlbumIdChanges() {
        val original = song(1L, "Book", "Author", "/books/book/part-1.m4b", 1).copy(albumId = 42L)
        val rescanned = original.copy(
            album = "Renamed book",
            artist = "Renamed author",
            albumArtist = "Renamed author",
            albumId = 99L,
        )

        val originalBook = AudiobookCatalog.build(listOf(original)).single()
        val rescannedBook = AudiobookCatalog.build(listOf(rescanned)).single()

        assertEquals(originalBook.stableKey, rescannedBook.stableKey)
        assertNotEquals(
            AudiobookCatalog.legacyStableKey(originalBook),
            AudiobookCatalog.legacyStableKey(rescannedBook),
        )
    }

    @Test
    fun positiveAlbumIdGroupsPartsAcrossTitlesAndFoldersButSeparatesAuthors() {
        val first = song(1L, "First title", "Author", "/books/one/1.m4b", 1).copy(albumId = 42L)
        val second = song(2L, "Other title", "Author", "/books/two/2.m4b", 2).copy(albumId = 42L)
        val otherAuthor = song(3L, "First title", "Other", "/books/one/3.m4b", 3).copy(albumId = 42L)

        val books = AudiobookCatalog.build(listOf(first, second, otherAuthor))

        assertEquals(listOf(1L, 2L), books.first { it.author == "Author" }.parts.map { it.song.id })
        assertEquals(listOf(3L), books.first { it.author == "Other" }.parts.map { it.song.id })
    }

    @Test
    fun durationSaturatesWhenPartsExceedLongRange() {
        val first = song(1L, "Book", "Author", "/books/book/part-1.m4b", 1).copy(durationMs = Long.MAX_VALUE)
        val second = song(2L, "Book", "Author", "/books/book/part-2.m4b", 2).copy(durationMs = 10L)

        assertEquals(Long.MAX_VALUE, AudiobookCatalog.build(listOf(first, second)).single().durationMs)
    }

    @Test
    fun directContextResolutionUsesPhysicalSongIdentityWhenIdsCollide() {
        val songs = listOf(
            song(1L, "Book A", "Author", "/books/a/part-1.m4b", 1),
            song(2L, "Book A", "Author", "/books/a/part-2.m4b", 2),
            song(2L, "Book B", "Author", "/books/b/part-2.m4b", 2),
            song(3L, "Book B", "Author", "/books/b/part-3.m4b", 3),
        )
        val expected = AudiobookCatalog.build(songs).first { book ->
            book.parts.any { part -> part.song.libraryPath == "/books/b/part-2.m4b" }
        }

        assertEquals(expected, AudiobookCatalog.findContaining(songs, songs[2]))
    }

    @Test
    fun tiedPartsUseCaseInsensitiveFileNamesAndKeepVolumeBoundaries() {
        val first = song(2L, "Book", "Author", "/books/b/a.m4b", 1).copy(
            albumId = 9L,
            uri = TestUri("content://media/external_primary/audio/media/2"),
        )
        val second = first.copy(id = 1L, fileName = "B.m4b", uri = TestUri("content://media/external_primary/audio/media/1"))
        val other = first.copy(uri = TestUri("content://media/another/audio/media/2"))
        val books = AudiobookCatalog.build(listOf(second, other, first))
        assertEquals(2, books.size)
        assertEquals(listOf(first, second), books.single { it.parts.size == 2 }.parts.map { it.song })
        assertEquals("external_primary|album:9|author", AudiobookCatalog.legacyStableKey(books.single { it.parts.size == 2 }))
    }

    @Test
    fun repeatedPartsKeepFirstInPlaybackOrderAndDoNotInflateDuration() {
        val first = song(1L, "Book", "Author", "/books/b/one.m4b", 1)
        val second = song(2L, "Book", "Author", "/books/b/two.m4b", 2)
        val book = AudiobookCatalog.build(listOf(first.copy(trackNumber = 3), second, first)).single()
        assertEquals(listOf(first, second), book.parts.map { it.song })
        assertEquals(200_000L, book.durationMs)
    }

    @Test
    fun bookRetainsDifferentPhysicalPartsWithCollidingNumericIds() {
        val first = song(2L, "Book A", "Author", "/books/a/part-1.m4b", 1)
        val second = song(2L, "Book A", "Author", "/books/a/part-2.m4b", 2)

        assertEquals(2, AudiobookCatalog.build(listOf(first, second)).single().parts.size)
    }

    private fun song(
        id: Long,
        album: String,
        artist: String,
        path: String,
        trackNumber: Int,
    ) = Song(
        id = id,
        title = "Part $trackNumber",
        isExplicit = false,
        artist = artist,
        album = album,
        releaseYear = null,
        genre = "",
        audioFormat = "M4B",
        audioQuality = null,
        fileName = path.substringAfterLast('/'),
        albumId = 0L,
        durationMs = 100_000L,
        trackNumber = trackNumber,
        discNumber = 1,
        dateAddedSeconds = 1L,
        libraryPath = path,
        uri = TestUri("file://$path"),
        artUri = null,
        mediaKind = AudioMediaKind.Audiobook,
    )
}
