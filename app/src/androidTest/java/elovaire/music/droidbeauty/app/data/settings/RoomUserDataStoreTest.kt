package elovaire.music.droidbeauty.app.data.settings

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.library.db.UserPlaylistEntity
import elovaire.music.droidbeauty.app.data.library.db.UserDataDao

import elovaire.music.droidbeauty.app.data.library.db.UserSmartPlaylistEntity
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.FavoriteSongEntity
import elovaire.music.droidbeauty.app.data.library.db.PlaybackCollectionStateEntity
import elovaire.music.droidbeauty.app.data.library.db.RecentPlaybackEntity
import elovaire.music.droidbeauty.app.data.library.db.SongPlayCountEntity
import elovaire.music.droidbeauty.app.data.library.db.UserPlaylistEntryEntity
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgress
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgressRepository
import elovaire.music.droidbeauty.app.data.playlists.serializePlaylists
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistRule
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.quality.SharedPreferencesSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.junit.runner.RunWith

abstract class RoomUserDataFixture {
    protected val databaseName = "playlist_reliability_test.db"
    protected val context = InstrumentationRegistry.getInstrumentation().targetContext
    protected val preferences = context.getSharedPreferences(PreferenceStorage.PREFERENCE_FILE_NAME, 0)
    internal lateinit var database: ElovaireDatabase

    @get:Rule
    val storage = TestRule { test, _ ->
        object : Statement() {
            override fun evaluate() {
                val originalPreferences = SharedPreferencesSnapshot.capture(preferences)
                try {
                    assertTrue(preferences.edit().clear().commit())
                    context.deleteDatabase(databaseName)
                    database = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
                    try {
                        test.evaluate()
                    } finally {
                        database.close()
                        context.deleteDatabase(databaseName)
                    }
                } finally {
                    originalPreferences.restore(preferences)
                }
            }
        }
    }

    protected object FixedClock : AppClock {
        override fun wallTimeMs(): Long = 1_000L
        override fun elapsedTimeMs(): Long = 500L
    }
}

@RunWith(AndroidJUnit4::class)
class RoomUserDataStoreTest : RoomUserDataFixture() {
    @Test
    fun queuedPlaylistOperationsUseSubmittedTrackListsAndRelocations() = runBlocking {
        val dao = database.userDataDao()
        dao.insertPlaylist(UserPlaylistEntity(1L, "Add", false))
        dao.insertPlaylist(UserPlaylistEntity(2L, "Replace", false))
        val gate = CompletableDeferred<Unit>()
        val delayed = object : UserDataDao by dao {
            override suspend fun playlistEntries(): List<UserPlaylistEntryEntity> {
                gate.await()
                return dao.playlistEntries()
            }
        }
        val store = RoomUserDataStore(context, delayed, FixedClock, database = database)
        try {
            val tracks = mutableListOf(11L, 12L, 11L)
            val incoming = mutableListOf(Playlist(9L, "Import", tracks))
            val moves = mutableMapOf(12L to -42L)
            val add = store.addSongsToPlaylist(1L, tracks)
            val edit = store.updatePlaylistSongIds(2L, tracks)
            val insert = store.importPlaylists(incoming)
            val relocate = store.relocateSongReferences("queued-move", moves)
            tracks[0] = 900L
            incoming.clear()
            moves[12L] = 900L
            gate.complete(Unit)
            for (write in listOf(add, edit, insert, relocate)) {
                assertTrue(write.await() is PlaylistMutationResult.Success)
            }
            assertEquals(listOf(11L, -42L), dao.songIdsForPlaylist(1L))
            assertEquals(listOf(11L, -42L, 11L), dao.songIdsForPlaylist(2L))
            val imported = store.playlists.value.single { it.name == "Import" }
            assertEquals(listOf(11L, -42L, 11L), imported.songIds)
            assertEquals(imported.songIds, dao.songIdsForPlaylist(imported.id))
        } finally {
            gate.complete(Unit)
            store.release().await()
        }
    }

    @Test
    fun queuedPortableRestoreOwnsItsInputBuffer() = runBlocking {
        val dao = database.userDataDao()
        val gate = CompletableDeferred<Unit>()
        val delayed = object : UserDataDao by dao {
            override suspend fun playlistEntries(): List<UserPlaylistEntryEntity> {
                gate.await()
                return dao.playlistEntries()
            }
        }
        val store = RoomUserDataStore(context, delayed, FixedClock, database = database)
        try {
            val original = UserDataSnapshot(playlists = listOf(Playlist(12L, "Saved")))
            val bytes = encodePortableUserData(original, emptyList(), 100, "test")
            val restore = store.restorePortableUserData(bytes, emptyList())
            bytes.fill(0)
            gate.complete(Unit)
            assertTrue(restore.await() is PlaylistMutationResult.Success)
            assertEquals(original.playlists, store.playlists.value)
        } finally {
            gate.complete(Unit)
            store.release().await()
        }
    }

