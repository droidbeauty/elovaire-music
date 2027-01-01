package elovaire.music.droidbeauty.app.data.settings

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UserDataRecoverySnapshotInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun userDataRecoverySnapshotRoundTripsAndRejectsCorruption() {
        val fileName = "user_data_recovery_test_${java.util.UUID.randomUUID()}.json"
        val file = context.filesDir.resolve(fileName)
        file.delete()
        file.resolveSibling("${file.name}.bak").delete()
        val recovery = UserDataRecoverySnapshot(context, FixedClock, fileName)
        val expected = UserDataSnapshot(
            playlists = listOf(Playlist(41L, "Saved", listOf(11L, -22L))),
            favoriteSongIds = listOf(11L, -22L),
            songPlayCounts = mapOf(11L to 3, -22L to 2),
            albumPlayCounts = mapOf(7L to 4, -70L to 1),
            recentSongIds = listOf(-22L, 11L),
            recentAlbumIds = listOf(-70L, 7L),
            lastPlayedCollectionKind = PlaybackCollectionKind.Album,
            lastPlayedCollectionId = -70L,
            searchHistory = listOf(
                SearchHistoryEntry(
                    key = "album:-70",
                    kind = SearchHistoryKind.Album,
                    title = "Saved",
                    subtitle = "Artist",
                    artUri = Uri.parse("content://art/-70"),
                    albumId = -70L,
                    query = "saved",
                ),
            ),
        )

        assertEquals(null, recovery.read())
        recovery.write(expected)
        assertEquals(expected, recovery.read())

        val signed = expected.copy(lastPlayedCollectionId = Long.MIN_VALUE)
        recovery.write(signed)
        assertEquals(signed, recovery.read())
        file.writeText(file.readText().replace("\"checksum\":\"", "\"checksum\":\"broken"))
        assertEquals(null, recovery.read())
        file.delete()
    }

    @Test
    fun historyChangesPreserveLargeUnicodePlaylists() {
        val file = context.filesDir.resolve("recovery-${java.util.UUID.randomUUID()}.json")
        val writer = UserDataRecoverySnapshot(context, FixedClock, file.name)
        val ids = MutableList(1000) { it % 50 + 1L }
        val snapshot = UserDataSnapshot(playlists = List(100) { Playlist(it + 1L, "Łódź 🎵 $it", ids) })
        try {
            repeat(2) { sample ->
                val updated = snapshot.copy(songPlayCounts = mapOf(1L to sample + 1))
                writer.write(updated)
                assertEquals(updated, writer.read())
            }
            ids[0] = 99L
            writer.write(snapshot)
            assertEquals(snapshot, UserDataRecoverySnapshot(context, FixedClock, file.name).read())
        } finally {
            android.util.AtomicFile(file).delete()
        }
    }

    @Test
    fun oversizedCollectionsCannotReplaceAValidCheckpoint() {
        val file = context.filesDir.resolve("recovery-${java.util.UUID.randomUUID()}.json")
        val writer = UserDataRecoverySnapshot(context, FixedClock, file.name)
        val saved = UserDataSnapshot(favoriteSongIds = listOf(1L), songPlayCounts = mapOf(1L to 3))
        try {
            writer.write(saved)
            val ids = (1L..100_001L).toList()
            val counts = ids.associateWith { 1 }
            val playlist = Playlist(9L, "Saved", listOf(1L))
            val history = SearchHistoryEntry("artist:a", SearchHistoryKind.Artist, "A", "", null)
            for (invalid in listOf(
                saved.copy(playlists = listOf(playlist, playlist.copy(name = "Other"))),
                saved.copy(playlists = listOf(playlist.copy(songIds = listOf(0L)))),
                saved.copy(favoriteSongIds = listOf(0L)),
                saved.copy(songPlayCounts = mapOf(1L to -1)),
                saved.copy(albumPlayCounts = mapOf(0L to 1)),
                saved.copy(recentSongIds = (1L..25L).toList()),
                saved.copy(recentAlbumIds = listOf(0L)),
                saved.copy(searchHistory = listOf(history, history)),
                saved.copy(searchHistory = listOf(history.copy(title = "a".repeat(16385)))),

                saved.copy(smartPlaylists = listOf(SmartPlaylist(
                    id = 1L, name = "Invalid", limit = 0, createdAtMs = 1L, updatedAtMs = 1L,
                ))),
                saved.copy(favoriteSongIds = ids),
                saved.copy(songPlayCounts = counts),
                saved.copy(albumPlayCounts = counts),
                saved.copy(playlists = listOf(Playlist(1L, "Long", ids))),
            )) {
                org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { writer.write(invalid) }
                assertEquals(saved, writer.read())
            }
        } finally {
            android.util.AtomicFile(file).delete()
        }
    }

    private object FixedClock : AppClock {
        override fun wallTimeMs(): Long = 1_000L
        override fun elapsedTimeMs(): Long = 500L
    }
}
