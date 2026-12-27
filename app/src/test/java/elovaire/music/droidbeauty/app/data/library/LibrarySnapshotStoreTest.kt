package elovaire.music.droidbeauty.app.data.library

import android.net.TestUri
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibrarySnapshotStoreTest {
    @Test
    fun songSignatureChecksum_includesDateModifiedSeconds() {
        val baseline = songSignatureChecksum(
            id = 1L,
            dateAddedSeconds = 1_000L,
            dateModifiedSeconds = 111L,
        )

        val modified = songSignatureChecksum(
            id = 1L,
            dateAddedSeconds = 1_000L,
            dateModifiedSeconds = 222L,
        )

        assertNotEquals(baseline, modified)
    }

    @Test
    fun songSignatureChecksum_treatsMissingDateModifiedAsZero() {
        val withoutModified = songSignatureChecksum(
            id = 7L,
            dateAddedSeconds = 1_000L,
            dateModifiedSeconds = null,
        )

        val zeroModified = songSignatureChecksum(
            id = 7L,
            dateAddedSeconds = 1_000L,
            dateModifiedSeconds = 0L,
        )

        assertEquals(withoutModified, zeroModified)
    }

    @Test
    fun finiteFloatOrNull_rejectsInvalidSnapshotNumbers() {
        assertNull(finiteFloatOrNull(Double.NaN))
        assertNull(finiteFloatOrNull(Double.POSITIVE_INFINITY))
        assertNull(finiteFloatOrNull(Double.MAX_VALUE))
        assertEquals(0.92f, finiteFloatOrNull(0.92) ?: 0f, 0.001f)
    }

    @Test
    fun finiteFloatOrNull_acceptsFiniteSnapshotNumbers() {
        assertEquals(-4f, finiteFloatOrNull(-4.0) ?: 0f, 0.001f)
    }

    @Test
    fun signatureValidation_rejectsChangedCachedSongs() {
        val song = snapshotSong(id = 1L, modifiedSeconds = 10L)
        val signature = signatureFromSongs(listOf(song), "music")

        assertEquals(true, isLibrarySignatureValid(signature, listOf(song)))
        assertEquals(false, isLibrarySignatureValid(signature, listOf(song.copy(dateModifiedSeconds = 11L))))
    }

    @Test
    fun libraryContentRevisionIncludesPersistedSongFieldsWithoutRetainingSongs() {
        val song = snapshotSong(id = 1L, modifiedSeconds = 10L)
        val baseline = libraryContentRevision(listOf(song), "music", null)
        val changed = libraryContentRevision(
            songs = listOf(
                song.copy(
                    title = "Changed",
                    volumeNormalization = VolumeNormalizationMetadata(trackGainDb = -6f),
                ),
            ),
            filterFingerprint = "music",
            syncState = null,
        )

        assertNotEquals(baseline, changed)
    }

    @Test
    fun revisionPreservesSortedRecordBoundariesAcrossUtf8Batches() {
        val songs = (150L downTo 1L).map { snapshotSong(it, 10L).copy(title = "Żółć 🎵") }
        assertEquals(
            "77977a6f2594da1cede0eede38a5592e7efbf8a753dd96bf5f0459b2716bd15f",
            librarySongsContentRevision(songs),
        )
    }

    @Test
    fun songRevisionPreservesUtf8AndNullFieldEncoding() {
        val song = snapshotSong(id = 1L, modifiedSeconds = 10L).copy(
            title = "Żółć 🎵",
            volumeNormalization = VolumeNormalizationMetadata(trackGainDb = -6f),
        )

        assertEquals(
            "95e97f38460df5ce03818ee44b370ac08257c1e50609b9a3b2dd8fc68774f7de",
            librarySongsContentRevision(listOf(song)),
        )
    }

    @Test
    fun librarySongsContentRevisionIsStableAndChangesWithSearchableContent() {
        val song = snapshotSong(id = 1L, modifiedSeconds = 10L)
        val otherSong = snapshotSong(id = 2L, modifiedSeconds = 20L)

        assertEquals(
            librarySongsContentRevision(listOf(song)),
            librarySongsContentRevision(listOf(song)),
        )
        assertNotEquals(
            librarySongsContentRevision(listOf(song)),
            librarySongsContentRevision(listOf(song.copy(title = "Changed"))),
        )
        assertEquals(
            librarySongsContentRevision(listOf(song, otherSong)),
            librarySongsContentRevision(listOf(otherSong, song)),
        )
    }

    @Test
    fun snapshotSongValidation_keepsAudioRowsWithUnknownDuration() {
        assertEquals(true, isValidSnapshotSong(snapshotSong(id = 1L, modifiedSeconds = 10L)))
        assertEquals(false, isValidSnapshotSong(snapshotSong(id = 0L, modifiedSeconds = 10L)))
        assertEquals(
            true,
            isValidSnapshotSong(snapshotSong(id = 1L, modifiedSeconds = 10L).copy(durationMs = 0L)),
        )
        assertEquals(
            false,
            isValidSnapshotSong(snapshotSong(id = 1L, modifiedSeconds = 10L).copy(durationMs = -1L)),
        )
    }

    @Test
    fun snapshotSongValidation_acceptsCaseInsensitiveUriSchemes() {
        val song = snapshotSong(id = 1L, modifiedSeconds = 10L)

        assertEquals(true, isValidSnapshotSong(song.copy(uri = TestUri("CONTENT://media/external/audio/media/1"))))
        assertEquals(true, isValidSnapshotSong(song.copy(uri = TestUri("FILE:///storage/music/track.mp3"))))
    }

    private fun snapshotSong(id: Long, modifiedSeconds: Long): Song {
        return Song(
            id = id,
            title = "Track",
            isExplicit = false,
            artist = "Artist",
            album = "Album",
            releaseYear = null,
            genre = "Genre",
            audioFormat = "MP3",
            audioQuality = null,
            fileName = "track.mp3",
            albumId = 2L,
            durationMs = 1_000L,
            trackNumber = 1,
            discNumber = 1,
            dateAddedSeconds = 1L,
            dateModifiedSeconds = modifiedSeconds,
            uri = TestUri("content://media/external/audio/media/$id"),
            artUri = null,
        )
    }
}
