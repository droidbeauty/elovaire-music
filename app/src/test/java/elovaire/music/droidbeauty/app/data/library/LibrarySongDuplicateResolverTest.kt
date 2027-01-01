package elovaire.music.droidbeauty.app.data.library

import android.net.TestUri
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySongDuplicateResolverTest {
    @Test
    fun loadedDocumentsKeepFirstOccurrenceAndYieldToLaterPreferredRows() {
        val document = song(-1L).copy(uri = TestUri("content://documents/document/music%3A1"))
        val other = song(0L, path = null).copy(uri = TestUri("content://documents/document/music%3A2"))
        val preferred = song(10L)
        val rows = listOf(document, other, other.copy(id = -3L), preferred)
        assertEquals(listOf(preferred, other), LibrarySongDuplicateResolver.dedupeLoadedSnapshotSongs(rows))
    }

    @Test
    fun safDuplicateStillReservesItsUriWhenMediaStoreWinsByPath() {
        val media = song(1L)
        val first = song(-1L)
        val alias = first.copy(id = -2L, libraryPath = "/different.flac")
        val unrelated = song(-3L, path = "/different.flac")
        val saf = listOf(first, alias, unrelated)

        assertEquals(listOf(media, unrelated), LibrarySongDuplicateResolver.mergeMediaStoreAndSafSongs(listOf(media), saf))
        assertEquals(listOf(media, unrelated), LibrarySongDuplicateResolver.dedupeLoadedSnapshotSongs(saf + media))
    }

    @Test
    fun canonicalMediaUrisPreserveOpaquePathsAndQueries() {
        val uri = "content://media/Volume/audio/media/9?Name=Case#Part"
        assertEquals(uri, TestUri(uri).canonicalOpaqueIdentity())
        assertEquals(uri, TestUri(uri.replace("content://media", "CONTENT://MEDIA")).canonicalOpaqueIdentity())
        assertEquals("content://media.other/A", TestUri("content://media.OTHER/A").canonicalOpaqueIdentity())
    }

    @Test
    fun mediaStoreSongWinsOverSafSongWithSameRealPath() {
        val result = LibrarySongDuplicateResolver.mergeMediaStoreAndSafSongs(
            mediaStoreSongs = listOf(song(id = 1L, path = "/storage/emulated/0/Music/Album/Track.flac")),
            safSongs = listOf(song(id = -1L, path = "/storage/emulated/0/Music/Album/Track.flac")),
        )

        assertEquals(listOf(1L), result.map(Song::id))
    }

    @Test
    fun safSyntheticPathDoesNotMatchRealPathByAccident() {
        val result = LibrarySongDuplicateResolver.mergeMediaStoreAndSafSongs(
            mediaStoreSongs = listOf(song(id = 1L, artist = "Media artist")),
            safSongs = listOf(song(id = -1L, path = "saf/abc/Album/Track.flac", artist = "Saf artist")),
        )

        assertEquals(listOf(1L, -1L), result.map(Song::id))
    }

    @Test
    fun metadataAloneDoesNotMergeWhenPathUnavailable() {
        val result = LibrarySongDuplicateResolver.mergeMediaStoreAndSafSongs(
            mediaStoreSongs = listOf(song(id = 1L, path = null)),
            safSongs = listOf(song(id = -1L, path = "saf/abc/Album/Track.flac")),
        )

        assertEquals(listOf(1L, -1L), result.map(Song::id))
    }

    @Test
    fun differentFoldersWithSameMetadataRemainWhenRealPathsDiffer() {
        val result = LibrarySongDuplicateResolver.mergeMediaStoreAndSafSongs(
            mediaStoreSongs = listOf(song(id = 1L, path = "/storage/emulated/0/Music/One/Track.flac")),
            safSongs = listOf(song(id = -1L, path = "/storage/emulated/0/Music/Two/Track.flac")),
        )

        assertEquals(listOf(1L, -1L), result.map(Song::id))
    }

    @Test
    fun realPathIdentityPreservesCaseSensitiveNames() {
        assertTrue(
            LibrarySongDuplicateResolver.normalizedRealPath("/storage/emulated/0/Music/FLAC/track.mp3") !=
                LibrarySongDuplicateResolver.normalizedRealPath("/storage/emulated/0/Music/flac/track.mp3"),
        )
    }

    @Test
    fun distinctSafSongsWithSameMetadataRemain() {
        val result = LibrarySongDuplicateResolver.mergeMediaStoreAndSafSongs(
            mediaStoreSongs = emptyList(),
            safSongs = listOf(
                song(id = -1L, path = "saf/one/Album/Track.flac"),
                song(id = -2L, path = "saf/two/Album/Track.flac"),
            ),
        )

        assertEquals(listOf(-1L, -2L), result.map(Song::id))
    }

    @Test
    fun loadedSnapshotKeepsAmbiguousSourcesSeparate() {
        val result = LibrarySongDuplicateResolver.dedupeLoadedSnapshotSongs(
            listOf(
                song(id = -1L, path = "saf/abc/Album/Track.flac"),
                song(id = 1L, path = null),
            ),
        )

        assertEquals(listOf(1L, -1L), result.map(Song::id))
    }

    private fun song(
        id: Long,
        path: String? = "/storage/emulated/0/Music/Album/Track.flac",
        artist: String = "Artist",
    ): Song {
        return Song(
            id = id,
            title = "Track",
            isExplicit = false,
            artist = artist,
            album = "Album",
            releaseYear = null,
            genre = "",
            audioFormat = "FLAC",
            audioQuality = null,
            fileName = "Track.flac",
            albumId = if (id > 0L) 1L else -1L,
            durationMs = 180_000L,
            trackNumber = 1,
            discNumber = 1,
            dateAddedSeconds = 1L,
            dateModifiedSeconds = null,
            libraryPath = path,
            uri = TestUri("content://song/$id"),
            artUri = null,
            metadataResolved = true,
            albumArtist = artist,
            volumeNormalization = null,
        )
    }
}
