package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationJournal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UserDataDaoTest {
    private lateinit var database: ElovaireDatabase
    private lateinit var dao: UserDataDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ElovaireDatabase::class.java,
        ).build()
        dao = database.userDataDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun concurrentPlayCountIncrementsAreAtomic() = runBlocking {
        List(40) { async(Dispatchers.IO) { dao.incrementSongPlayCount(7L) } }.awaitAll()

        assertEquals(40, dao.songPlayCounts().single().playCount)
    }

    @Test
    fun removingSongsPreservesPlaylistAndFavoriteOrdering() = runBlocking {
        dao.insertPlaylist(UserPlaylistEntity(1L, "Test", false))
        dao.replacePlaylistEntries(1L, listOf(10L, 20L, 30L))
        dao.insertFavorites(listOf(10L, 20L, 30L).mapIndexed { position, songId -> FavoriteSongEntity(songId, position) })

        dao.removeSongReferences(setOf(20L))

        assertEquals(
            listOf(10L to 0, 30L to 1),
            dao.playlistEntries().map { it.songId to it.position },
        )
        assertEquals(
            listOf(10L to 0, 30L to 2),
            dao.favorites().map { it.songId to it.position },
        )
    }

    @Test
    fun playlistBatchImportRollsBackWhenAnyPlaylistInsertFails() = runBlocking {
        val batch = listOf(
            UserPlaylistEntity(1L, "First", false),
            UserPlaylistEntity(1L, "Duplicate", false),
        )

        var failed = false
        try {
            dao.insertPlaylistsWithEntries(batch, emptyList())
        } catch (_: RuntimeException) {
            failed = true
        }

        assertTrue(failed)
        assertTrue(dao.playlists().isEmpty())
    }

    @Test
    fun playlistBatchImportVerifiesUnorderedEntriesAndEmptyPlaylists() = runBlocking {
        val playlists = listOf(
            UserPlaylistEntity(1L, "First", false),
            UserPlaylistEntity(2L, "Second", false),
            UserPlaylistEntity(3L, "Empty", false),
        )
        val entries = listOf(
            UserPlaylistEntryEntity(2L, 20L, 1),
            UserPlaylistEntryEntity(1L, 10L, 0),
            UserPlaylistEntryEntity(2L, 21L, 0),
        )

        dao.insertPlaylistsWithEntries(playlists, entries)

        assertEquals(listOf(21L, 20L), dao.songIdsForPlaylist(2L))
        assertEquals(listOf(10L), dao.songIdsForPlaylist(1L))
        assertTrue(dao.playlistEntries(3L).isEmpty())
    }

    @Test
    fun largePlaylistImportPreservesEntryOrderAndEmptyPlaylists() = runBlocking {
        val playlists = (1L..12L).map { UserPlaylistEntity(it, "Playlist $it", false) }
        val entries = (1L..11L).flatMap { id ->
            listOf(UserPlaylistEntryEntity(id, id * 100 + 2, 1), UserPlaylistEntryEntity(id, id * 100 + 1, 0))
        }.reversed()
        dao.insertPlaylistsWithEntries(playlists, entries)
        playlists.dropLast(1).forEach { playlist ->
            assertEquals(listOf(playlist.playlistId * 100 + 1, playlist.playlistId * 100 + 2), dao.songIdsForPlaylist(playlist.playlistId))
        }
        assertTrue(dao.playlistEntries(12L).isEmpty())
    }

    @Test
    fun criticalPlaylistLookupUsesOrderingIndex() = runBlocking {
        dao.insertPlaylist(UserPlaylistEntity(1L, "Test", false))
        dao.replacePlaylistEntries(1L, listOf(10L, 20L, 30L))

        val details = database.query(
            SimpleSQLiteQuery(
                "EXPLAIN QUERY PLAN SELECT songId FROM user_playlist_entries " +
                    "WHERE playlistId = 1 ORDER BY position",
            ),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(3))
            }
        }

        assertTrue(details.joinToString(), details.any { it.contains("USING", ignoreCase = true) && it.contains("INDEX", ignoreCase = true) })
        assertTrue(details.joinToString(), details.none { it.contains("USE TEMP B-TREE", ignoreCase = true) })
    }

    @Test
    fun maintenanceForeignKeyCheckDetectsPersistedViolation() = runBlocking {
        val writableDatabase = database.openHelper.writableDatabase
        writableDatabase.execSQL("PRAGMA foreign_keys = OFF")
        writableDatabase.execSQL(
            "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(99, 10, 0)",
        )
        writableDatabase.execSQL("PRAGMA foreign_keys = ON")

        assertEquals(1, database.persistenceMaintenanceDao().foreignKeyViolationCount())
        assertEquals(1, database.persistenceMaintenanceDao().invalidPlaylistEntryCount())
    }

    @Test
    fun validationCountsOnlyMismatchedRanksWithinEachCollection() = runBlocking {
        val maintenance = database.persistenceMaintenanceDao()
        assertEquals(0, maintenance.invalidPlaylistEntryCount())
        assertEquals(0, maintenance.invalidFavoritePositionCount())
        dao.insertPlaylists((1L..3L).map { UserPlaylistEntity(it, "Tracks", false) })
        val positions = listOf(-1, 1, 2, 4)
        dao.insertPlaylistEntries(positions.map { UserPlaylistEntryEntity(1, 42, it) } +
            listOf(UserPlaylistEntryEntity(2, 10, 0), UserPlaylistEntryEntity(3, 10, 2)))
        dao.insertFavorites(positions.mapIndexed { index, pos -> FavoriteSongEntity(index + 1L, pos) })
        assertEquals(3, maintenance.invalidPlaylistEntryCount())
        assertEquals(2, maintenance.invalidFavoritePositionCount())
        dao.replacePlaylistEntriesAndVerify(1, List(4) { 42L })
        assertEquals(listOf(0, 1, 2, 3), dao.playlistEntries(1).map { it.position })
    }

    @Test
    fun maintenanceDetectsOrderingGapsEvenWhenPositionsAreWithinBounds() = runBlocking {
        dao.insertPlaylist(UserPlaylistEntity(1L, "Gapped", false))
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(1, 10, 0), (1, 20, 2)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO favorite_songs(songId, position) VALUES(10, 0), (20, 2)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO recent_playback(kind, itemId, position) VALUES('song', 10, 0), ('song', 20, 2)",
        )

        val maintenance = database.persistenceMaintenanceDao()
        assertEquals(1, maintenance.invalidPlaylistEntryCount())
        assertEquals(1, maintenance.invalidFavoritePositionCount())
        assertEquals(1, maintenance.invalidRecentPositionCount())
    }

    @Test
    fun deterministicRepairNormalizesOrderingAndCountersInOneTransaction() = runBlocking {
        dao.insertPlaylist(UserPlaylistEntity(1L, "Repair", false))
        dao.insertPlaylist(UserPlaylistEntity(2L, "Also repair", false))
        dao.insertPlaylist(UserPlaylistEntity(3L, "Empty", false))
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(1, 10, -1), (1, 20, 7)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(2, 30, 8), (2, 40, -2)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO favorite_songs(songId, position) VALUES(10, -3), (20, 8)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO recent_playback(kind, itemId, position) VALUES('song', 10, -2), ('song', 20, 9)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO song_play_counts(songId, playCount) VALUES(10, -4)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO album_play_counts(albumId, playCount) VALUES(1, -5)",
        )

        dao.repairDeterministicUserData(
            UserDataRepairer.plan(
                invalidPlaylistEntries = true,
                invalidFavorites = true,
                invalidRecentPlayback = true,
                invalidSongPlayCounts = true,
                invalidAlbumPlayCounts = true,
            ),
        )

        assertEquals(listOf(10L to 0, 20L to 1), dao.playlistEntries(1L).map { it.songId to it.position })
        assertEquals(listOf(40L to 0, 30L to 1), dao.playlistEntries(2L).map { it.songId to it.position })
        assertTrue(dao.playlistEntries(3L).isEmpty())
        assertEquals(listOf(10L to 0, 20L to 1), dao.favorites().map { it.songId to it.position })
        assertEquals(listOf(10L to 0, 20L to 1), dao.recentPlayback().map { it.itemId to it.position })
        assertEquals(0, dao.songPlayCounts().single().playCount)
        assertEquals(0, dao.albumPlayCounts().single().playCount)
    }

    @Test
    fun maintenanceRepairsDeterministicUserDriftBeforeReportingHealth() = runBlocking {
        dao.insertPlaylist(UserPlaylistEntity(1L, "Repair", false))
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(1, 10, -1), (1, 20, 7)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO favorite_songs(songId, position) VALUES(10, -3), (20, 8)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO recent_playback(kind, itemId, position) VALUES('song', 10, -2), ('song', 20, 9)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO song_play_counts(songId, playCount) VALUES(10, -4)",
        )
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO album_play_counts(albumId, playCount) VALUES(1, -5)",
        )

        val journal = MediaMutationJournal(
            dao = database.mediaMutationDao(),
            clock = object : AppClock {
                override fun wallTimeMs() = 1_000_000L
                override fun elapsedTimeMs() = 2_000_000L
            },
            operationIdGenerator = { "maintenance-test" },
            backendEventSink = NoOpBackendEventSink,
        )
        try {
            val health = PersistenceMaintenance(
                dao = database.persistenceMaintenanceDao(),
                mutationJournal = journal,
                userDataDao = dao,
            ).checkAndPrune()

            assertEquals(PersistenceHealthStatus.Healthy, health.status)
            assertTrue(health.userDataConsistent)
            assertEquals(listOf(10L to 0, 20L to 1), dao.playlistEntries().map { it.songId to it.position })
            assertEquals(listOf(10L to 0, 20L to 1), dao.favorites().map { it.songId to it.position })
            assertEquals(listOf(10L to 0, 20L to 1), dao.recentPlayback().map { it.itemId to it.position })
            assertEquals(0, dao.songPlayCounts().single().playCount)
            assertEquals(0, dao.albumPlayCounts().single().playCount)
        } finally {
            journal.close()
        }
    }
}
