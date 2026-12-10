package elovaire.music.droidbeauty.app.data.library

import android.content.ContextWrapper
import android.net.Uri
import android.util.AtomicFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.LibrarySnapshot
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SnapshotWriteFailureTest {
    @Test
    fun failedMidStreamWriteKeepsPreviousSnapshot() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "snapshot-failure-${UUID.randomUUID()}")
        check(dir.mkdirs())
        val context = object : ContextWrapper(target) { override fun getFilesDir(): File = dir }
        var fail = false
        var underlying: FileOutputStream? = null
        val store = LibrarySnapshotStore(context) { path ->
            object : AtomicFile(path) {
                override fun startWrite(): FileOutputStream {
                    val original = super.startWrite()
                    if (!fail) return original
                    underlying = original
                    return object : FileOutputStream(original.fd) {
                        private var remaining = 20_000
                        override fun write(bytes: ByteArray, offset: Int, length: Int) {
                            if (remaining <= 0) throw IOException("synthetic full disk")
                            val part = minOf(length, remaining)
                            super.write(bytes, offset, part)
                            remaining -= part
                            if (part != length) throw IOException("synthetic full disk")
                        }
                    }
                }
            }
        }
        fun song(id: Int) = Song(
            id = id.toLong(), title = "Track $id", isExplicit = false, artist = "Artist", album = "Album",
            releaseYear = null, genre = "", audioFormat = "FLAC", audioQuality = null, fileName = "$id.flac",
            albumId = 1, durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
            uri = Uri.parse("content://media/external/audio/media/$id"), artUri = null,
        )
        try {
            val previous = listOf(song(1))
            store.save(LibrarySnapshot(previous, emptyList()), "before")
            val file = File(dir, "library_snapshot_v7.json")
            val before = file.readBytes()
            fail = true
            assertThrows(IOException::class.java) {
                store.save(LibrarySnapshot((1..1000).map(::song), emptyList()), "after")
            }
            fail = false
            assertArrayEquals(before, file.readBytes())
            assertEquals(previous, store.loadSongs())
        } finally {
            runCatching { underlying?.close() }
            dir.deleteRecursively()
        }
    }
    @Test
    fun normalizationAndSyncMetadataRetainEstablishedEncoding() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(target.cacheDir, "snapshot-values-${UUID.randomUUID()}")
        check(dir.mkdirs())
        val context = object : ContextWrapper(target) { override fun getFilesDir(): File = dir }
        try {
            val song = Song(
                id = 9_007_199_254_740_993L, title = "Quote \" / 🎵", isExplicit = true,
                artist = "Artist", album = "Album", releaseYear = null, genre = "", audioFormat = "FLAC",
                audioQuality = null, fileName = "one.flac", albumId = 1, durationMs = 1000,
                trackNumber = 1, discNumber = 1, dateAddedSeconds = 1,
                uri = Uri.parse("content://media/external/audio/media/1"), artUri = null, bookmarkMs = 44,
                volumeNormalization = VolumeNormalizationMetadata(
                    trackGainDb = -0.0f, albumGainDb = Float.NaN, trackPeak = 0.9f, albumPeak = Float.POSITIVE_INFINITY,
                ),
            )
            val sync = LibraryMediaStoreSyncState("sync-🎵", listOf(LibraryMediaStoreVolumeSyncState("external", "v1", 12)))
            val store = LibrarySnapshotStore(context)
            store.save(LibrarySnapshot(listOf(song), emptyList()), "fingerprint", sync)
            val root = JSONObject(File(dir, "library_snapshot_v7.json").readText())
            val normalization = root.getJSONArray("songs").getJSONObject(0).getJSONObject("volumeNormalization")
            assertFalse(normalization.has("albumGainDb"))
            assertFalse(normalization.has("albumPeak"))
            val loaded = checkNotNull(store.load())
            assertEquals(sync, loaded.syncState)
            assertEquals(song.id, loaded.snapshot.songs.single().id)
            assertEquals(song.title, loaded.snapshot.songs.single().title)
            assertEquals(0.0f.toRawBits(), loaded.snapshot.songs.single().volumeNormalization!!.trackGainDb!!.toRawBits())
        } finally { dir.deleteRecursively() }
    }
}
