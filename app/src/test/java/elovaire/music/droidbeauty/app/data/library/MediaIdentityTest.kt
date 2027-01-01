package elovaire.music.droidbeauty.app.data.library

import android.net.TestUri
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaIdRelocationTest {
    @Test
    fun relocationPreservesInputOrderWithAndWithoutChains() {
        val direct = linkedMapOf(5L to 3L, -2L to 3L, 1L to -4L)
        assertEquals(direct.toList(), canonicalizeMediaIdRelocations(direct)?.toList())
        val chained = direct + (3L to 8L)
        assertEquals(
            listOf(5L to 8L, -2L to 8L, 1L to -4L, 3L to 8L),
            canonicalizeMediaIdRelocations(chained)?.toList(),
        )
        assertNull(canonicalizeMediaIdRelocations(direct + (3L to 0L)))
        assertNull(canonicalizeMediaIdRelocations(direct + (3L to 5L)))
    }
}

class MediaIdentityTest {
    @Test
    fun canonicalIdentityPreservesOpaquePathsQueriesAndFragments() {
        val cases = mapOf(
            "CONTENT://Provider/Doc/A%2FB?Key=A#B" to "content://provider/Doc/A%2FB?Key=A#B",
            "elovaire-network://Server?item=Aa" to "elovaire-network://server?item=Aa",
            "elovaire-network://server#ABC" to "elovaire-network://server#ABC",
            "FILE:///Music/Été" to "file:///Music/Été",
            "Opaque:CASE" to "opaque:CASE",
        )
        cases.forEach { (raw, expected) -> assertEquals(expected, TestUri(raw).canonicalOpaqueIdentity()) }
    }

    @Test
    fun revisionKeysPreserveFieldOrderAndMissingValueMarkers() {
        assertEquals("1000:10:-:0", MediaIdentityResolver.sourceRevisionKey(1000L, 10L))
        assertEquals("-:-:42:0", MediaIdentityResolver.sourceRevisionKey(-1L, null, 42L))
        assertEquals("0:0:0:1", MediaRevision(0L, 0L, 0L, 1L).stableKey)
    }

    @Test
    fun mediaStoreIdentityIncludesVolume() {
        val primary = MediaIdentityResolver.mediaStore("external_primary", 42L)
        val removable = MediaIdentityResolver.mediaStore("1234-5678", 42L)

        assertNotEquals(primary, removable)
        assertNotEquals(primary?.stableKey, removable?.stableKey)
    }

    @Test
    fun safIdentityUsesAuthorityAndDocumentNotDisplayNameOrTree() {
        val first = MediaIdentityResolver.safDocument("provider.one", "folder/song.mp3", "root-a")
        val overlappingTree = MediaIdentityResolver.safDocument("provider.one", "folder/song.mp3", "root-b")
        val otherProvider = MediaIdentityResolver.safDocument("provider.two", "folder/song.mp3", "root-a")

        assertEquals(first?.stableKey, overlappingTree?.stableKey)
        assertNotEquals(first?.stableKey, otherProvider?.stableKey)
    }

    @Test
    fun safDocumentIdentityPreservesOpaqueDocumentIdCase() {
        val upper = MediaIdentityResolver.safDocument("provider.one", "Folder/Song.MP3")
        val lower = MediaIdentityResolver.safDocument("provider.one", "folder/song.mp3")

        assertNotEquals(upper?.stableKey, lower?.stableKey)
    }

    @Test
    fun invalidIdentityPartsAreRejected() {
        assertNull(MediaIdentityResolver.mediaStore("", 1L))
        assertNull(MediaIdentityResolver.mediaStore("external", 0L))
        assertNull(MediaIdentityResolver.mediaStore("external", -1L))
        assertNull(MediaIdentityResolver.safDocument("provider", ""))
    }

    @Test
    fun revisionChangesWithoutChangingIdentity() {
        val original = song(modifiedSeconds = 10L)
        val edited = song(modifiedSeconds = 11L)

        assertEquals(MediaIdentityResolver.stableKey(original), MediaIdentityResolver.stableKey(edited))
        assertNotEquals(MediaIdentityResolver.revision(original), MediaIdentityResolver.revision(edited))
    }

