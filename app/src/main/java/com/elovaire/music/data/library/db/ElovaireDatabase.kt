package elovaire.music.droidbeauty.app.data.library.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LibraryMutationEntity::class,
        UserPlaylistEntity::class,
        UserPlaylistEntryEntity::class,
        UserSmartPlaylistEntity::class,
        FavoriteSongEntity::class,
        SongPlayCountEntity::class,
        AlbumPlayCountEntity::class,
        RecentPlaybackEntity::class,
        SearchHistoryEntity::class,
        PlaybackCollectionStateEntity::class,
        UserDataMigrationEntity::class,
        UserDataRevisionEntity::class,
        NetworkInventoryEntity::class,
        ServerLibraryTrackEntity::class,
        ServerScanCheckpointEntity::class,
        ServerScanSeenEntity::class,
        NetworkInventorySourceEntity::class,
        NetworkScanEpochEntity::class,
        NetworkScanDirectoryEntity::class,
        LibraryCommitRelocationEntity::class,
        AudiobookProgressEntity::class,
        OfflineMediaEntity::class,
        OfflineDownloadEntity::class,
        OfflinePinEntity::class,
    ],
    version = 19,
    exportSchema = true,
)
internal abstract class ElovaireDatabase : RoomDatabase() {
    abstract fun mediaMutationDao(): MediaMutationDao
    abstract fun networkInventoryDao(): NetworkInventoryDao
    abstract fun persistenceMaintenanceDao(): PersistenceMaintenanceDao
    abstract fun userDataDao(): UserDataDao
    abstract fun playbackHistoryDao(): PlaybackHistoryDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun offlineDownloadDao(): OfflineDownloadDao