    @Test
    fun rolledBackWritesNeverReachIndividualCollectors() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        val seen = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val observers = listOf(
            launch(Dispatchers.Unconfined) { store.playlists.collect { if (it.isNotEmpty()) seen.add("ordinary") } },
            launch(Dispatchers.Unconfined) {
                store.smartPlaylists.collect { if (it.any { list -> !list.isBuiltIn }) seen.add("smart") }
            },
            launch(Dispatchers.Unconfined) { store.favoriteSongIds.collect { if (it.isNotEmpty()) seen.add("favorite") } },
        )
        try {
            withTimeout(10_000) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
            val db = database.openHelper.writableDatabase
            db.execSQL("CREATE TRIGGER reject_revision BEFORE INSERT ON user_data_revision " +
                "BEGIN SELECT RAISE(ABORT, 'rollback'); END")
            assertTrue(store.createPlaylist("Test").await() is PlaylistMutationResult.Failure)
            assertTrue(store.createSmartPlaylist("Dynamic").await() is PlaylistMutationResult.Failure)
            assertTrue(store.toggleFavoriteSong(-1L).await() is PlaylistMutationResult.Failure)
            assertEquals(emptyList<String>(), seen.toList())
            db.execSQL("DROP TRIGGER reject_revision")
            assertTrue(store.createPlaylist("Test").await() is PlaylistMutationResult.Success)
            assertTrue(store.createSmartPlaylist("Dynamic").await() is PlaylistMutationResult.Success)
            assertTrue(store.toggleFavoriteSong(-1L).await() is PlaylistMutationResult.Success)
            assertEquals(listOf("ordinary", "smart", "favorite"), seen.toList())
        } finally {
            observers.forEach { it.cancel() }
            store.release().await()
        }
    }

    @Test
    fun redundantSmartSavesAndRepeatedCleanupKeepTheCommittedRevision() = runBlocking {
        val dao = database.userDataDao()
        val store = RoomUserDataStore(context, dao, FixedClock, database = database)
        try {
            assertTrue(store.createSmartPlaylist("Dynamic").await() is PlaylistMutationResult.Success)
            val smart = store.userDataSnapshot.value.smartPlaylists.single()
            assertTrue(store.toggleFavoriteSong(-2L).await() is PlaylistMutationResult.Success)
            assertEquals(PlaylistMutationResult.Success(changed = true), store.removeSongReferences(setOf(-2L)).await())
            val revision = dao.userDataRevision()
            assertEquals(PlaylistMutationResult.Success(changed = false), store.removeSongReferences(setOf(-2L)).await())
            assertEquals(PlaylistMutationResult.Success(smart.id, changed = false),
                store.updateSmartPlaylist(smart.copy(name = " Dynamic ", updatedAtMs = 99L)).await())
            assertEquals(revision, dao.userDataRevision())
            assertTrue(store.favoriteSongIds.value.isEmpty())
            assertTrue(store.updateSmartPlaylist(smart.copy(name = "Edited")).await() is PlaylistMutationResult.Success)
            assertEquals("Edited", store.userDataSnapshot.value.smartPlaylists.single().name)
        } finally {
            store.release().await()
        }
    }

    @Test
    fun restoredMaximumIdDoesNotBlockNewPlaylistsOrReuseOccupiedIds() = runBlocking {
        val dao = database.userDataDao()
        val store = RoomUserDataStore(context, dao, FixedClock, database = database)
        try {
            withTimeout(10_000) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
            val saved = UserDataSnapshot(playlists = listOf(
                Playlist(Long.MAX_VALUE, "Maximum"), Playlist(1L, "First"), Playlist(3L, "Third"),
            ))
            val bytes = encodePortableUserData(saved, emptyList(), 100, "test")
            assertTrue(store.restorePortableUserData(bytes, emptyList()).await() is PlaylistMutationResult.Success)
            assertTrue(store.createPlaylist("New").await() is PlaylistMutationResult.Success)
            assertTrue(store.createSmartPlaylist("Dynamic").await() is PlaylistMutationResult.Success)
            assertTrue(store.importPlaylists(listOf(Playlist(9, "A"), Playlist(10, "B"))).await() is PlaylistMutationResult.Success)
            val snapshot = store.userDataSnapshot.value
            val ids = snapshot.playlists.map { it.id } + snapshot.smartPlaylists.map { it.id }
            assertEquals(7, ids.toSet().size)
            assertTrue(ids.all { it > 0 })
            assertTrue(snapshot.playlists.containsAll(saved.playlists))
        } finally {
            store.release().await()
        }
    }

    @Test
    fun portableRestorePublishesOnlyCommittedRevisions() = runBlocking {
        val dao = database.userDataDao()
        val store = RoomUserDataStore(context, dao, FixedClock, database = database)
        val observed = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val observer = launch(Dispatchers.Unconfined) {
            store.revisionedUserDataSnapshot.collect { state ->
                if (state.snapshot.playlists.isNotEmpty()) observed.add(state.revision)
            }
        }
        try {
            withTimeout(10_000L) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
            val original = UserDataSnapshot(playlists = listOf(Playlist(12, "Restore")))
            val bytes = encodePortableUserData(original, emptyList(), 100, "test")
            val db = database.openHelper.writableDatabase
            db.execSQL("CREATE TRIGGER reject_restore BEFORE INSERT ON user_data_revision " +
                "BEGIN SELECT RAISE(ABORT, 'rollback'); END")
            assertTrue(store.restorePortableUserData(bytes, emptyList()).await() is PlaylistMutationResult.Failure)
            assertTrue(dao.playlists().isEmpty())
            assertTrue(observed.isEmpty())
            db.execSQL("DROP TRIGGER reject_restore")
            assertTrue(store.restorePortableUserData(bytes, emptyList()).await() is PlaylistMutationResult.Success)
            assertEquals(listOf(dao.userDataRevision()), observed.toList())
            assertEquals(original.playlists, store.playlists.value)
        } finally {
            observer.cancel()
            store.release().await()
        }
    }

    @Test
    fun failedInitialReadRestoresAllOrderedReferencesAndSurvivesReopening() = runBlocking {
        val playlist = Playlist(37L, "Repeated", listOf(11L, 9L, 11L, 404L))
        assertTrue(preferences.edit().putString("playlists", serializePlaylists(listOf(playlist))).commit())
        suspend fun readAndClose(store: RoomUserDataStore): UserDataSnapshot = try {
            withTimeout(10_000) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
            store.userDataSnapshot.value
        } finally {
            store.release().await()
        }
        val dao = database.userDataDao()
        val migrated = readAndClose(RoomUserDataStore(context, dao, FixedClock))
        assertEquals(listOf(playlist), migrated.playlists)
        val expected = migrated.copy(
            favoriteSongIds = listOf(9L, 11L),
            songPlayCounts = mapOf(11L to 3, 9L to 3),
            albumPlayCounts = mapOf(5L to 6),
            recentSongIds = listOf(11L, 9L),
            recentAlbumIds = listOf(5L),
            lastPlayedCollectionKind = PlaybackCollectionKind.Playlist,
            lastPlayedCollectionId = playlist.id,
        )
        val file = context.filesDir.resolve("recovery-${java.util.UUID.randomUUID()}.json")
        try {
            val recovery = UserDataRecoverySnapshot(context, FixedClock, file.name)
            recovery.write(expected)
            var failRead = true
            val interrupted = object : UserDataDao by dao {
                override suspend fun playlistEntries(): List<UserPlaylistEntryEntity> {
                    if (failRead) {
                        failRead = false
                        throw android.database.SQLException("Interrupted read")
                    }
                    return dao.playlistEntries()
                }
            }
            val recovered = RoomUserDataStore(context, interrupted, FixedClock, recoverySnapshot = recovery)
            assertEquals(expected, readAndClose(recovered))
            assertEquals(playlist.songIds, dao.songIdsForPlaylist(playlist.id))
            database.close()
            database = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
            assertEquals(expected, readAndClose(RoomUserDataStore(context, database.userDataDao(), FixedClock)))
        } finally {
            file.delete()
        }
    }

    @Test
    fun releaseDrainsMandatoryWritesAndRejectsLaterCreates() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        val results = List(512) { index -> store.createPlaylist("Playlist $index").await() }
        val ids = results.map { (it as PlaylistMutationResult.Success).playlistId ?: error("missing playlist id") }
        val drained = CompletableDeferred<Unit>()

        store.release { drained.complete(Unit) }
        withTimeout(10_000L) { drained.await() }

        assertTrue(results.all { it is PlaylistMutationResult.Success })
        assertEquals(ids, database.userDataDao().playlists().map { it.playlistId })
        assertTrue(store.createPlaylist("After release").await() is PlaylistMutationResult.Failure)
        assertEquals(512, database.userDataDao().playlists().size)
    }

    @Test
    fun startupRepairPublishesTheRepairedDurableSnapshotBeforeReady() = runBlocking {
        database.userDataDao().insertPlaylist(UserPlaylistEntity(41L, "Repair", false))
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(41, 10, -1), (41, 20, 7)",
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

        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        withTimeout(10_000L) {
            store.userDataReadiness.first { it == UserDataReadiness.Ready }
        }

        assertEquals(listOf(10L to 0, 20L to 1), database.userDataDao().playlistEntries().map { it.songId to it.position })
        assertEquals(listOf(10L to 0, 20L to 1), database.userDataDao().favorites().map { it.songId to it.position })
        assertEquals(listOf(10L to 0, 20L to 1), database.userDataDao().recentPlayback().map { it.itemId to it.position })
        assertEquals(0, database.userDataDao().songPlayCounts().single().playCount)
        assertEquals(0, database.userDataDao().albumPlayCounts().single().playCount)
        assertEquals(listOf(10L, 20L), store.playlists.value.single().songIds)
        assertEquals(listOf(10L, 20L), store.favoriteSongIds.value)
        assertEquals(listOf(10L, 20L), store.recentSongIds.value)
        assertEquals(mapOf(10L to 0), store.songPlayCounts.value)
        assertEquals(mapOf(1L to 0), store.albumPlayCounts.value)

        store.release()
        Unit
    }

    @Test
    fun queuedDeleteAndSmartRulesKeepTheirSubmittedValues() = runBlocking {
        val dao = database.userDataDao()
        dao.insertPlaylist(UserPlaylistEntity(1L, "Delete", false))
        dao.insertPlaylist(UserPlaylistEntity(2L, "Keep", false))
        val gate = CompletableDeferred<Unit>()
        val delayed = object : UserDataDao by dao {
            override suspend fun playlistEntries(): List<UserPlaylistEntryEntity> {
                gate.await()
                return dao.playlistEntries()
            }
        }
        val store = RoomUserDataStore(context, delayed, FixedClock)
        try {
            val selection = mutableSetOf(1L)
            val delete = store.deletePlaylists(selection)
            selection.clear()
            selection.add(2L)
            val rules = mutableListOf(SmartPlaylistRule.TitleContains("Original"))
            val draft = SmartPlaylist(10L, "Smart", rules = rules, createdAtMs = 1, updatedAtMs = 1)
            val create = store.createSmartPlaylist(draft)
            rules.clear()
            gate.complete(Unit)
            assertTrue(delete.await() is PlaylistMutationResult.Success)
            assertTrue(create.await() is PlaylistMutationResult.Success)
            assertEquals("Keep", dao.playlists().single().name)
            assertEquals(listOf(SmartPlaylistRule.TitleContains("Original")),
                store.userDataSnapshot.value.smartPlaylists.single().rules)
        } finally {
            gate.complete(Unit)
            store.release().await()
        }
    }

    @Test
    fun oversizedPlaylistEditsLeaveTheOriginalRowsIntact() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        try {
            val name = "x".repeat(4097)
            val ids = (1L..100_001L).toList()
            val invalid = PlaylistMutationResult.InvalidInput
            assertEquals(invalid, store.createPlaylist(name).await())
            val created = store.createPlaylist("Safe").await() as PlaylistMutationResult.Success
            val id = requireNotNull(created.playlistId)
            assertEquals(invalid, store.renamePlaylist(id, name).await())
            assertEquals(invalid, store.addSongsToPlaylist(id, ids).await())
            assertEquals(invalid, store.updatePlaylistSongIds(id, ids).await())
            assertEquals(invalid, store.importPlaylists(listOf(Playlist(2, "Valid"), Playlist(3, name))).await())
            assertEquals("Safe", database.userDataDao().playlists().single().name)
            assertTrue(database.userDataDao().playlistEntries(id).isEmpty())
        } finally {
            store.release().await()
        }
    }

    @Test
    fun unreadableSmartDefinitionsCannotReplaceSavedRows() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        try {
            assertEquals(PlaylistMutationResult.InvalidInput, store.createSmartPlaylist("x".repeat(513)).await())
            val created = store.createSmartPlaylist("Saved").await() as PlaylistMutationResult.Success
            val row = database.userDataDao().smartPlaylists().single()
            val draft = elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistDefaults
                .newUserPlaylist(requireNotNull(created.playlistId), 1L).copy(limit = 100_001)
            assertEquals(PlaylistMutationResult.InvalidInput, store.updateSmartPlaylist(draft).await())
            assertEquals(row, database.userDataDao().smartPlaylists().single())
        } finally {
            val drained = CompletableDeferred<Unit>()
            store.release { drained.complete(Unit) }
            withTimeout(10_000L) { drained.await() }
        }
    }

    @Test
    fun acknowledgedEditsReadBackExactlyAndStoreContinuesAfterFailure() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        val created = store.createPlaylist("Interaction Test").await() as PlaylistMutationResult.Success
        val playlistId = created.playlistId ?: error("missing playlist id")
        val expectedOrder = List(500) { index -> index.toLong() + 1L }

        assertTrue(store.updatePlaylistSongIds(playlistId, expectedOrder + expectedOrder.take(20)).await() is PlaylistMutationResult.Success)
        assertEquals(expectedOrder + expectedOrder.take(20), database.userDataDao().playlistEntries(playlistId).map { it.songId })
        assertEquals((0 until expectedOrder.size + 20).toList(), database.userDataDao().playlistEntries(playlistId).map { it.position })

        assertTrue(store.updatePlaylistSongIds(999_999L, listOf(1L)).await() is PlaylistMutationResult.NotFound)
        assertTrue(store.renamePlaylist(playlistId, "  Interaction   Test  ").await() is PlaylistMutationResult.Success)
        assertEquals("Interaction Test", database.userDataDao().playlist(playlistId)?.name)

        val drained = CompletableDeferred<Unit>()
        store.release { drained.complete(Unit) }
        withTimeout(10_000L) { drained.await() }

        database.close()
        database = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
        assertEquals(expectedOrder + expectedOrder.take(20), database.userDataDao().playlistEntries(playlistId).map { it.songId })
        assertEquals("Interaction Test", database.userDataDao().playlist(playlistId)?.name)
    }

    @Test
    fun audiobookProgressIsCoalescedDrainedAndRelocatedWithUserReferences() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        withTimeout(10_000L) {
            store.userDataReadiness.first { it == UserDataReadiness.Ready }
        }
        val repository = store as AudiobookProgressRepository
        assertEquals(null, repository.load("book-key"))
        repository.save(
            "book-key",
            AudiobookProgress(songId = 11L, positionMs = 120_000L, completed = false, updatedAtMs = 10L),
        )
        repository.save(
            "book-key",
            AudiobookProgress(songId = 11L, positionMs = 0L, completed = false, updatedAtMs = 20L),
            force = true,
        )

        assertTrue(store.relocateSongReferences("audiobook-relocation", mapOf(11L to 22L)).await() is PlaylistMutationResult.Success)
        assertEquals(22L, repository.load("book-key")?.songId)
        assertEquals(0L, repository.load("book-key")?.positionMs)
        assertEquals(22L, database.userDataDao().audiobookProgressRows().single().songId)
        assertEquals(0L, database.userDataDao().audiobookProgressRows().single().positionMs)

        store.release().await()
    }

    @Test
    fun audiobookProgressPersistsNegativeNetworkSongIds() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        withTimeout(10_000L) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
        val progress = AudiobookProgress(songId = -7L, positionMs = 500L, completed = false, updatedAtMs = 20L)
        store.save("network-book", progress, force = true)
        store.release().await()

        assertEquals(-7L, database.userDataDao().audiobookProgressRows().single().songId)
    }

    @Test
    fun firstCreateWaitsForInitializationBeforeAllocatingAnId() = runBlocking {
        database.userDataDao().insertPlaylist(UserPlaylistEntity(1_000L, "Existing", false))
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)

        val result = store.createPlaylist("Created after initialization").await()

        assertTrue(result is PlaylistMutationResult.Success)
        val createdId = (result as PlaylistMutationResult.Success).playlistId ?: error("missing playlist id")
        assertTrue(createdId > 1_000L)
        assertEquals("Created after initialization", database.userDataDao().playlist(createdId)?.name)
        assertEquals(
            "Created after initialization",
            store.playlists.value.single { it.id == createdId }.name,
        )
        store.release()
        Unit
    }

    @Test
    fun userDataRevisionAdvancesOnlyAfterAnAcceptedMutation() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)

        assertEquals(0L, store.revisionedUserDataSnapshot.value.revision)
        val result = store.createPlaylist("Revisioned").await()

        assertTrue(result is PlaylistMutationResult.Success)
        assertEquals(1L, store.revisionedUserDataSnapshot.value.revision)
        assertEquals(1L, database.userDataDao().userDataRevision())

        val invalid = store.updatePlaylistSongIds(999_999L, listOf(1L)).await()
        assertTrue(invalid is PlaylistMutationResult.NotFound)
        assertEquals(1L, store.revisionedUserDataSnapshot.value.revision)
        assertEquals(1L, database.userDataDao().userDataRevision())
        store.release()
        Unit
    }

    @Test
    fun legacyPlaylistStateMigratesBeforeNewMutationsAndIsClearedAfterCommit() = runBlocking {
        val legacyPlaylist = Playlist(
            id = 37L,
            name = "Legacy Mix",
            songIds = listOf(11L, 9L, 9L),
        )
        val preferences = context.getSharedPreferences(PreferenceStorage.PREFERENCE_FILE_NAME, 0)
        assertTrue(
            preferences.edit()
                .putString("playlists", serializePlaylists(listOf(legacyPlaylist)))
                .commit(),
        )

        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        val created = store.createPlaylist("Created after migration").await()

        assertTrue(created is PlaylistMutationResult.Success)
        assertEquals(
            listOf("Legacy Mix", "Created after migration"),
            database.userDataDao().playlists().map(UserPlaylistEntity::name),
        )
        assertFalse(preferences.contains("playlists"))
        store.release()
        Unit
    }

    @Test
    fun acceptedMutationCompletesWhenTheDatabaseOwnerFails() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        database.close()

        val result = withTimeout(10_000L) { store.createPlaylist("Database is closed").await() }

        assertFalse(result is PlaylistMutationResult.Success)
        store.release()
        Unit
    }

    @Test
    fun negativeFavoriteAndRepeatedRemovalKeepRevisionAndRoomInSync() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        try {
            assertEquals(PlaylistMutationResult.Success(changed = true), store.toggleFavoriteSong(-1L).await())
            assertEquals(listOf(-1L), store.favoriteSongIds.value)
            assertEquals(listOf(-1L), database.userDataDao().favorites().map { it.songId })
            assertTrue(store.toggleFavoriteSong(-1L).await() is PlaylistMutationResult.Success)
            val revision = store.revisionedUserDataSnapshot.value.revision
            assertEquals(PlaylistMutationResult.Success(changed = false), store.setFavoriteSongs(listOf(-1L), false).await())
            assertEquals(revision, store.revisionedUserDataSnapshot.value.revision)
            assertTrue(database.userDataDao().favorites().isEmpty())
        } finally {
            store.release().await()
        }
    }
}

