package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "media_mutations",
    indices = [
        Index(value = ["songId"]),
        Index(value = ["status"]),
        Index(value = ["updatedAtMs"]),
    ],
)
internal data class LibraryMutationEntity(
    @PrimaryKey val mutationId: String,
    val type: String,
    val status: String,
    val songId: Long?,
    val albumId: Long?,
    val uri: String?,
    val displayName: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val attemptCount: Int,
    val error: String?,
    val recoveryBackupPath: String? = null,
    val recoveryReplacementPath: String? = null,
    val recoveryNetworkTemporaryPath: String? = null,
    val recoveryNetworkSourceFingerprint: String? = null,
)

@Entity(
    tableName = "network_inventory",
    primaryKeys = ["sourceId", "relativePath"],
    indices = [
        Index(value = ["sourceId", "lastSeenGeneration"]),
        Index(value = ["sourceId", "songId"]),
    ],
)
internal data class NetworkInventoryEntity(
    val sourceId: String,
    val relativePath: String,
    val sizeBytes: Long?,
    val modifiedAtMs: Long?,
    val etag: String?,
    val contentType: String?,
    val sourceEntryId: String?,
    val songId: Long,
    val albumId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String?,
    val releaseYear: Int?,
    val genre: String,
    val audioFormat: String,
    val audioQuality: String?,
    val durationMs: Long,
    val trackNumber: Int,
    val discNumber: Int,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long?,
    val metadataResolved: Boolean,
    val artUri: String?,
    val mediaKind: String = "Music",
    val lastSeenGeneration: Long,
    val description: String? = null,
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
)

/** Server-native IDs are stored separately from filesystem paths. */
@Entity(tableName = "server_library_tracks", primaryKeys = ["sourceId", "itemId"])
internal data class ServerLibraryTrackEntity(
    val sourceId: String,
    val itemId: String,
    val sourceScope: String,
    val albumItemId: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val trackNumber: Int,
    val artworkId: String?,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val discNumber: Int? = null,
    val audioFormat: String? = null,
    val albumArtist: String? = null,
)

@Entity(tableName = "network_inventory_sources")
internal data class NetworkInventorySourceEntity(
    @PrimaryKey val sourceId: String,
    val generation: Long,
    val committedAtMs: Long,
    val availability: String,
    val locationFingerprint: String?,
)

@Entity(tableName = "network_scan_epochs")
internal data class NetworkScanEpochEntity(
    @PrimaryKey val sourceId: String,
    val epochId: String,
    val sourceScope: String,
    val locationFingerprint: String,
    val inventoryGeneration: Long?,
    val inventoryCommittedAtMs: Long?,
    val metadataAfterPath: String? = null,
)

@Entity(
    tableName = "network_scan_directories",
    primaryKeys = ["sourceId", "path"],
    indices = [Index(value = ["sourceId", "complete", "depth", "path"])],
)
internal data class NetworkScanDirectoryEntity(
    val sourceId: String,
    val path: String,
    val depth: Int,
    val complete: Boolean,
)

@Entity(tableName = "server_scan_checkpoints")
internal data class ServerScanCheckpointEntity(
    @PrimaryKey val sourceId: String,
    val epochId: String,
    val scope: String,
    val phase: Int,
    val offset: Int,
    val bucketId: String,
    val librarySetHash: String?,
    val expectedTotal: Int?,
    val anchorOffset: Int?,
    val anchorHash: String?,
)

@Entity(tableName = "server_scan_seen", primaryKeys = ["sourceId", "bucketId", "itemId"])
internal data class ServerScanSeenEntity(
    val sourceId: String,
    val bucketId: String,
    val itemId: String,
    val verified: Boolean = false,
)
