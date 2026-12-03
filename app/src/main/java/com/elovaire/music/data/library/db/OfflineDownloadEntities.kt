package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** One canonical remote item; a completed snapshot remains available while its replacement downloads. */
@Entity(tableName = "offline_media", indices = [Index("sourceId")])
internal data class OfflineMediaEntity(
    @PrimaryKey val itemKey: String,
    val sourceId: String,
    val sourceScope: String,
    val relativePath: String,
    val songId: Long,
    val fileName: String? = null,
    val sizeBytes: Long? = null,
    val sha256: String? = null,
    val revisionKey: String? = null,
    val serverItemId: String? = null,
) {
    override fun toString(): String = "OfflineMediaEntity(<redacted>)"
}

@Entity(
    tableName = "offline_downloads",
    foreignKeys = [ForeignKey(
        entity = OfflineMediaEntity::class,
        parentColumns = ["itemKey"],
        childColumns = ["itemKey"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("state")],
)
internal data class OfflineDownloadEntity(
    @PrimaryKey val itemKey: String,
    val requestId: String,
    val state: String,
    val stageName: String? = null,
    val revisionKey: String? = null,
    val totalBytes: Long? = null,
    val downloadedBytes: Long = 0,
    val failureKind: String? = null,
)

/** Independent pins prevent removing one collection from deleting another collection's copy. */
@Entity(
    tableName = "offline_pins",
    primaryKeys = ["itemKey", "ownerKind", "ownerId"],
    foreignKeys = [ForeignKey(
        entity = OfflineMediaEntity::class,
        parentColumns = ["itemKey"],
        childColumns = ["itemKey"],
        onDelete = ForeignKey.CASCADE,
    )],
)
internal data class OfflinePinEntity(val itemKey: String, val ownerKind: String, val ownerId: String)

internal enum class OfflineDownloadState {
    Queued, Downloading, RetryableFailure, WaitingForAuthentication, WaitingForPermission,
    WaitingForStorage, Failed, Paused, Complete, Removing,
}