    @Test
    fun sourceRevisionIsIndependentOfLocatorAndChangesWithContentSignals() {
        val first = MediaIdentityResolver.sourceRevisionKey(1_000L, 10L)
        val same = MediaIdentityResolver.sourceRevisionKey(1_000L, 10L)
        val changed = MediaIdentityResolver.sourceRevisionKey(1_000L, 11L)

        assertEquals(first, same)
        assertNotEquals(first, changed)
    }

    @Test
    fun portableRevisionPreservesWhitespaceAndBufferBoundaries() {
        val original = song(1L).copy(title = "AB ".repeat(600) + "É 🎵")
        val equivalent = original.copy(title = " ab\t  ".repeat(600) + "é 🎵 ")
        assertEquals(
            MediaIdentityResolver.portableIdentityRevision(listOf(original)),
            MediaIdentityResolver.portableIdentityRevision(listOf(equivalent)),
        )
        assertNotEquals(
            MediaIdentityResolver.portableIdentityRevision(listOf(original)),
            MediaIdentityResolver.portableIdentityRevision(listOf(original.copy(title = original.title + "x"))),
        )
    }

    @Test
    fun portableIdentityRevisionIgnoresLocatorAndArtworkChanges() {
        val original = song(modifiedSeconds = 10L)
        val relocated = original.copy(
            uri = TestUri("content://media/external/audio/media/500"),
            libraryPath = "/storage/emulated/0/Audiobooks/song.mp3",
            artUri = TestUri("content://art/changed"),
        )

        assertEquals(
            MediaIdentityResolver.portableIdentityRevision(listOf(original)),
            MediaIdentityResolver.portableIdentityRevision(listOf(relocated)),
        )
    }

    @Test
    fun portableIdentityRevisionDoesNotDependOnSongOrderWhenIdsCollide() {
        val primary = song(0L).copy(id = 7L, uri = TestUri("content://media/external_primary/audio/media/7"))
        val removable = song(0L).copy(
            id = 7L,
            uri = TestUri("content://media/1234-5678/audio/media/7"),
            title = "Removable",
        )

        assertEquals(
            MediaIdentityResolver.portableIdentityRevision(listOf(primary, removable)),
            MediaIdentityResolver.portableIdentityRevision(listOf(removable, primary)),
        )
    }

    @Test
    fun portableIdentityRevisionChangesWhenMatchFieldsChange() {
        val original = song(modifiedSeconds = 10L)
        val renamed = original.copy(title = "Renamed")

        assertNotEquals(
            MediaIdentityResolver.portableIdentityRevision(listOf(original)),
            MediaIdentityResolver.portableIdentityRevision(listOf(renamed)),
        )
    }

    @Test
    fun portableIdentityRevisionIncludesTrailingMatchFields() {
        val original = song(modifiedSeconds = 10L)
        val changed = original.copy(trackNumber = original.trackNumber + 1)

        assertNotEquals(
            MediaIdentityResolver.portableIdentityRevision(listOf(original)),
            MediaIdentityResolver.portableIdentityRevision(listOf(changed)),
        )
    }

    @Test
    fun portableIdentityChangeMatchesRevisionAcrossNormalizedAndUnrelatedEdits() {
        val original = song(modifiedSeconds = 10L)
        val revision = MediaIdentityResolver.portableIdentityRevision(listOf(original))
        val edits = listOf(
            original.copy(artUri = TestUri("content://art/changed")),
            original.copy(title = "  TITLE  "),
            original.copy(title = "Different"),
            original.copy(artist = "  ARTIST  "),
            original.copy(artist = "Other"),
            original.copy(album = "New album"),
            original.copy(albumArtist = "   "),
            original.copy(albumArtist = "Another artist"),
            original.copy(fileName = " SONG.MP3 "),
            original.copy(fileName = "other.mp3"),
            original.copy(durationMs = 2_000L),
            original.copy(trackNumber = 0),
        )
        edits.forEach { edited ->
            assertEquals(
                revision != MediaIdentityResolver.portableIdentityRevision(listOf(edited)),
                MediaIdentityResolver.portableIdentityChanged(original, edited),
            )
        }
    }

