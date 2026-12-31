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
    fun sparseRepairsKeepRepeatedSongsAndNormalizeNegativePositions() = runBlocking {
        dao.insertPlaylists(listOf(UserPlaylistEntity(1, "A", false), UserPlaylistEntity(2, "B", false)))
        dao.replacePlaylistEntries(1, listOf(7L, 7L))
        dao.insertPlaylistEntries(listOf(UserPlaylistEntryEntity(2, 8, -1), UserPlaylistEntryEntity(2, 8, 3)))
        dao.insertFavorites(listOf(FavoriteSongEntity(1, -2), FavoriteSongEntity(2, 0), FavoriteSongEntity(3, 5)))
        dao.repairDeterministicUserData(UserDataRepairPlan(normalizePlaylistPositions = true, normalizeFavoritePositions = true))
        assertEquals(listOf(7L, 7L), dao.songIdsForPlaylist(1))
        assertEquals(List(2) { UserPlaylistEntryEntity(2, 8, it) }, dao.playlistEntries(2))
        assertEquals(List(3) { FavoriteSongEntity(it + 1L, it) }, dao.favorites())
    }

    @Test
    fun independentMovesPreserveFavoriteOrderAndAllBookOffsets() = runBlocking {
        dao.insertFavorites(List(3) { FavoriteSongEntity(it + 1L, it) })
        val rows = List(3) { AudiobookProgressEntity("b$it", if (it == 2) 3L else 1L, it * 100L, false, 1, null, null) }
        dao.upsertAudiobookProgressRows(rows)
        dao.relocateAudiobookProgress(mapOf(1L to 9L))
        assertEquals(rows.map { if (it.songId == 1L) it.copy(songId = 9) else it }, dao.audiobookProgressRows())
        dao.relocateSongReferences(mapOf(1L to 9L, 3L to 8L))
        assertEquals(listOf(9L, 2L, 8L), dao.favorites().map { it.songId })
    }

    @Test
    fun verifiedEditsPreserveRepeatsAndOnlyRewriteTheChangedRange() = runBlocking {
        dao.insertPlaylist(UserPlaylistEntity(1L, "Edits", false))
        dao.replacePlaylistEntries(1L, listOf(2L, 3L, 2L, 4L))
        statements.clear()
        dao.replacePlaylistEntriesAndVerify(1L, listOf(2L, 3L, 2L, 4L, 5L))
        assertEquals(0, statements.count { it.startsWith("DELETE FROM user_playlist_entries") })
        dao.replacePlaylistEntriesAndVerify(1L, listOf(2L, 9L, 2L, 4L, 5L))
        assertEquals(listOf(2L, 9L, 2L, 4L, 5L), dao.songIdsForPlaylist(1L))
        dao.replacePlaylistEntriesAndVerify(1L, emptyList())
        assertEquals(emptyList<Long>(), dao.songIdsForPlaylist(1L))
    }

    @Test
    fun favoriteMovesHandleConflictsGapsAndRepeatedDestinations() = runBlocking {
        dao.insertFavorites(listOf(10L, 20L, 30L, 40L).mapIndexed { index, id -> FavoriteSongEntity(id, index) })
        statements.clear()
        dao.relocateSongReferences(mapOf(20L to 50L))
        assertEquals(0, statements.count { it == "DELETE FROM favorite_songs" })
        assertEquals(FavoriteSongEntity(50L, 1), dao.favorites()[1])
        dao.relocateSongReferences(mapOf(10L to 30L))
        assertEquals(listOf(30L, 50L, 40L), dao.favorites().map { it.songId })
        dao.deleteFavorites(setOf(50L))
        dao.relocateSongReferences(mapOf(40L to 60L))
        assertEquals(listOf(FavoriteSongEntity(30L, 0), FavoriteSongEntity(60L, 1)), dao.favorites())
        dao.relocateSongReferences(mapOf(30L to 70L, 60L to 70L))
        assertEquals(listOf(FavoriteSongEntity(70L, 0)), dao.favorites())
    }

    @Test
    fun countRepairKeepsUnrelatedHistoryRows() = runBlocking {
        dao.insertSongPlayCounts(listOf(SongPlayCountEntity(1, -3), SongPlayCountEntity(2, Int.MAX_VALUE)))
        dao.insertAlbumPlayCounts(listOf(AlbumPlayCountEntity(1, 123), AlbumPlayCountEntity(2, -1)))
        statements.clear()
        dao.repairDeterministicUserData(UserDataRepairPlan(normalizeSongPlayCounts = true, normalizeAlbumPlayCounts = true))
        assertEquals(listOf(0, Int.MAX_VALUE), dao.songPlayCounts().map { it.playCount })
        assertEquals(listOf(123, 0), dao.albumPlayCounts().map { it.playCount })
        assertEquals(0, statements.count { it.startsWith("DELETE") && it.contains("play_counts") })
    }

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