@RunWith(AndroidJUnit4::class)
class RoomUserHistoryTest : RoomUserDataFixture() {
    @Test
    fun rolledBackRelocationCannotRedirectPendingPlaybackHistory() = runBlocking {
        val dao = database.userDataDao()
        lateinit var store: RoomUserDataStore
        val intercepted = object : UserDataDao by dao {
            override suspend fun relocateSongReferences(replacements: Map<Long, Long>) {
                dao.relocateSongReferences(replacements)
                store.recordPlaybackTransition(11L, null)
                store.setRecentPlaybackIds(listOf(11L), emptyList(), null, null)
            }
        }
        store = RoomUserDataStore(context, intercepted, FixedClock, database = database)
        try {
            withTimeout(10_000L) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER reject_move BEFORE INSERT ON user_data_revision " +
                    "WHEN EXISTS(SELECT 1 FROM library_commit_relocations) BEGIN SELECT RAISE(ABORT, 'rollback'); END",
            )
            assertTrue(store.relocateSongReferences("rollback", mapOf(11L to 22L)).await() is PlaylistMutationResult.Failure)
            assertTrue(store.createPlaylist("Barrier").await() is PlaylistMutationResult.Success)
            assertEquals(11L, dao.songPlayCounts().single().songId)
            assertEquals(11L, dao.recentPlayback().single().itemId)
        } finally {
            store.release().await()
        }
    }

    @Test
    fun bulkFavoriteChangesPreserveOrderWithoutRebuildingTheTable() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        val songIds = (1L..1_000L).toList()

        store.setFavoriteSongs(songIds, favorite = true)
        store.createPlaylist("Flush").await()

        assertEquals(songIds, database.userDataDao().favorites().map { it.songId })

        val removed = (401L..600L).toSet()
        store.setFavoriteSongs(removed.toList(), favorite = false)
        store.createPlaylist("Flush removal").await()

        val remaining = songIds.filterNot(removed::contains)
        assertEquals(remaining, database.userDataDao().favorites().map { it.songId })
        assertEquals(0, database.userDataDao().favorites().first().position)
        assertEquals(999, database.userDataDao().favorites().last().position)

        val drained = CompletableDeferred<Unit>()
        store.release { drained.complete(Unit) }
        withTimeout(10_000L) { drained.await() }
    }

    @Test
    fun playbackHistoryBatchPersistsCountsAndLatestRecentState() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        store.recordPlaybackTransition(songId = 7L, albumId = 70L)
        store.recordPlaybackTransition(songId = 7L, albumId = 70L)
        store.setRecentPlaybackIds(
            songIds = listOf(7L),
            albumIds = listOf(70L),
            lastPlayedCollectionKind = PlaybackCollectionKind.Album,
            lastPlayedCollectionId = 70L,
        )

        store.createPlaylist("Flush playback history").await()

        assertEquals(2, database.userDataDao().songPlayCounts().single().playCount)
        assertEquals(2, database.userDataDao().albumPlayCounts().single().playCount)
        assertEquals(listOf(7L), database.userDataDao().recentPlayback().filter { it.kind == "song" }.map { it.itemId })
        assertEquals("Album", database.userDataDao().playbackCollectionState()?.kind)
        store.release()
        Unit
    }

    @Test
    fun playbackHistoryRetriesWhenRevisionWriteRollsBackTransaction() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        withTimeout(10_000L) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_revision BEFORE INSERT ON user_data_revision BEGIN SELECT RAISE(ABORT, 'injected failure'); END",
        )
        store.recordPlaybackTransition(songId = 7L, albumId = 70L)
        store.setRecentPlaybackIds(listOf(7L), listOf(70L), PlaybackCollectionKind.Album, 70L)
        assertTrue(store.createPlaylist("Barrier").await() is PlaylistMutationResult.Failure)
        assertTrue(database.userDataDao().songPlayCounts().isEmpty())
        assertTrue(database.userDataDao().recentPlayback().isEmpty())

        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_revision")
        assertTrue(store.createPlaylist("Retry").await() is PlaylistMutationResult.Success)
        assertEquals(1, database.userDataDao().songPlayCounts().single().playCount)
        assertEquals(1, database.userDataDao().albumPlayCounts().single().playCount)
        assertEquals(listOf(7L), database.userDataDao().recentPlayback().filter { it.kind == "song" }.map { it.itemId })
        val drained = CompletableDeferred<Unit>()
        store.release { drained.complete(Unit) }
        withTimeout(10_000L) { drained.await() }
    }

    private fun search(key: String) = SearchHistoryEntry(key, SearchHistoryKind.Artist, key, "", null)

    @Test
    fun earlySearchMergesWithHistoryLoadedDuringStartup() = runBlocking {
        val dao = database.userDataDao()
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val blocked = object : UserDataDao by dao {
            override suspend fun searchHistory(): List<elovaire.music.droidbeauty.app.data.library.db.SearchHistoryEntity> {
                entered.complete(Unit)
                resume.await()
                return listOf(search("old").toEntity(0))
            }
        }
        val store = RoomUserDataStore(context, blocked, FixedClock)
        try {
            withTimeout(10_000L) { entered.await() }
            store.addSearchHistoryEntry(search("new"))
            resume.complete(Unit)
            store.createPlaylist("Barrier").await()
            assertEquals(listOf("new", "old"), dao.searchHistory().map { it.entryKey })
        } finally {
            resume.complete(Unit)
            store.release().await()
        }
    }

    @Test
    fun rolledBackSearchRetriesWithoutOverwritingNewerEdits() = runBlocking {
        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock, database = database)
        try {
            withTimeout(10_000L) { store.userDataReadiness.first { it == UserDataReadiness.Ready } }
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER reject_search BEFORE INSERT ON user_data_revision BEGIN SELECT RAISE(ABORT, 'rollback'); END",
            )
            store.addSearchHistoryEntry(search("first"))
            assertTrue(store.createPlaylist("Barrier").await() is PlaylistMutationResult.Failure)
            assertTrue(store.searchHistory.value.isEmpty())
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_search")
            store.addSearchHistoryEntry(search("second"))
            store.createPlaylist("Retry").await()
            assertEquals(listOf("second", "first"), database.userDataDao().searchHistory().map { it.entryKey })
        } finally {
            store.release().await()
        }
    }

    @Test
    fun clearDuringSearchWriteWinsEvenIfTheOlderTransactionFails() = runBlocking {
        val writes = ArrayDeque<suspend () -> Boolean>()
        val history = RoomSearchHistoryStore(database.searchHistoryDao()) { _, write -> writes.addLast(write) }
        history.publish(listOf(search("old")))
        history.addSearchHistoryEntry(search("pending"))
        assertTrue(writes.removeFirst()())
        history.clearSearchHistoryEntries()
        history.addSearchHistoryEntry(search("latest"))
        history.finishWrite(committed = false)
        assertTrue(writes.removeFirst()())
        history.finishWrite(committed = true)
        assertEquals(listOf(search("latest")), history.searchHistory.value)
        assertTrue(writes.isEmpty())
    }
}