    @Test
    fun unknownContentProviderDoesNotFallBackToMutablePath() {
        val song = song(10L).copy(uri = TestUri("content://example.provider/item/1"))

        assertEquals(
            "uri:content://example.provider/item/1",
            MediaIdentityResolver.stableKey(song),
        )
    }

    @Test
    fun portableTrackIdentityRebindsAcrossProviderIds() {
        val original = song(10L)
        val moved = original.copy(
            id = 500L,
            uri = TestUri("content://media/external/audio/media/500"),
            libraryPath = null,
        )

        val identity = MediaIdentityResolver.trackMatchIdentity(original, sizeBytes = 123L)
        val result = MediaIdentityResolver.prepareTrackMatcher(listOf(moved)).resolve(identity)

        assertEquals(TrackMatchConfidence.Strong, result.confidence)
        assertEquals(moved, result.song)
    }

    @Test
    fun portableTrackIdentityDoesNotPickAnAmbiguousDuplicate() {
        val original = song(10L)
        val first = original.copy(id = 500L, uri = TestUri("content://media/external/audio/media/500"))
        val second = original.copy(id = 900L, uri = TestUri("content://media/external/audio/media/900"))

        val result = MediaIdentityResolver.prepareTrackMatcher(listOf(first, second))
            .resolve(MediaIdentityResolver.trackMatchIdentity(original))

        assertEquals(TrackMatchConfidence.Ambiguous, result.confidence)
        assertTrue(result.song == null)
    }

    @Test
    fun preparedTrackMatcherPreservesResultsAcrossTitleGroupsAndDuplicateSources() {
        val candidates = (1L..120L).map { id ->
            song(id).copy(
                id = id,
                title = when {
                    id % 11L == 0L -> "  "
                    id % 3L == 0L -> " Repeated   Title "
                    else -> "Title ${id % 17}"
                },
                artist = "Artist ${id % 4}",
                trackNumber = (id % 5).toInt(),
                libraryPath = null,
                uri = TestUri("content://media/external/audio/media/$id"),
            )
        }.let { it + it[0].copy(id = 999L) }
        val matcher = MediaIdentityResolver.prepareTrackMatcher(candidates)
        val identities = candidates.flatMap { candidate ->
            val identity = MediaIdentityResolver.trackMatchIdentity(candidate)
            listOf(identity, identity.copy(sourceStableKey = null), identity.copy(normalizedTitle = "missing"))
        } + MediaIdentityResolver.trackMatchIdentity(candidates.first()).copy(version = 99)

        identities.forEach { identity ->
            assertEquals(MediaIdentityResolver.resolveTrackMatch(identity, candidates), matcher.resolve(identity))
        }
    }

    @Test
    fun portableProjectionPreservesNormalizedValuesAndLastDuplicateWithoutLocators() {
        val first = song(10L).copy(artist = "  Ä  B ", albumArtist = null)
        val second = first.copy(id = 8L, albumArtist = "", album = first.artist)
        val edited = first.copy(title = "Other", albumArtist = first.artist)
        val songs = listOf(first, second, edited)
        val projection = MediaIdentityResolver.portableIdentityProjection(songs)
        assertEquals(
            songs.associateBy(Song::id) { MediaIdentityResolver.trackMatchIdentity(it, includeSourceStableKey = false) },
            projection.identitiesBySongId,
        )
    }

    private fun song(modifiedSeconds: Long): Song = Song(
        id = 1L,
        title = "Title",
        isExplicit = false,
        artist = "Artist",
        album = "Album",
        releaseYear = null,
        genre = "",
        audioFormat = "MP3",
        audioQuality = null,
        fileName = "song.mp3",
        albumId = 1L,
        durationMs = 1_000L,
        trackNumber = 1,
        discNumber = 1,
        dateAddedSeconds = 1L,
        dateModifiedSeconds = modifiedSeconds,
        libraryPath = "/storage/emulated/0/Music/song.mp3",
        uri = TestUri("content://media/external/audio/media/1"),
        artUri = null,
        metadataResolved = true,
    )
}
