package elovaire.music.droidbeauty.app.data.library

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumCanonicalizationInstrumentedTest {
    @Test
    fun scanOrderAndTreeKeysRemainSourceScoped() {
        val rows = List(512) { i -> song(i, collisions = true).copy(dateAddedSeconds = (i / 32).toLong()) }
            .shuffled(kotlin.random.Random(91)).toMutableList()
        val expected = rows.sortedWith(compareByDescending<Song> { it.dateAddedSeconds }.thenBy { MediaIdentityResolver.stableKey(it) })
        sortLibrarySongsInPlace(rows)
        assertEquals(expected, rows)
        val tree = Uri.parse("content://Provider/tree/root%2Fmusic/document/song")
        assertEquals("provider|root/music", safTreeIdentity(tree))
        assertEquals("media|" + rows.first().uri, safTreeIdentity(rows.first().uri))
        assertEquals(null, safTreeIdentity(Uri.parse("file:///song.mp3")))
    }

    @Test
    fun singleAndBulkEditsMatchFullAlbumRebuildAcrossVolumes() {
        val rows = List(256) { i -> song(i, collisions = true).copy(id = i / 2L + 1) }
        // The row id can collide across devices even when the source URI differs only by volume.
        val colliding = rows.map { row ->
            row.copy(uri = Uri.withAppendedPath(Uri.parse(row.uri.toString().substringBeforeLast('/')), row.id.toString()))
        }
        val snapshot = LibrarySnapshotAssembler.assembleDeduplicatedSongs(colliding)
        val state = LibraryContentState(songs = snapshot.songs, albums = snapshot.albums, contentRevision = snapshot.contentRevision)
        val publisher = LibrarySnapshotPublisher({}, { state })
        for (count in listOf(1, 128)) {
            val edits = state.songs.takeLast(count).map { it.copy(genre = "Jazz") }
            val result = publisher.patchSongs(edits, emptySet(), emptySet(), publishResult = false).state
            val expected = state.songs.dropLast(count) + edits
            assertEquals(expected, result.songs)
            assertEquals(buildAlbumsFromSongs(expected).sortedBy { it.id }, result.albums.sortedBy { it.id })
        }
    }

    @Test
    fun metadataPatchPublishesEverySongMovedByAlbumCollision() {
        val songs = List(1_000) { index ->
            val item = song(index, collisions = false)
            if (index in 20..39) {
                item.copy(uri = Uri.parse("content://media/1234-5678/audio/media/${index + 1}"))
            } else {
                item
            }
        }
        val initial = LibrarySnapshotAssembler.assembleDeduplicatedSongs(songs)
        val current = LibraryContentState(initial.songs, initial.albums, contentRevision = initial.contentRevision)
        val edited = songs.first().copy(albumId = songs[20].albumId, album = songs[20].album)
        val patch = LibrarySnapshotPublisher({}, { current }).patchSongs(listOf(edited), emptySet(), emptySet())
        val expected = LibrarySnapshotAssembler.assembleDeduplicatedSongs(listOf(edited) + songs.drop(1))

        assertEquals(expected.songs, patch.state.songs)
        assertEquals(expected.albums.associateBy { it.id }, patch.state.albums.associateBy { it.id })
        assertEquals((listOf(1L) + (21L..40L)).toSet(), patch.changeSet.updated.map { it.after.id }.toSet())
    }

    @Test
    fun canonicalizationPreservesOrderAndIdentityAtLibraryScale() {
        for (size in listOf(1_000, 10_000, 50_000)) {
            for (collisions in listOf(false, true)) {
                qualify(size, collisions)
            }
        }
    }

    @Test
    fun lastRowCanIntroduceAVolumeOrNegativeAlbumCollision() {
        val songs = List(100) { song(it, collisions = false) }
        val first = songs.first()
        val other = songs.last().copy(
            albumId = first.albumId,
            uri = Uri.parse("content://media/1234-5678/audio/media/100"),
        )
        val resolved = LibrarySnapshotAssembler.canonicalizeAlbumIds(songs.dropLast(1) + other)
        assertSame(first, resolved.first())
        assertNotEquals(first.albumId, resolved.last().albumId)

        val negative = first.copy(albumId = -1L, albumArtist = "  ÄRTIST ")
        val equivalent = songs[1].copy(albumId = -1L, albumArtist = "ärtist", artist = " artist ", album = " ALBUM 0 ")
        val distinct = songs[2].copy(albumId = -1L, albumArtist = "Other")
        val mixed = songs.drop(3) + listOf(negative, equivalent, distinct)
        val split = LibrarySnapshotAssembler.canonicalizeAlbumIds(mixed)
        assertSame(mixed.first(), split.first())
        assertEquals(split[97].albumId, split[98].albumId)
        assertNotEquals(split[97].albumId, split.last().albumId)
        assertEquals(split, LibrarySnapshotAssembler.canonicalizeAlbumIds(mixed.reversed()).reversed())
    }

    @Test
    fun volumeLookupAgreesWithSourceResolutionForValidAndMalformedUris() {
        val first = song(0, collisions = false)
        for (raw in listOf(
            "content://media/EXTERNAL_PRIMARY/audio/media/1",
            "content://media/1234-5678/audio/media/42",
            "content://media/1234-5678/audio/media/0",
            "content://media/other/audio/media/invalid",
            "content://media/%20/audio/media/8",
            "content://provider/other/audio/media/8",
            "file://media/other/audio/media/8",
        )) {
            val uri = Uri.parse(raw)
            val source = MediaIdentityResolver.resolve(first.copy(uri = uri))
            val expected = (source as? MediaSourceIdentity.MediaStoreItem)?.volumeName
            assertEquals(raw, expected, MediaIdentityResolver.mediaStoreVolume(uri))
        }
    }

    private fun qualify(size: Int, collisions: Boolean) {
        val songs = List(size) { index -> song(index, collisions) }
        val expected = LibrarySnapshotAssembler.canonicalizeAlbumIds(songs)
        if (!collisions) assertSame(songs, expected)
        assertEquals(songs.map(Song::id), expected.map(Song::id))
        assertEquals(size / 20 * if (collisions) 2 else 1, expected.map(Song::albumId).distinct().size)
        val expectedIds = expected.map(Song::albumId)
        val result = LibrarySnapshotAssembler.canonicalizeAlbumIds(songs)
        assertEquals(expectedIds, result.map(Song::albumId))
        songs.indices.filter { !collisions || it % 2 == 0 }.forEach { assertSame(songs[it], result[it]) }
    }

    private fun song(index: Int, collisions: Boolean): Song {
        val volume = if (collisions && index % 2 != 0) "1234-5678" else "external_primary"
        return Song(
            id = index.toLong() + 1,
            title = "Track $index",
            isExplicit = false,
            artist = "Artist",
            album = "Album ${index / 20}",
            releaseYear = null,
            genre = "Genre",
            audioFormat = "MP3",
            audioQuality = null,
            fileName = "$index.mp3",
            albumId = index.toLong() / 20 + 1,
            durationMs = 180_000L,
            trackNumber = index % 20 + 1,
            discNumber = 1,
            dateAddedSeconds = 1L,
            uri = Uri.parse("content://media/$volume/audio/media/${index + 1}"),
            artUri = null,
        )
    }
}