@RunWith(AndroidJUnit4::class)
class RoomPlaylistBatchTest : RoomUserDataFixture() {
    @Test
    fun provenMediaRelocationPreservesAllSongReferences() = runBlocking {
        database.userDataDao().insertPlaylist(UserPlaylistEntity(41L, "Saved", false))
        database.userDataDao().insertPlaylistEntries(listOf(UserPlaylistEntryEntity(41L, 11L, 0)))
        database.userDataDao().insertFavorites(listOf(FavoriteSongEntity(11L, 0)))
        database.userDataDao().insertSongPlayCounts(listOf(SongPlayCountEntity(11L, 4)))
        database.userDataDao().replaceRecentPlayback(
            entries = listOf(RecentPlaybackEntity("song", 11L, 0)),
            state = PlaybackCollectionStateEntity(kind = null, collectionId = null),
        )

        val store = RoomUserDataStore(context, database.userDataDao(), FixedClock)
        val result = store.relocateSongReferences("test-library-commit", mapOf(11L to 22L)).await()

        assertTrue(result is PlaylistMutationResult.Success)
        assertEquals(listOf(22L), database.userDataDao().playlistEntries(41L).map(UserPlaylistEntryEntity::songId))
        assertEquals(listOf(22L), database.userDataDao().favorites().map(FavoriteSongEntity::songId))
        assertEquals(listOf(22L), database.userDataDao().songPlayCounts().map(SongPlayCountEntity::songId))
        assertEquals(listOf(22L), database.userDataDao().recentPlayback().map(RecentPlaybackEntity::itemId))
        assertEquals(listOf(22L), store.playlists.value.single { it.id == 41L }.songIds)
        assertEquals(listOf(22L), store.favoriteSongIds.value)
        assertEquals(listOf(22L), store.recentSongIds.value)
        store.release()
        Unit
    }

