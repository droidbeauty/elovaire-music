package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ElovaireDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ElovaireDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    @Throws(IOException::class)
    fun migrateOneToSevenCreatesUserDataSchemaAndReopens() {
        helper.createDatabase(DATABASE_NAME, 1).use { database ->
            database.execSQL(
                "INSERT INTO albums(" +
                    "albumId, title, artist, songCount, durationMs, releaseYear, genre, artUri, " +
                    "lastSeenGenerationId, removedAtMs" +
                    ") VALUES(7, 'Migration Album', 'Artist', 1, 123456, 2024, 'Rock', NULL, 9, NULL)",
            )
            database.execSQL(
                "INSERT INTO songs(" +
                    "songId, mediaStoreId, uri, filePath, fileName, title, artist, album, albumArtist, " +
                    "albumId, durationMs, trackNumber, discNumber, dateAddedSeconds, dateModifiedSeconds, " +
                    "releaseYear, genre, audioFormat, audioQuality, metadataResolved, artUri, " +
                    "volumeNormalization, lastSeenGenerationId, removedAtMs" +
                    ") VALUES(" +
                    "11, 22, 'content://media/external/audio/media/22', " +
                    "'/storage/emulated/0/Music/song.mp3', 'song.mp3', 'Migration Song', 'Artist', " +
                    "'Migration Album', 'Artist', 7, 123456, 1, 1, 100, 200, 2024, 'Rock', 'MP3', " +
                    "'320 kbps', 1, NULL, NULL, 9, NULL" +
                    ")",
            )
        }

        helper.runMigrationsAndValidate(
            DATABASE_NAME,
            7,
            true,
            ElovaireDatabase.MIGRATION_1_2,
            ElovaireDatabase.MIGRATION_2_3,
            ElovaireDatabase.MIGRATION_3_4,
            ElovaireDatabase.MIGRATION_4_5,
            ElovaireDatabase.MIGRATION_5_6,
            ElovaireDatabase.MIGRATION_6_7,
        ).use { database ->
            database.query("SELECT COUNT(*) FROM user_playlists").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            database.query("SELECT title FROM songs WHERE songId = 11").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Migration Song", cursor.getString(0))
            }
            database.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals(0, cursor.count)
            }
            database.query("SELECT COUNT(*) FROM network_inventory").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            database.query("SELECT locationFingerprint FROM network_inventory_sources WHERE sourceId = 'missing'").use { cursor ->
                assertEquals(0, cursor.count)
            }
            database.execSQL(
                "INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(41, 'Migration Playlist', 0)",
            )
        }

        val roomDatabase = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ElovaireDatabase::class.java,
            DATABASE_NAME,
        ).addMigrations(
            ElovaireDatabase.MIGRATION_1_2,
            ElovaireDatabase.MIGRATION_2_3,
            ElovaireDatabase.MIGRATION_3_4,
            ElovaireDatabase.MIGRATION_4_5,
            ElovaireDatabase.MIGRATION_5_6,
            ElovaireDatabase.MIGRATION_6_7,
            ElovaireDatabase.MIGRATION_7_8,
            ElovaireDatabase.MIGRATION_8_9,
            ElovaireDatabase.MIGRATION_9_10,
            ElovaireDatabase.MIGRATION_10_11,
            ElovaireDatabase.MIGRATION_11_12,
            ElovaireDatabase.MIGRATION_12_13,
            ElovaireDatabase.MIGRATION_13_14,
            ElovaireDatabase.MIGRATION_14_15,
            ElovaireDatabase.MIGRATION_15_16,
            ElovaireDatabase.MIGRATION_16_17,
            ElovaireDatabase.MIGRATION_17_18,
            ElovaireDatabase.MIGRATION_18_19,
        ).build()
        try {
            roomDatabase.openHelper.readableDatabase.query(
                "SELECT name FROM user_playlists WHERE playlistId = 41",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Migration Playlist", cursor.getString(0))
            }
            roomDatabase.openHelper.readableDatabase.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'songs'",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        } finally {
            roomDatabase.close()
        }
    }

    @Test
    fun migrateEighteenToNineteenPreservesOrderAndAllowsRepeatedSongs() {
        val name = "migration-test-v18-playlist-order"
        helper.createDatabase(name, 18).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(91, 'Saved', 0)")
            database.execSQL("INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(91, 11, 0), (91, 22, 1)")
        }
        helper.runMigrationsAndValidate(name, 19, true, ElovaireDatabase.MIGRATION_18_19).use { database ->
            database.execSQL("INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(91, 11, 2)")
            database.query("SELECT songId FROM user_playlist_entries WHERE playlistId = 91 ORDER BY position").use { cursor ->
                val songs = mutableListOf<Long>()
                while (cursor.moveToNext()) songs.add(cursor.getLong(0))
                assertEquals(listOf(11L, 22L, 11L), songs)
            }
            database.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun migrateSeventeenToEighteenPreservesExistingServerLibrary() {
        val name = "migration-test-v17-server-checkpoint"
        helper.createDatabase(name, 17).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(91, 'Saved', 0)")
            database.execSQL("INSERT INTO server_library_tracks(sourceId, itemId, sourceScope, albumItemId, title, artist, album, durationMs, trackNumber, artworkId) VALUES('source', 'opaque', 'scope', NULL, 'Saved', 'Artist', 'Album', 1000, 2, NULL)")
        }
        helper.runMigrationsAndValidate(name, 18, true, ElovaireDatabase.MIGRATION_17_18).use { database ->
            assertRowCount(database, "user_playlists", 1)
            assertRowCount(database, "server_library_tracks", 1)
            assertRowCount(database, "server_scan_checkpoints", 0)
            assertRowCount(database, "server_scan_seen", 0)
            database.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun migrateSixteenToSeventeenPreservesServerTracksAndUserData() {
        val name = "migration-test-v16-server-metadata"
        helper.createDatabase(name, 16).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(91, 'Saved', 0)")
            database.execSQL("INSERT INTO server_library_tracks(sourceId, itemId, sourceScope, albumItemId, title, artist, album, durationMs, trackNumber, artworkId) VALUES('source', 'opaque', 'scope', NULL, 'Saved', 'Artist', 'Album', 1000, 2, NULL)")
            database.execSQL("INSERT INTO network_inventory_sources(sourceId, generation, committedAtMs, availability, locationFingerprint) VALUES('source', 3, 10, 'Available', 'scope'), ('other', 4, 20, 'Available', 'other-scope')")
        }
        helper.runMigrationsAndValidate(name, 17, true, ElovaireDatabase.MIGRATION_16_17).use { database ->
            assertRowCount(database, "user_playlists", 1)
            database.query("SELECT title, releaseYear, genre, discNumber, audioFormat, albumArtist FROM server_library_tracks WHERE itemId = 'opaque'").use {
                assertTrue(it.moveToFirst())
                assertEquals("Saved", it.getString(0))
                for (column in 1..5) assertTrue(it.isNull(column))
            }
            database.query("SELECT sourceId, committedAtMs FROM network_inventory_sources ORDER BY sourceId").use {
                assertTrue(it.moveToFirst())
                assertEquals("other", it.getString(0))
                assertEquals(20L, it.getLong(1))
                assertTrue(it.moveToNext())
                assertEquals("source", it.getString(0))
                assertEquals(0L, it.getLong(1))
            }
            database.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun migrateFifteenToSixteenPreservesExistingData() {
        val name = "migration-test-v15-server-library"
        helper.createDatabase(name, 15).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(91, 'Saved', 0)")
            database.execSQL("INSERT INTO network_inventory_sources(sourceId, generation, committedAtMs, availability, locationFingerprint) VALUES('source', 3, 10, 'Available', 'scope')")
            database.execSQL("INSERT INTO offline_media(itemKey, sourceId, sourceScope, relativePath, songId) VALUES('item', 'source', 'scope', 'track.flac', 1)")
        }
        helper.runMigrationsAndValidate(name, 16, true, ElovaireDatabase.MIGRATION_15_16).use { database ->
            assertRowCount(database, "user_playlists", 1)
            assertRowCount(database, "network_inventory_sources", 1)
            assertRowCount(database, "offline_media", 1)
            assertRowCount(database, "server_library_tracks", 0)
            database.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun migrateFourteenToFifteenPreservesPendingFrontier() {
        val name = "migration-test-v14-scan-metadata"
        helper.createDatabase(name, 14).use { database ->
            database.execSQL("INSERT INTO network_scan_epochs(sourceId, epochId, sourceScope, locationFingerprint, inventoryGeneration, inventoryCommittedAtMs) VALUES('source', 'epoch', 'account', 'location', 2, 0)")
            database.execSQL("INSERT INTO network_scan_directories(sourceId, path, depth, complete) VALUES('source', 'Music', 0, 0)")
        }
        helper.runMigrationsAndValidate(name, 15, true, ElovaireDatabase.MIGRATION_14_15).use { database ->
            assertRowCount(database, "network_scan_epochs", 1)
            assertRowCount(database, "network_scan_directories", 1)
            database.query("SELECT metadataAfterPath FROM network_scan_epochs WHERE sourceId = 'source'").use {
                assertTrue(it.moveToFirst())
                assertTrue(it.isNull(0))
            }
        }
    }

    @Test
    fun migrateThirteenToFourteenPreservesInventoryAndOfflineData() {
        val name = "migration-test-v13-scan-checkpoints"
        helper.createDatabase(name, 13).use { database ->
            database.execSQL("INSERT INTO network_inventory_sources(sourceId, generation, committedAtMs, availability, locationFingerprint) VALUES('source', 3, 10, 'Available', 'scope')")
            database.execSQL("INSERT INTO offline_media(itemKey, sourceId, sourceScope, relativePath, songId) VALUES('item', 'source', 'scope', 'track.flac', 1)")
        }
        helper.runMigrationsAndValidate(name, 14, true, ElovaireDatabase.MIGRATION_13_14).use { database ->
            assertRowCount(database, "network_inventory_sources", 1)
            assertRowCount(database, "offline_media", 1)
            assertRowCount(database, "network_scan_epochs", 0)
            assertRowCount(database, "network_scan_directories", 0)
            database.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun migrateTwelveToThirteenPreservesExistingUserAndNetworkData() {
        val name = "migration-test-v12-offline"
        helper.createDatabase(name, 12).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(91, 'Saved', 0)")
            database.execSQL(
                "INSERT INTO network_inventory_sources(sourceId, generation, committedAtMs, availability, locationFingerprint) " +
                    "VALUES('source', 3, 10, 'Available', 'scope')",
            )
        }
        helper.runMigrationsAndValidate(name, 13, true, ElovaireDatabase.MIGRATION_12_13).use { database ->
            assertRowCount(database, "user_playlists", 1)
            assertRowCount(database, "network_inventory_sources", 1)
            assertRowCount(database, "offline_media", 0)
            assertRowCount(database, "offline_downloads", 0)
            assertRowCount(database, "offline_pins", 0)
            database.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    @Test
    fun migrateElevenToTwelveKeepsCachedSongsAndRequestsMetadataRefresh() {
        val name = "migration-test-v11-network-metadata"
        helper.createDatabase(name, 11).use { database ->
            database.execSQL(
                "INSERT INTO network_inventory " +
                    "(sourceId, relativePath, songId, albumId, title, artist, album, genre, audioFormat, " +
                    "durationMs, trackNumber, discNumber, dateAddedSeconds, metadataResolved, mediaKind, lastSeenGeneration) " +
                    "VALUES ('nas', 'song.mp3', 1, 2, 'Saved', 'Artist', 'Album', '', 'MP3', 100, 1, 1, 1, 1, 'Music', 1)",
            )
        }
        helper.runMigrationsAndValidate(name, 12, true, ElovaireDatabase.MIGRATION_11_12).use { database ->
            assertColumn(database, "media_mutations", "recoveryReplacementPath")
            assertColumn(database, "media_mutations", "recoveryNetworkTemporaryPath")
            assertColumn(database, "media_mutations", "recoveryNetworkSourceFingerprint")
            database.query("SELECT title, metadataResolved FROM network_inventory WHERE sourceId = 'nas'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Saved", cursor.getString(0))
                assertEquals(0, cursor.getInt(1))
            }
        }
    }

    @Test
    fun migrateTenToElevenPreservesMutationRecordsWithoutInventingBackups() {
        val name = "migration-test-v10-media-recovery"
        helper.createDatabase(name, 10).use { database ->
            database.execSQL(
                "INSERT INTO media_mutations VALUES " +
                    "('pending', 'TagEdit', 'TempVerified', 42, NULL, 'content://media/external/audio/media/42', " +
                    "'song.mp3', 100, 200, 0, NULL)",
            )
        }
        helper.runMigrationsAndValidate(name, 11, true, ElovaireDatabase.MIGRATION_10_11).use { database ->
            database.query("SELECT status, songId, recoveryBackupPath FROM media_mutations WHERE mutationId = 'pending'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("TempVerified", cursor.getString(0))
                assertEquals(42L, cursor.getLong(1))
                assertTrue(cursor.isNull(2))
            }
        }
    }

    @Test
    @Throws(IOException::class)
    fun migrateFiveToSixReplacesRedundantPlaylistIndexWithSongLookupIndex() {
        helper.createDatabase("migration-test-v5", 5).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(1, 'Migration', 0)")
            database.execSQL(
                "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(1, 7, 0)",
            )
        }

        helper.runMigrationsAndValidate(
            "migration-test-v5",
            6,
            true,
            ElovaireDatabase.MIGRATION_5_6,
        ).use { database ->
            database.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'user_playlist_entries'",
            ).use { cursor ->
                val indexes = buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
                assertTrue(indexes.contains("index_user_playlist_entries_songId"))
                assertTrue(!indexes.contains("index_user_playlist_entries_playlistId"))
            }
            database.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals(0, cursor.count)
            }
        }
    }

    @Test
    @Throws(IOException::class)
    fun migrateTwoToSevenPreservesEveryDurableUserRowAndAddsCurrentContracts() {
        val databaseName = "migration-test-v2-all-rows"
        helper.createDatabase(databaseName, 2).use { database ->
            database.execSQL("INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(4, 'Saved', 0)")
            database.execSQL(
                "INSERT INTO user_playlist_entries(playlistId, songId, position) VALUES(4, 11, 2)",
            )
            database.execSQL(
                "INSERT INTO user_smart_playlists(playlistId, payload) VALUES(4, '{\"kind\":\"recent\"}')",
            )
            database.execSQL("INSERT INTO favorite_songs(songId, position) VALUES(11, 3)")
            database.execSQL("INSERT INTO song_play_counts(songId, playCount) VALUES(11, 5)")
            database.execSQL("INSERT INTO album_play_counts(albumId, playCount) VALUES(7, 6)")
            database.execSQL("INSERT INTO recent_playback(kind, itemId, position) VALUES('song', 11, 1)")
            database.execSQL(
                "INSERT INTO search_history(entryKey, kind, title, subtitle, artUri, albumId, query, position) " +
                    "VALUES('entry-1', 'song', 'Song', 'Artist', NULL, 7, 'song', 0)",
            )
            database.execSQL(
                "INSERT INTO playback_collection_state(singletonId, kind, collectionId) VALUES(1, 'playlist', 4)",
            )
            database.execSQL(
                "INSERT INTO user_data_migrations(migrationId, completedAtMs) VALUES('seed', 1234)",
            )
        }

        helper.runMigrationsAndValidate(
            databaseName,
            7,
            true,
            ElovaireDatabase.MIGRATION_2_3,
            ElovaireDatabase.MIGRATION_3_4,
            ElovaireDatabase.MIGRATION_4_5,
            ElovaireDatabase.MIGRATION_5_6,
            ElovaireDatabase.MIGRATION_6_7,
        ).use { database ->
            assertRowCount(database, "user_playlists", 1)
            assertRowCount(database, "user_playlist_entries", 1)
            assertRowCount(database, "user_smart_playlists", 1)
            assertRowCount(database, "favorite_songs", 1)
            assertRowCount(database, "song_play_counts", 1)
            assertRowCount(database, "album_play_counts", 1)
            assertRowCount(database, "recent_playback", 1)
            assertRowCount(database, "search_history", 1)
            assertRowCount(database, "playback_collection_state", 1)
            assertRowCount(database, "user_data_migrations", 1)
            assertColumnDefault(database, "songs", "mediaKind", "'Music'")
            assertColumnDefault(database, "network_inventory", "mediaKind", "'Music'")
            assertColumn(database, "network_inventory_sources", "locationFingerprint")
            assertTable(database, "user_data_revision")
            assertIndex(database, "index_user_playlist_entries_songId")
            assertNoIndex(database, "index_user_playlist_entries_playlistId")
            database.query("PRAGMA foreign_key_check").use { cursor ->
                assertEquals(0, cursor.count)
            }
        }
    }

    @Test
    @Throws(IOException::class)
    fun migrateEachAdjacentVersionKeepsThePreMigrationDataAndExpectedSchemaChange() {
        val migrations = listOf(
            ElovaireDatabase.MIGRATION_1_2,
            ElovaireDatabase.MIGRATION_2_3,
            ElovaireDatabase.MIGRATION_3_4,
            ElovaireDatabase.MIGRATION_4_5,
            ElovaireDatabase.MIGRATION_5_6,
            ElovaireDatabase.MIGRATION_6_7,
        )
        migrations.forEachIndexed { index, migration ->
            val startVersion = index + 1
            val databaseName = "migration-test-adjacent-$startVersion"
            helper.createDatabase(databaseName, startVersion).use { database ->
                when (startVersion) {
                    1 -> database.execSQL(
                        "INSERT INTO songs(" +
                            "songId, uri, fileName, title, artist, album, albumId, durationMs, trackNumber, " +
                            "discNumber, dateAddedSeconds, dateModifiedSeconds, genre, audioFormat, " +
                            "metadataResolved, lastSeenGenerationId" +
                            ") VALUES(11, 'content://song', 'song.mp3', 'Song', 'Artist', 'Album', 7, 1, 1, 1, 1, 1, '', 'MP3', 1, 1)",
                    )
                    2 -> database.execSQL(
                        "INSERT INTO user_playlists(playlistId, name, isSystem) VALUES(4, 'Saved', 0)",
                    )
                    3 -> database.execSQL(
                        "INSERT INTO network_inventory_sources(sourceId, generation, committedAtMs, availability) " +
                            "VALUES('source-a', 2, 3, 'Available')",
                    )
                    4 -> database.execSQL(
                        "INSERT INTO network_inventory_sources(sourceId, generation, committedAtMs, availability, locationFingerprint) " +
                            "VALUES('source-a', 2, 3, 'Available', 'fingerprint')",
                    )
                    5 -> database.execSQL(
                        "INSERT INTO songs(" +
                            "songId, uri, fileName, title, artist, album, albumId, durationMs, trackNumber, " +
                            "discNumber, dateAddedSeconds, dateModifiedSeconds, genre, audioFormat, metadataResolved, " +
                            "mediaKind, lastSeenGenerationId" +
                            ") VALUES(11, 'content://song', 'song.mp3', 'Song', 'Artist', 'Album', 7, 1, 1, 1, 1, 1, '', 'MP3', 1, 'Music', 1)",
                    )
                    6 -> database.execSQL(
                        "INSERT INTO user_data_migrations(migrationId, completedAtMs) VALUES('seed', 1234)",
                    )
                }
            }
            helper.runMigrationsAndValidate(
                databaseName,
                startVersion + 1,
                true,
                migration,
            ).use { database ->
                when (startVersion) {
                    1 -> assertRowCount(database, "songs", 1)
                    2 -> assertRowCount(database, "user_playlists", 1)
                    3 -> assertColumn(database, "network_inventory_sources", "locationFingerprint")
                    4 -> assertColumnDefault(database, "songs", "mediaKind", "'Music'")
                    5 -> {
                        assertRowCount(database, "songs", 1)
                        assertIndex(database, "index_user_playlist_entries_songId")
                    }
                    6 -> {
                        assertRowCount(database, "user_data_migrations", 1)
                        assertTable(database, "user_data_revision")
                    }
                }
                database.query("PRAGMA foreign_key_check").use { cursor ->
                    assertEquals(0, cursor.count)
                }
            }
        }
    }

    private fun assertRowCount(
        database: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        expected: Int,
    ) {
        database.query("SELECT COUNT(*) FROM `$table`").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(expected, cursor.getInt(0))
        }
    }

    private fun assertTable(database: androidx.sqlite.db.SupportSQLiteDatabase, table: String) {
        database.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = '$table'").use { cursor ->
            assertTrue(cursor.moveToFirst())
        }
    }

    private fun assertColumn(
        database: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        column: String,
    ) {
        database.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            assertTrue(nameIndex >= 0)
            var found = false
            while (cursor.moveToNext()) {
                found = found || cursor.getString(nameIndex) == column
            }
            assertTrue(found)
        }
    }

    private fun assertColumnDefault(
        database: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        column: String,
        expectedDefault: String,
    ) {
        database.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            val defaultIndex = cursor.getColumnIndex("dflt_value")
            assertTrue(nameIndex >= 0)
            assertTrue(defaultIndex >= 0)
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex) == column) {
                    assertEquals(expectedDefault, cursor.getString(defaultIndex))
                    return@use
                }
            }
            throw AssertionError("Missing $table.$column")
        }
    }

    private fun assertIndex(database: androidx.sqlite.db.SupportSQLiteDatabase, name: String) {
        database.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = '$name'").use { cursor ->
            assertTrue(cursor.moveToFirst())
        }
    }

    private fun assertNoIndex(database: androidx.sqlite.db.SupportSQLiteDatabase, name: String) {
        database.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = '$name'").use { cursor ->
            assertEquals(0, cursor.count)
        }
    }

    private companion object {
        const val DATABASE_NAME = "migration-test"
    }
}
