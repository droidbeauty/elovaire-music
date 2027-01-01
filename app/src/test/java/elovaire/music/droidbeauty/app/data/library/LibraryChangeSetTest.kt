package elovaire.music.droidbeauty.app.data.library

import android.net.TestUri
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryChangeSetTest {
    @Test
    fun refreshedRowsRespectTheFallbackPathWhenUrisAreEqual() {
        val old = song(uri = "file:///")
        val edited = old.copy(title = "Edited", uri = TestUri("file:///"))
        val updated = LibraryChangeSetCalculator.between(listOf(old), listOf(edited))
        assertEquals(listOf(LibrarySongUpdate(old, edited)), updated.updated)

        val moved = edited.copy(libraryPath = "/music/new.flac")
        val changed = LibraryChangeSetCalculator.between(listOf(old), listOf(moved))
        assertEquals(listOf(old), changed.removed)
        assertEquals(listOf(moved), changed.added)
    }

    @Test
    fun idOnlyReindexRelocatesUserData() {
        val old = song()
        val new = old.copy(id = old.id + 1)
        val change = LibraryChangeSetCalculator.between(listOf(old), listOf(new))
        assertEquals(listOf(LibrarySongRelocation(old, new)), change.relocated)
    }

    @Test
    fun relocationRequiresOneOldAndOneNewLocator() {
        val old = song()
        val other = old.copy(id = 9L, uri = TestUri("content://other/9"))
        val new = old.copy(id = 7L, uri = TestUri("content://other/7"))
        for ((before, after) in listOf(listOf(old, other) to listOf(new), listOf(old) to listOf(new, other))) {
            val result = LibraryChangeSetCalculator.between(before, after)
            assertTrue(result.relocated.isEmpty())
            assertEquals(before, result.removed)
            assertEquals(after, result.added)
        }
    }

    @Test
    fun relocationDoesNotHideASubsequentMetadataPatch() {
        val old = song()
        val moved = old.copy(libraryPath = "/music/new.flac")
        val edited = moved.copy(title = "Edited")
        val changes = LibraryChangeSetCalculator.fromPatches(
            listOf(LibrarySongPatch(old, moved), LibrarySongPatch(moved, edited)),
        )
        assertEquals(listOf(LibrarySongRelocation(old, moved)), changes.relocated)
        assertEquals(listOf(LibrarySongUpdate(moved, edited)), changes.updated)
    }

    @Test
    fun unchangedSnapshotsSkipIndexing() {
        val first = song()
        val second = first.copy(id = 2L, uri = TestUri("content://media/external/audio/media/2"))
        val previous = listOf(first, second)
        val next = listOf(first.copy(), second.copy())

        assertSame(LibraryChangeSet.Empty, LibraryChangeSetCalculator.between(previous, next))
        assertEquals(
            listOf("Changed"),
            LibraryChangeSetCalculator.between(previous, listOf(first, second.copy(title = "Changed")))
                .updated.map { it.after.title },
        )
    }

    @Test
    fun metadataEditIsUpdatedWithoutBecomingAddAndRemove() {
        val before = song(title = "Before")
        val after = before.copy(title = "After")

        val changes = LibraryChangeSetCalculator.between(listOf(before), listOf(after))

        assertEquals(emptyList<Song>(), changes.added)
        assertEquals(emptyList<Song>(), changes.removed)
        assertEquals(listOf(after), changes.updated.map { it.after })
        assertTrue(changes.relocated.isEmpty())
        assertEquals(setOf(before.albumId), changes.affectedAlbumIds)
    }

    @Test
    fun artworkLocatorChangeIsAnUpdateNotAUserDataRelocation() {
        val before = song()
        val after = before.copy(artUri = TestUri("content://media/external/audio/albumart/2"))

        val changes = LibraryChangeSetCalculator.between(listOf(before), listOf(after))

        assertTrue(changes.relocated.isEmpty())
        assertEquals(listOf(after), changes.updated.map { it.after })
        assertEquals(
            setOf("content://art/1", "content://media/external/audio/albumart/2"),
            changes.artworkInvalidatedUris,
        )
    }

    @Test
    fun stableProviderIdentityTurnsMoveIntoRelocation() {
        val before = song()
        val after = before.copy(
            fileName = "renamed.flac",
            libraryPath = "/music/renamed.flac",
        )

        val changes = LibraryChangeSetCalculator.between(listOf(before), listOf(after))

        assertTrue(changes.added.isEmpty())
        assertTrue(changes.removed.isEmpty())
        assertEquals(listOf(after), changes.relocated.map { it.after })
        assertTrue(changes.updated.isEmpty())
    }

    @Test
    fun providerReindexWithSamePathDoesNotBecomeAddAndRemove() {
        val before = song(uri = "content://media/external/audio/media/1")
        val after = before.copy(uri = TestUri("content://media/external/audio/media/2"), id = 2L)

        val changes = LibraryChangeSetCalculator.between(listOf(before), listOf(after))

        assertTrue(changes.added.isEmpty())
        assertTrue(changes.removed.isEmpty())
        assertEquals(listOf(after), changes.relocated.map { it.after })
        assertFalse(changes.isEmpty)
    }

    @Test
    fun providerReindexMatchesNormalizedPathsAmongUnchangedSongs() {
        val before = song().copy(libraryPath = "  \\music\\track.flac  ")
        val after = before.copy(id = 2L, uri = TestUri("content://media/external/audio/media/2"), libraryPath = "/music/track.flac")
        val unchanged = song(uri = "content://media/external/audio/media/3").copy(id = 3L, libraryPath = "/music/other.flac")

        val changes = LibraryChangeSetCalculator.between(listOf(unchanged, before), listOf(unchanged, after))

        assertEquals(listOf(LibrarySongRelocation(before, after)), changes.relocated)
        assertTrue(changes.added.isEmpty())
        assertTrue(changes.removed.isEmpty())
        assertTrue(changes.updated.isEmpty())
    }

    @Test
    fun duplicateKeysUseLastValueAndReorderingStillSignalsAChangedList() {
        val first = song()
        val second = first.copy(id = 2L, uri = TestUri("content://media/external/audio/media/2"))
        val edited = first.copy(title = "Edited")
        val changes = LibraryChangeSetCalculator.between(listOf(first, edited, second), listOf(first, second))
        assertEquals(listOf(LibrarySongUpdate(edited, first)), changes.updated)
        assertTrue(changes.removed.isEmpty())
        val reordered = LibraryChangeSetCalculator.diffIfChanged(listOf(first, second), listOf(second, first))
        assertTrue(reordered?.isEmpty == true)
    }

    @Test
    fun directRelocationsPrecedeReindexedPathsAndUnrelatedRemovalsKeepOrder() {
        fun track(id: Long) = song(uri = "content://media/external/audio/media/$id")
            .copy(id = id, libraryPath = "/music/$id.flac")
        val previous = (1L..4L).map(::track)
        val direct = previous[1].copy(libraryPath = "/music/renamed.flac")
        val reindexed = track(5L).copy(libraryPath = previous[2].libraryPath)
        val added = track(6L)
        val changes = LibraryChangeSetCalculator.between(previous, listOf(reindexed, added, direct))
        assertEquals(listOf(direct, reindexed), changes.relocated.map { it.after })
        assertEquals(listOf(previous.first(), previous.last()), changes.removed)
        assertEquals(listOf(added), changes.added)
        assertTrue(changes.updated.isEmpty())
    }

    private fun song(
        title: String = "Track",
        uri: String = "content://media/external/audio/media/1",
    ) = Song(
        id = 1L,
        title = title,
        isExplicit = false,
        artist = "Artist",
        album = "Album",
        releaseYear = null,
        genre = "Genre",
        audioFormat = "FLAC",
        audioQuality = null,
        fileName = "track.flac",
        albumId = 2L,
        durationMs = 1_000L,
        trackNumber = 1,
        discNumber = 1,
        dateAddedSeconds = 1L,
        dateModifiedSeconds = 1L,
        libraryPath = "/music/track.flac",
        uri = TestUri(uri),
        artUri = TestUri("content://art/1"),
        metadataResolved = true,
    )
}