    @Test
    fun relocationUpdatesOnlyAffectedPlaylistsAcrossLargeIdBatches() = runBlocking {
        val dao = database.userDataDao()
        listOf(41L, 42L, 43L).forEach { id -> dao.insertPlaylist(UserPlaylistEntity(id, "Playlist $id", false)) }
        dao.insertPlaylistEntries(listOf(
            UserPlaylistEntryEntity(41L, 11L, 0),
            UserPlaylistEntryEntity(41L, 22L, 1),
            UserPlaylistEntryEntity(41L, 33L, 2),
            UserPlaylistEntryEntity(42L, 11L, 0),
            UserPlaylistEntryEntity(42L, 44L, 1),
            UserPlaylistEntryEntity(43L, 55L, 0),
        ))
        val replacements = (1_000L..1_600L).associateWith { it + 10_000L } + mapOf(11L to 22L, 33L to 44L)

        dao.relocateSongReferences(replacements)

        assertEquals(listOf(22L, 22L, 44L), dao.songIdsForPlaylist(41L))
        assertEquals(listOf(22L, 44L), dao.songIdsForPlaylist(42L))
        assertEquals(listOf(55L), dao.songIdsForPlaylist(43L))
        assertEquals(listOf(0, 1, 2), dao.playlistEntries(41L).map(UserPlaylistEntryEntity::position))
    }

