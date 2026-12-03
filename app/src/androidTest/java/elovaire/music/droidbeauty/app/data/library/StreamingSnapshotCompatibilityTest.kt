package elovaire.music.droidbeauty.app.data.library

import android.content.ContextWrapper
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.LibrarySnapshot
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import java.io.File
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamingSnapshotCompatibilityTest {
    private inline fun withStore(block: (LibrarySnapshotStore, File) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "snapshot-compat-${UUID.randomUUID()}")
        check(directory.mkdirs())
        val context = object : ContextWrapper(target) { override fun getFilesDir(): File = directory }
        try { block(LibrarySnapshotStore(context), directory.resolve("library_snapshot_v7.json")) }
        finally { directory.deleteRecursively() }
    }

    private fun padForStreaming(file: File) {
        file.appendText(" ".repeat(5 * 1024 * 1024))
    }

    private fun saved(store: LibrarySnapshotStore, file: File): List<Song> {
        val song = Song(id = 1, title = "Track", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null,
            fileName = "one.mp3", albumId = 2, durationMs = 1000, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 1, uri = Uri.parse("content://media/external/audio/media/1"), artUri = null,
            albumArtist = "Album Artist", description = "Description", bookmarkMs = 321,
            volumeNormalization = VolumeNormalizationMetadata(trackGainDb = -3.5f, trackPeak = 0.9f))
        store.save(LibrarySnapshot(listOf(song), emptyList()), "test")
        padForStreaming(file)
        return checkNotNull(store.loadSongs()).also { songs ->
            assertEquals("Album Artist", songs.single().albumArtist)
            assertEquals("Description", songs.single().description)
            assertEquals(321L, songs.single().bookmarkMs)
            assertEquals(-3.5f, checkNotNull(songs.single().volumeNormalization?.trackGainDb), 0.001f)
        }
    }

    @Test fun largeIntegerIdsRoundTripExactly() = withStore { store, file ->
        val song = saved(store, file).single().copy(id = 9_007_199_254_740_993L)
        store.save(LibrarySnapshot(listOf(song), emptyList()), "test")
        padForStreaming(file)
        assertEquals(song.id, checkNotNull(store.loadSongs()).single().id)
    }

    @Test fun emptyLibraryRoundTrips() = withStore { store, file ->
        store.save(LibrarySnapshot(emptyList(), emptyList()), "test")
        padForStreaming(file)
        assertEquals(emptyList<Song>(), store.loadSongs())
    }

    @Test fun snapshotsOnBothSidesOfSizeBoundaryDecodeIdentically() = withStore { store, file ->
        val expected = saved(store, file)
        val json = file.readText().trimEnd()
        val jsonBytes = json.toByteArray(Charsets.UTF_8).size
        listOf(4 * 1024 * 1024 - 1, 4 * 1024 * 1024 + 1).forEach { size ->
            file.writeText(json + " ".repeat(size - jsonBytes))
            assertEquals(size.toLong(), file.length())
            assertEquals(expected, store.loadSongs())
        }
    }

    @Test fun truncatedSnapshotIsDiscarded() = withStore { store, file ->
        saved(store, file)
        file.writeText("{")
        padForStreaming(file)
        assertNull(store.loadSongs())
        assertFalse(file.exists())
    }

    @Test fun truncatedArrayIsDiscarded() = withStore { store, file ->
        saved(store, file)
        file.writeText(file.readText().trimEnd().dropLast(2))
        padForStreaming(file)
        assertNull(store.loadSongs())
        assertFalse(file.exists())
    }

    @Test fun lastDuplicateSongsKeyControlsSignatureValidation() = withStore { store, file ->
        saved(store, file)
        file.writeText(file.readText().trimEnd().dropLast(1) + ",\"songs\":[]}")
        padForStreaming(file)
        assertNull(store.loadSongs())
        assertFalse(file.exists())
    }

    @Test fun numericStringsAndUnknownNestedValuesPreserveDecodedSongs() = withStore { store, file ->
        val expected = saved(store, file)
        val root = JSONObject(file.readText())
        root.put("version", "7")
        root.put("songCount", "1")
        val row = root.getJSONArray("songs").getJSONObject(0)
        row.put("id", "1")
        row.put("durationMs", "1000")
        row.put("unknown", JSONObject("{\"a\":[1,null,{\"x\":true}]}"))
        file.writeText(root.toString())
        padForStreaming(file)
        assertEquals(expected, store.loadSongs())
    }

    @Test fun trailingLegacyContentIsHandledLikeOriginalParser() = withStore { store, file ->
        val expected = saved(store, file)
        file.appendText(" trailing legacy content")
        assertEquals(expected, store.loadSongs())
    }
}
