package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistWorkTest {
    private val statements = ConcurrentLinkedQueue<String>()
    private val database = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        ElovaireDatabase::class.java,
    ).setQueryCallback(
        RoomDatabase.QueryCallback { sql, _ -> statements.add(sql) },
        Executor { it.run() },
    ).build()
    private val dao = database.userDataDao()

    @After
    fun close() = database.close()

    @Test
    fun smallImportVerifiesBothTablesOnce() = runBlocking {
        val playlists = (1L..7L).map { UserPlaylistEntity(it, "Playlist $it", false) }
        dao.insertPlaylistsWithEntries(playlists, listOf(UserPlaylistEntryEntity(1L, 10L, 0)))
        assertEquals(2, statements.count { it.startsWith("SELECT * FROM user_playlist") })
        assertEquals(playlists, dao.playlists())
    }

    @Test
    fun removalReadsSurvivorsInBatches() = runBlocking {
        val playlists = (1L..501L).map { UserPlaylistEntity(it, "Playlist $it", false) }
        dao.insertPlaylistsWithEntries(playlists, playlists.flatMap { playlist ->
            listOf(10L, 20L, 10L, 20L).mapIndexed { index, id ->
                UserPlaylistEntryEntity(playlist.playlistId, id, index)
            }
        })
        statements.clear()
        dao.removeSongReferences(setOf(10L))
        assertEquals(2, statements.count { it.startsWith("SELECT") && it.contains("WHERE playlistId") })
        val expected = playlists.flatMap { playlist ->
            List(2) { position -> UserPlaylistEntryEntity(playlist.playlistId, 20L, position) }
        }
        assertEquals(expected, dao.playlistEntries())
    }

    @Test
    fun tailRemovalDoesNotReinsertThePrefix() = runBlocking {
        dao.insertPlaylistAndVerify(UserPlaylistEntity(1L, "Test", false))
        dao.replacePlaylistEntriesAndVerify(1L, listOf(2L, 2L, 3L))
        statements.clear()
        dao.removeSongReferences(setOf(3L))
        assertEquals(0, statements.count { it.startsWith("INSERT") && it.contains("user_playlist_entries") })
        assertEquals(listOf(2L, 2L), dao.songIdsForPlaylist(1L))
    }

    @Test
    fun relocationDoesNotDeleteAndRecreatePlaylists() = runBlocking {
        dao.insertPlaylistAndVerify(UserPlaylistEntity(1L, "Test", false))
        dao.replacePlaylistEntriesAndVerify(1L, listOf(2L, 3L, 2L, 4L))
        statements.clear()
        dao.relocateSongReferences(mapOf(2L to 3L, 3L to 5L))
        assertEquals(0, statements.count { it.startsWith("DELETE FROM user_playlist_entries") })
        assertEquals(listOf(5L, 5L, 5L, 4L), dao.songIdsForPlaylist(1L))
    }

    @Test
    fun relocationMergesCountsAcrossChunksWithoutClearingUnrelatedHistory() = runBlocking {
        dao.insertSongPlayCounts(
            listOf(
                SongPlayCountEntity(1L, 9),
                SongPlayCountEntity(501L, 5),
                SongPlayCountEntity(800L, 3),
                SongPlayCountEntity(900L, 7),
            ),
        )
        statements.clear()
        val moves = (1L..501L).associateWith { 800L }
        dao.relocateSongReferences(moves)
        dao.relocateAudiobookProgress(moves)
        assertEquals(0, statements.count { it == "DELETE FROM song_play_counts" })
        assertEquals(1, statements.count { it.contains("FROM audiobook_progress") })
        assertEquals(
            listOf(SongPlayCountEntity(800L, 9), SongPlayCountEntity(900L, 7)),
            dao.songPlayCounts(),
        )
    }
}