    @Test
    fun relocationUpdatesMoreThanOneBatchOfPlaylists() = runBlocking {
        val dao = database.userDataDao()
        val ids = (1L..501L).toList()
        ids.forEach { id -> dao.insertPlaylist(UserPlaylistEntity(id, "Playlist $id", false)) }
        dao.insertPlaylistEntries(ids.map { id -> UserPlaylistEntryEntity(id, 11L, 0) })

        dao.relocateSongReferences(mapOf(11L to 22L))

        val entries = dao.playlistEntries()
        assertEquals(ids, entries.map(UserPlaylistEntryEntity::playlistId))
        assertTrue(entries.all { it.songId == 22L && it.position == 0 })
    }

    @Test
    fun removingLargeSongBatchesKeepsRemainingReferencesOrdered() = runBlocking {
        val dao = database.userDataDao()
        listOf(41L, 42L).forEach { id -> dao.insertPlaylist(UserPlaylistEntity(id, "Playlist $id", false)) }
        dao.insertPlaylistEntries(listOf(
            UserPlaylistEntryEntity(41L, 1L, 0),
            UserPlaylistEntryEntity(41L, 700L, 1),
            UserPlaylistEntryEntity(41L, 1_300L, 2),
            UserPlaylistEntryEntity(42L, 1_001L, 0),
            UserPlaylistEntryEntity(42L, 1_301L, 1),
        ))
        dao.insertFavorites(listOf(1L, 1_001L, 1_300L).mapIndexed { index, id -> FavoriteSongEntity(id, index) })

        dao.removeSongReferences((1L..1_200L).toSet())

        assertEquals(listOf(1_300L), dao.songIdsForPlaylist(41L))
        assertEquals(listOf(1_301L), dao.songIdsForPlaylist(42L))
        assertEquals(listOf(0), dao.playlistEntries(41L).map(UserPlaylistEntryEntity::position))
        assertEquals(listOf(1_300L), dao.favorites().map(FavoriteSongEntity::songId))
    }