    companion object {
        fun create(context: Context): ElovaireDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ElovaireDatabase::class.java,
                "elovaire-library.db",
            )
                // The app and the WorkManager maintenance worker can hold separate handles to
                // this file. WAL keeps short user-data writes from blocking integrity checks.
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                // Transfers use their own handle; Room observers must see their committed progress.
                .enableMultiInstanceInvalidation()
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                    MIGRATION_18_19,
                )
                .build()
        }

        internal val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE `user_playlist_entries_new` (`playlistId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `position`), FOREIGN KEY(`playlistId`) REFERENCES `user_playlists`(`playlistId`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("INSERT INTO `user_playlist_entries_new` (`playlistId`, `songId`, `position`) SELECT `playlistId`, `songId`, `position` FROM `user_playlist_entries`")
                db.execSQL("DROP TABLE `user_playlist_entries`")
                db.execSQL("ALTER TABLE `user_playlist_entries_new` RENAME TO `user_playlist_entries`")
                db.execSQL("CREATE UNIQUE INDEX `index_user_playlist_entries_playlistId_position` ON `user_playlist_entries` (`playlistId`, `position`)")
                db.execSQL("CREATE INDEX `index_user_playlist_entries_songId` ON `user_playlist_entries` (`songId`)")
            }
        }

        internal val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `server_scan_checkpoints` (`sourceId` TEXT NOT NULL, `epochId` TEXT NOT NULL, `scope` TEXT NOT NULL, `phase` INTEGER NOT NULL, `offset` INTEGER NOT NULL, `bucketId` TEXT NOT NULL, `librarySetHash` TEXT, `expectedTotal` INTEGER, `anchorOffset` INTEGER, `anchorHash` TEXT, PRIMARY KEY(`sourceId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `server_scan_seen` (`sourceId` TEXT NOT NULL, `bucketId` TEXT NOT NULL, `itemId` TEXT NOT NULL, `verified` INTEGER NOT NULL, PRIMARY KEY(`sourceId`, `bucketId`, `itemId`))")
            }
        }

        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `server_library_tracks` ADD COLUMN `releaseYear` INTEGER")
                db.execSQL("ALTER TABLE `server_library_tracks` ADD COLUMN `genre` TEXT")
                db.execSQL("ALTER TABLE `server_library_tracks` ADD COLUMN `discNumber` INTEGER")
                db.execSQL("ALTER TABLE `server_library_tracks` ADD COLUMN `audioFormat` TEXT")
                db.execSQL("ALTER TABLE `server_library_tracks` ADD COLUMN `albumArtist` TEXT")
                db.execSQL("UPDATE `network_inventory_sources` SET `committedAtMs` = 0 WHERE `sourceId` IN " +
                    "(SELECT DISTINCT `sourceId` FROM `server_library_tracks`)")
            }
        }

        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `offline_media` ADD COLUMN `serverItemId` TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS `server_library_tracks` (" +
                    "`sourceId` TEXT NOT NULL, `itemId` TEXT NOT NULL, `sourceScope` TEXT NOT NULL, " +
                    "`albumItemId` TEXT, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, " +
                    "`durationMs` INTEGER NOT NULL, `trackNumber` INTEGER NOT NULL, `artworkId` TEXT, " +
                    "PRIMARY KEY(`sourceId`, `itemId`))")
            }
        }

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_playlists` " +
                        "(`playlistId` INTEGER NOT NULL, `name` TEXT NOT NULL, `isSystem` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`playlistId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_playlist_entries` " +
                        "(`playlistId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`playlistId`, `songId`), " +
                        "FOREIGN KEY(`playlistId`) REFERENCES `user_playlists`(`playlistId`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_playlist_entries_playlistId` ON `user_playlist_entries` (`playlistId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_playlist_entries_playlistId_position` ON `user_playlist_entries` (`playlistId`, `position`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_smart_playlists` " +
                        "(`playlistId` INTEGER NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`playlistId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorite_songs` " +
                        "(`songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`songId`))",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_favorite_songs_position` ON `favorite_songs` (`position`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `song_play_counts` " +
                        "(`songId` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, PRIMARY KEY(`songId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `album_play_counts` " +
                        "(`albumId` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, PRIMARY KEY(`albumId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recent_playback` " +
                        "(`kind` TEXT NOT NULL, `itemId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`kind`, `itemId`))",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recent_playback_kind_position` ON `recent_playback` (`kind`, `position`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `search_history` " +
                        "(`entryKey` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`subtitle` TEXT NOT NULL, `artUri` TEXT, `albumId` INTEGER, `query` TEXT, " +
                        "`position` INTEGER NOT NULL, PRIMARY KEY(`entryKey`))",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_search_history_position` ON `search_history` (`position`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playback_collection_state` " +
                        "(`singletonId` INTEGER NOT NULL, `kind` TEXT, `collectionId` INTEGER, " +
                        "PRIMARY KEY(`singletonId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_data_migrations` " +
                        "(`migrationId` TEXT NOT NULL, `completedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`migrationId`))",
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `network_inventory` (" +
                        "`sourceId` TEXT NOT NULL, `relativePath` TEXT NOT NULL, " +
                        "`sizeBytes` INTEGER, `modifiedAtMs` INTEGER, `etag` TEXT, `contentType` TEXT, `sourceEntryId` TEXT, " +
                        "`songId` INTEGER NOT NULL, `albumId` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                        "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT, `releaseYear` INTEGER, " +
                        "`genre` TEXT NOT NULL, `audioFormat` TEXT NOT NULL, `audioQuality` TEXT, " +
                        "`durationMs` INTEGER NOT NULL, `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL, " +
                        "`dateAddedSeconds` INTEGER NOT NULL, `dateModifiedSeconds` INTEGER, " +
                        "`metadataResolved` INTEGER NOT NULL, `artUri` TEXT, `lastSeenGeneration` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sourceId`, `relativePath`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_inventory_sourceId_lastSeenGeneration` ON `network_inventory` (`sourceId`, `lastSeenGeneration`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_inventory_sourceId_songId` ON `network_inventory` (`sourceId`, `songId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `network_inventory_sources` (" +
                        "`sourceId` TEXT NOT NULL, `generation` INTEGER NOT NULL, " +
                        "`committedAtMs` INTEGER NOT NULL, `availability` TEXT NOT NULL, " +
                        "PRIMARY KEY(`sourceId`))",
                )
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `network_inventory_sources` " +
                        "ADD COLUMN `locationFingerprint` TEXT",
                )
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `mediaKind` TEXT NOT NULL DEFAULT 'Music'")
                db.execSQL("ALTER TABLE `network_inventory` ADD COLUMN `mediaKind` TEXT NOT NULL DEFAULT 'Music'")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_user_playlist_entries_playlistId`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_user_playlist_entries_songId` " +
                        "ON `user_playlist_entries` (`songId`)",
                )
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `user_data_revision` " +
                        "(`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`singletonId`))",
                )
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // The JSON snapshot is the only runtime library authority. These tables were
                // write-only derived duplicates and are safe to remove without touching user
                // data, mutation journals, or network inventory.
                db.execSQL("DROP TABLE IF EXISTS `metadata_enrichment_state`")
                db.execSQL("DROP TABLE IF EXISTS `media_files`")
                db.execSQL("DROP TABLE IF EXISTS `songs`")
                db.execSQL("DROP TABLE IF EXISTS `albums`")
                db.execSQL("DROP TABLE IF EXISTS `scan_generations`")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `library_commit_relocations` " +
                        "(`commitId` TEXT NOT NULL, `appliedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`commitId`))",
                )
            }
        }

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audiobook_progress` " +
                        "(`bookKey` TEXT NOT NULL, `songId` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, " +
                        "`completed` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, " +
                        "`bookElapsedMs` INTEGER, `bookDurationMs` INTEGER, PRIMARY KEY(`bookKey`))",
                )
            }
        }

        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_mutations` ADD COLUMN `recoveryBackupPath` TEXT")
            }
        }

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_mutations` ADD COLUMN `recoveryReplacementPath` TEXT")
                db.execSQL("ALTER TABLE `media_mutations` ADD COLUMN `recoveryNetworkTemporaryPath` TEXT")
                db.execSQL("ALTER TABLE `media_mutations` ADD COLUMN `recoveryNetworkSourceFingerprint` TEXT")
                db.execSQL("ALTER TABLE `network_inventory` ADD COLUMN `description` TEXT")
                db.execSQL("ALTER TABLE `network_inventory` ADD COLUMN `trackGainDb` REAL")
                db.execSQL("ALTER TABLE `network_inventory` ADD COLUMN `albumGainDb` REAL")
                db.execSQL("ALTER TABLE `network_inventory` ADD COLUMN `trackPeak` REAL")
                db.execSQL("ALTER TABLE `network_inventory` ADD COLUMN `albumPeak` REAL")
                db.execSQL("UPDATE `network_inventory` SET `metadataResolved` = 0")
            }
        }

        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `network_scan_epochs` ADD COLUMN `metadataAfterPath` TEXT")
            }
        }

        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `network_scan_epochs` (`sourceId` TEXT NOT NULL, `epochId` TEXT NOT NULL, `sourceScope` TEXT NOT NULL, `locationFingerprint` TEXT NOT NULL, `inventoryGeneration` INTEGER, `inventoryCommittedAtMs` INTEGER, PRIMARY KEY(`sourceId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `network_scan_directories` (`sourceId` TEXT NOT NULL, `path` TEXT NOT NULL, `depth` INTEGER NOT NULL, `complete` INTEGER NOT NULL, PRIMARY KEY(`sourceId`, `path`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_network_scan_directories_sourceId_complete_depth_path` ON `network_scan_directories` (`sourceId`, `complete`, `depth`, `path`)")
            }
        }

        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `offline_media` (" +
                        "`itemKey` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `sourceScope` TEXT NOT NULL, " +
                        "`relativePath` TEXT NOT NULL, `songId` INTEGER NOT NULL, `fileName` TEXT, " +
                        "`sizeBytes` INTEGER, `sha256` TEXT, `revisionKey` TEXT, PRIMARY KEY(`itemKey`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_media_sourceId` ON `offline_media` (`sourceId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `offline_downloads` (" +
                        "`itemKey` TEXT NOT NULL, `requestId` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                        "`stageName` TEXT, `revisionKey` TEXT, `totalBytes` INTEGER, `downloadedBytes` INTEGER NOT NULL, " +
                        "`failureKind` TEXT, PRIMARY KEY(`itemKey`), " +
                        "FOREIGN KEY(`itemKey`) REFERENCES `offline_media`(`itemKey`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_offline_downloads_state` ON `offline_downloads` (`state`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `offline_pins` (" +
                        "`itemKey` TEXT NOT NULL, `ownerKind` TEXT NOT NULL, `ownerId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`itemKey`, `ownerKind`, `ownerId`), " +
                        "FOREIGN KEY(`itemKey`) REFERENCES `offline_media`(`itemKey`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
            }
        }
    }
}