    @Test
    fun deletingLargePlaylistBatchesPreservesUnselectedRows() = runBlocking {
        val dao = database.userDataDao()
        val ids = (1L..1_001L).toSet()
        (1L..1_002L).forEach { id -> dao.insertPlaylist(UserPlaylistEntity(id, "Playlist $id", false)) }
        dao.insertSmartPlaylists((1L..1_002L).map { id -> UserSmartPlaylistEntity(id, "{}") })

        dao.deletePlaylistsAndVerify(ids)
        dao.deleteSmartPlaylistsAndVerify(ids)

        assertEquals(listOf(1_002L), dao.playlists().map(UserPlaylistEntity::playlistId))
        assertEquals(listOf(1_002L), dao.smartPlaylists().map(UserSmartPlaylistEntity::playlistId))
    }

    @Test
    fun smartPlaylistDeleteRollsBackAllChunksWhenReadbackFails() = runBlocking {
        val dao = database.userDataDao()
        val ids = (1L..501L).toSet()
        dao.insertSmartPlaylists(ids.map { UserSmartPlaylistEntity(it, "{}") })
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER preserve_smart_playlist BEFORE DELETE ON user_smart_playlists " +
                "WHEN OLD.playlistId = 501 BEGIN SELECT RAISE(IGNORE); END",
        )

        val failure = runCatching { dao.deleteSmartPlaylistsAndVerify(ids) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(ids, dao.smartPlaylists().map(UserSmartPlaylistEntity::playlistId).toSet())
    }
}
