package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal data class OfflinePublishResult(val published: Boolean, val previousFileName: String?)
internal data class OfflinePinRemovalResult(val removed: Boolean, val cleanupRequestId: String?)
internal data class OfflineCollectionQueueItem(val media: OfflineMediaEntity, val requestId: String)
internal data class OfflineCollectionOwner(val ownerKind: String, val ownerId: String)
internal data class OfflineCollectionRecord(
    val pinned: Int,
    val completed: Int,
    val active: Int,
    val needsAttention: Int,
)

internal data class OfflineTrackRecord(
    @Embedded val media: OfflineMediaEntity,
    val downloadState: String?,
    val transferBytes: Long?,
    val transferTotal: Long?,
    val transferFailure: String?,
    val explicitlyPinned: Boolean,
    val pinCount: Int,
)

@Dao
internal interface OfflineCollectionQueries {
    @Query("SELECT * FROM offline_media WHERE itemKey = :itemKey")
    suspend fun media(itemKey: String): OfflineMediaEntity?

    @Query("SELECT m.*, d.state AS downloadState, d.downloadedBytes AS transferBytes, " +
        "d.totalBytes AS transferTotal, d.failureKind AS transferFailure, " +
        "EXISTS (SELECT 1 FROM offline_pins p WHERE p.itemKey = m.itemKey " +
        "AND p.ownerKind = 'track' AND p.ownerId = 'explicit') AS explicitlyPinned, " +
        "(SELECT COUNT(*) FROM offline_pins p WHERE p.itemKey = m.itemKey) AS pinCount " +
        "FROM offline_media m LEFT JOIN offline_downloads d ON d.itemKey = m.itemKey WHERE m.itemKey = :itemKey")
    fun observeTrack(itemKey: String): Flow<OfflineTrackRecord?>

    @Query("SELECT * FROM offline_media WHERE itemKey = :itemKey AND fileName IS NOT NULL " +
        "AND sizeBytes IS NOT NULL AND sha256 IS NOT NULL AND revisionKey IS NOT NULL " +
        "AND EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun playableMedia(itemKey: String): OfflineMediaEntity?

    @Query("SELECT * FROM offline_downloads WHERE itemKey = :itemKey")
    suspend fun download(itemKey: String): OfflineDownloadEntity?

    @Query("SELECT * FROM offline_downloads WHERE itemKey > :afterItemKey " +
        "AND state IN ('Queued', 'Downloading', 'RetryableFailure') " +
        "AND EXISTS (SELECT 1 FROM offline_pins p WHERE p.itemKey = offline_downloads.itemKey " +
        "AND p.ownerKind NOT IN ('album', 'playlist')) " +
        "ORDER BY itemKey LIMIT 128")
    suspend fun pendingDownloads(afterItemKey: String): List<OfflineDownloadEntity>

    // Walk the ordered pin index first so unrelated collections need no transfer lookup.
    @Query("SELECT d.* FROM offline_pins p CROSS JOIN offline_downloads d ON d.itemKey = p.itemKey " +
        "WHERE p.itemKey > :afterItemKey AND p.ownerKind = :ownerKind AND p.ownerId = :ownerId " +
        "AND ((:retryable = 1 AND d.state = 'RetryableFailure') OR " +
        "(:retryable = 0 AND d.state IN ('Queued', 'Downloading'))) ORDER BY p.itemKey LIMIT 128")
    suspend fun pendingCollectionDownloads(
        ownerKind: String, ownerId: String, afterItemKey: String, retryable: Boolean,
    ): List<OfflineDownloadEntity>

    @Query("SELECT DISTINCT p.ownerKind, p.ownerId FROM offline_pins p JOIN offline_downloads d ON d.itemKey = p.itemKey " +
        "WHERE p.ownerKind IN ('album', 'playlist') AND d.state IN ('Queued', 'Downloading', 'RetryableFailure') " +
        "AND (p.ownerKind > :afterKind OR (p.ownerKind = :afterKind AND p.ownerId > :afterId)) " +
        "ORDER BY p.ownerKind, p.ownerId LIMIT 128")
    suspend fun pendingCollectionOwners(afterKind: String, afterId: String): List<OfflineCollectionOwner>

    @Query("SELECT COUNT(*) AS pinned, " +
        "COALESCE(SUM(CASE WHEN d.state = 'Complete' THEN 1 ELSE 0 END), 0) AS completed, " +
        "COALESCE(SUM(CASE WHEN d.state IN ('Queued', 'Downloading', 'RetryableFailure') THEN 1 ELSE 0 END), 0) AS active, " +
        "COALESCE(SUM(CASE WHEN d.state IS NULL OR d.state NOT IN " +
        "('Complete', 'Queued', 'Downloading', 'RetryableFailure') THEN 1 ELSE 0 END), 0) AS needsAttention " +
        "FROM offline_pins p LEFT JOIN offline_downloads d ON d.itemKey = p.itemKey " +
        "WHERE p.ownerKind = :ownerKind AND p.ownerId = :ownerId")
    fun observeCollection(ownerKind: String, ownerId: String): Flow<OfflineCollectionRecord>

    @Query("UPDATE offline_downloads SET state = 'Removing' WHERE itemKey IN " +
        "(SELECT itemKey FROM offline_pins WHERE ownerKind = :ownerKind AND ownerId = :ownerId) " +
        "AND NOT EXISTS (SELECT 1 FROM offline_pins p WHERE p.itemKey = offline_downloads.itemKey " +
        "AND (p.ownerKind != :ownerKind OR p.ownerId != :ownerId))")
    suspend fun markCollectionOnlyItemsRemoving(ownerKind: String, ownerId: String): Int

    @Query("DELETE FROM offline_pins WHERE ownerKind = :ownerKind AND ownerId = :ownerId")
    suspend fun deleteCollectionPins(ownerKind: String, ownerId: String): Int

    /** Remove this ownership atomically, retaining items still pinned by another owner. */
    @Transaction
    suspend fun removeCollection(ownerKind: String, ownerId: String): Int {
        require(ownerKind in setOf("album", "playlist") && ownerId.isNotBlank())
        markCollectionOnlyItemsRemoving(ownerKind, ownerId)
        return deleteCollectionPins(ownerKind, ownerId)
    }

    @Query("UPDATE offline_downloads SET requestId = :requestId, state = 'Queued', failureKind = NULL " +
        "WHERE rowid IN (SELECT d.rowid FROM offline_pins p CROSS JOIN offline_downloads d ON d.itemKey = p.itemKey " +
        "WHERE p.ownerKind = :ownerKind AND p.ownerId = :ownerId AND d.state IN " +
        "('Paused', 'RetryableFailure', 'WaitingForAuthentication', 'WaitingForPermission', 'WaitingForStorage', 'Failed'))")
    suspend fun queueCollectionRetries(ownerKind: String, ownerId: String, requestId: String): Int

}

@Dao
internal interface OfflineMediaQueries {
    @Query("SELECT * FROM offline_downloads WHERE itemKey > :afterItemKey AND state = 'Removing' " +
        "ORDER BY itemKey LIMIT 128")
    suspend fun pendingRemovals(afterItemKey: String): List<OfflineDownloadEntity>

    @Query("DELETE FROM offline_pins WHERE itemKey IN (SELECT itemKey FROM offline_media " +
        "WHERE sourceId = :sourceId AND (:keepScope IS NULL OR sourceScope != :keepScope))")
    suspend fun deleteObsoleteSourcePins(sourceId: String, keepScope: String?): Int

    @Query("UPDATE offline_downloads SET state = 'Removing' WHERE itemKey IN " +
        "(SELECT itemKey FROM offline_media WHERE sourceId = :sourceId " +
        "AND (:keepScope IS NULL OR sourceScope != :keepScope)) " +
        "AND NOT EXISTS (SELECT 1 FROM offline_pins p WHERE p.itemKey = offline_downloads.itemKey)")
    suspend fun markObsoleteSourceRemoving(sourceId: String, keepScope: String?): Int

    @Transaction
    suspend fun removeObsoleteSourcePins(sourceId: String, keepScope: String?): Int {
        deleteObsoleteSourcePins(sourceId, keepScope)
        return markObsoleteSourceRemoving(sourceId, keepScope)
    }

    @Query("SELECT COUNT(*) FROM offline_pins WHERE itemKey = :itemKey")
    suspend fun pinCount(itemKey: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM offline_pins WHERE itemKey = :itemKey " +
        "AND ownerKind NOT IN ('album', 'playlist'))")
    suspend fun hasNonCollectionPin(itemKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMedia(media: OfflineMediaEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDownload(download: OfflineDownloadEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPin(pin: OfflinePinEntity): Long

    @Query("DELETE FROM offline_pins WHERE itemKey = :itemKey AND ownerKind = :ownerKind AND ownerId = :ownerId")
    suspend fun deletePin(itemKey: String, ownerKind: String, ownerId: String): Int

    @Query("UPDATE offline_downloads SET requestId = :requestId, state = 'Queued', failureKind = NULL " +
        "WHERE itemKey = :itemKey AND state = 'Removing' AND requestId != :requestId")
    suspend fun requeueIfRemoving(itemKey: String, requestId: String): Int

    @Query("UPDATE offline_downloads SET requestId = :requestId, state = 'Queued', stageName = NULL, " +
        "revisionKey = NULL, totalBytes = NULL, downloadedBytes = 0, failureKind = NULL " +
        "WHERE itemKey = :itemKey AND state = 'Complete' AND :requestId != '' AND requestId != :requestId " +
        "AND EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun queueRefresh(itemKey: String, requestId: String): Int

    /** A stale integrity check must never demote a newer or already-refreshing snapshot. */
    @Query("UPDATE offline_downloads SET state = 'Failed', failureKind = 'SnapshotUnavailable' " +
        "WHERE itemKey = :itemKey AND state = 'Complete' AND EXISTS " +
        "(SELECT 1 FROM offline_media m WHERE m.itemKey = :itemKey AND m.fileName = :fileName " +
        "AND m.sizeBytes = :sizeBytes AND m.sha256 = :sha256 AND m.revisionKey = :revisionKey) " +
        "AND EXISTS (SELECT 1 FROM offline_pins p WHERE p.itemKey = :itemKey)")
    suspend fun markSnapshotUnavailable(
        itemKey: String, fileName: String, sizeBytes: Long, sha256: String, revisionKey: String,
    ): Int

    @Query("SELECT stageName FROM offline_downloads WHERE stageName IN (:stageNames) " +
        "UNION ALL SELECT fileName FROM offline_media WHERE fileName IN (:mediaNames)")
    suspend fun referencedOfflineFiles(stageNames: List<String>, mediaNames: List<String>): List<String>

}

@Dao
internal interface OfflineTransferQueries {
    @Query("UPDATE offline_downloads SET state = 'Downloading', failureKind = NULL " +
        "WHERE itemKey = :itemKey AND requestId = :requestId AND state IN ('Queued', 'RetryableFailure') " +
        "AND EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun claim(itemKey: String, requestId: String): Int

    /** Call only after excluding every live transfer for this item in the app process. */
    @Query("UPDATE offline_downloads SET state = 'Queued' WHERE itemKey = :itemKey " +
        "AND requestId = :requestId AND state = 'Downloading' " +
        "AND EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun recoverAbandoned(itemKey: String, requestId: String): Int

    @Query("UPDATE offline_downloads SET state = 'Queued' WHERE itemKey = :itemKey " +
        "AND requestId = :requestId AND state = 'Downloading'")
    suspend fun defer(itemKey: String, requestId: String): Int

    @Query("UPDATE offline_downloads SET state = :state, failureKind = :failureKind WHERE itemKey = :itemKey " +
        "AND requestId = :requestId AND state = 'Downloading'")
    suspend fun recordFailure(itemKey: String, requestId: String, state: String, failureKind: String): Int

    @Query("UPDATE offline_downloads SET state = 'Paused' WHERE itemKey = :itemKey AND " +
        "state IN ('Queued', 'Downloading', 'RetryableFailure', 'WaitingForAuthentication', 'WaitingForPermission', 'WaitingForStorage', 'Failed')")
    suspend fun pause(itemKey: String): Int

    @Query("UPDATE offline_downloads SET requestId = :newRequestId, state = 'Queued', failureKind = NULL " +
        "WHERE itemKey = :itemKey AND requestId != :newRequestId AND :newRequestId != '' " +
        "AND state IN ('Paused', 'RetryableFailure', 'WaitingForAuthentication', 'WaitingForPermission', 'WaitingForStorage', 'Failed') " +
        "AND EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun queueRetry(itemKey: String, newRequestId: String): Int

    @Query("UPDATE offline_downloads SET stageName = :stageName, revisionKey = :revisionKey, " +
        "totalBytes = :totalBytes, downloadedBytes = 0 WHERE itemKey = :itemKey AND requestId = :requestId " +
        "AND state = 'Downloading' AND stageName IS NULL AND :stageName != '' AND :revisionKey != '' AND :totalBytes >= 0")
    suspend fun attachStage(itemKey: String, requestId: String, stageName: String, revisionKey: String, totalBytes: Long): Int

    @Query("UPDATE offline_downloads SET stageName = :newStage, revisionKey = :revisionKey, " +
        "totalBytes = :totalBytes, downloadedBytes = 0 WHERE itemKey = :itemKey AND requestId = :requestId " +
        "AND state = 'Downloading' AND stageName = :oldStage AND :newStage != '' AND :revisionKey != '' AND :totalBytes >= 0")
    suspend fun replaceStage(
        itemKey: String, requestId: String, oldStage: String, newStage: String, revisionKey: String, totalBytes: Long,
    ): Int

    @Query("UPDATE offline_downloads SET downloadedBytes = :bytes WHERE itemKey = :itemKey " +
        "AND requestId = :requestId AND state = 'Downloading' AND stageName = :stageName " +
        "AND :bytes >= downloadedBytes AND :bytes <= totalBytes")
    suspend fun checkpoint(itemKey: String, requestId: String, stageName: String, bytes: Long): Int

    @Query("UPDATE offline_media SET fileName = :fileName, sizeBytes = :sizeBytes, sha256 = :sha256, revisionKey = :revisionKey " +
        "WHERE itemKey = :itemKey AND EXISTS (SELECT 1 FROM offline_downloads d WHERE d.itemKey = :itemKey " +
        "AND d.requestId = :requestId AND d.state = 'Downloading' AND d.stageName = :stageName " +
        "AND d.revisionKey = :revisionKey AND d.totalBytes = :sizeBytes AND d.downloadedBytes = :sizeBytes) " +
        "AND EXISTS (SELECT 1 FROM offline_pins p WHERE p.itemKey = :itemKey)")
    suspend fun publishIfCurrent(
        itemKey: String, requestId: String, stageName: String, revisionKey: String,
        fileName: String, sizeBytes: Long, sha256: String,
    ): Int

    @Query("UPDATE offline_downloads SET state = 'Complete', stageName = NULL, failureKind = NULL " +
        "WHERE itemKey = :itemKey AND requestId = :requestId AND state = 'Downloading' " +
        "AND stageName = :stageName AND revisionKey = :revisionKey AND totalBytes = :sizeBytes AND downloadedBytes = :sizeBytes")
    suspend fun markComplete(itemKey: String, requestId: String, stageName: String, revisionKey: String, sizeBytes: Long): Int

}

@Dao
internal interface OfflineDownloadDao : OfflineCollectionQueries, OfflineMediaQueries, OfflineTransferQueries {
    @Transaction
    suspend fun enqueue(media: OfflineMediaEntity, pin: OfflinePinEntity, requestId: String) {
        media.validateRequest(requestId)
        require(pin.itemKey == media.itemKey && pin.ownerKind.isNotBlank() && pin.ownerId.isNotBlank())
        if (insertMedia(media) == -1L) media.checkIdentity(checkNotNull(media(media.itemKey)))
        insertPin(pin)
        if (insertDownload(OfflineDownloadEntity(media.itemKey, requestId, OfflineDownloadState.Queued.name)) == -1L &&
            download(media.itemKey)?.state == OfflineDownloadState.Removing.name) {
            check(requeueIfRemoving(media.itemKey, requestId) == 1) { "Offline request identity must be renewed" }
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCollectionMedia(rows: List<OfflineMediaEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCollectionPins(rows: List<OfflinePinEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCollectionDownloads(rows: List<OfflineDownloadEntity>)

    @Query("SELECT * FROM offline_media WHERE itemKey IN (:keys)")
    suspend fun collectionMedia(keys: List<String>): List<OfflineMediaEntity>

    @Query("SELECT itemKey FROM offline_downloads WHERE itemKey IN (:keys) AND state = 'Removing'")
    suspend fun removingKeys(keys: List<String>): List<String>

    /** Persist the entire requested membership before any transfer is scheduled. */
    @Transaction
    suspend fun enqueueCollection(items: List<OfflineCollectionQueueItem>, ownerKind: String, ownerId: String) {
        require(items.isNotEmpty() && ownerKind in setOf("album", "playlist") && ownerId.isNotBlank())
        val unique = linkedMapOf<String, OfflineCollectionQueueItem>()
        for (item in items) {
            item.media.validateRequest(item.requestId)
            val first = unique.putIfAbsent(item.media.itemKey, item)
            if (first != null) item.media.checkIdentity(first.media)
        }
        // Reuse prepared inserts and bound the readback to one SQLite parameter batch.
        for (keys in unique.keys.chunked(500)) {
            insertCollectionMedia(keys.map { unique.getValue(it).media })
            val stored = collectionMedia(keys)
            check(stored.size == keys.size)
            for (row in stored) unique.getValue(row.itemKey).media.checkIdentity(row)
            insertCollectionPins(keys.map { OfflinePinEntity(it, ownerKind, ownerId) })
            insertCollectionDownloads(keys.map {
                OfflineDownloadEntity(it, unique.getValue(it).requestId, OfflineDownloadState.Queued.name)
            })
            for (key in removingKeys(keys)) {
                check(requeueIfRemoving(key, unique.getValue(key).requestId) == 1) {
                    "Offline request identity must be renewed"
                }
            }
        }
    }

    @Transaction
    suspend fun pauseAndGetRequest(itemKey: String): String? {
        if (pause(itemKey) != 1) return null
        return checkNotNull(download(itemKey)).requestId
    }

    // Verification can move Complete to Failed between the two conditional updates.
    @Transaction
    suspend fun queueTrackRetry(itemKey: String, requestId: String): Boolean {
        if (!hasNonCollectionPin(itemKey)) return false
        return queueRetry(itemKey, requestId) == 1 || queueRefresh(itemKey, requestId) == 1
    }

    @Transaction
    suspend fun publish(
        itemKey: String, requestId: String, stageName: String, revisionKey: String,
        fileName: String, sizeBytes: Long, sha256: String,
    ): OfflinePublishResult {
        val stageId = stageName.removeSuffix(".partial")
        require(stageName.endsWith(".partial") &&
            runCatching { UUID.fromString(stageId).toString() == stageId }.getOrDefault(false) &&
            fileName == "$stageId.media" && revisionKey.isNotBlank() &&
            sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' } && sizeBytes >= 0)
        val previous = media(itemKey)?.fileName
        if (publishIfCurrent(itemKey, requestId, stageName, revisionKey, fileName, sizeBytes, sha256) != 1) {
            return OfflinePublishResult(false, null)
        }
        check(markComplete(itemKey, requestId, stageName, revisionKey, sizeBytes) == 1)
        return OfflinePublishResult(true, previous)
    }

    @Query("UPDATE offline_downloads SET state = 'Removing' WHERE itemKey = :itemKey " +
        "AND NOT EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun markRemovingIfUnpinned(itemKey: String): Int

    /** File cleanup must wait for active readers before calling this final database step. */
    @Query("DELETE FROM offline_media WHERE itemKey = :itemKey " +
        "AND EXISTS (SELECT 1 FROM offline_downloads WHERE itemKey = :itemKey AND state = 'Removing') " +
        "AND NOT EXISTS (SELECT 1 FROM offline_pins WHERE itemKey = :itemKey)")
    suspend fun deleteUnpinned(itemKey: String): Int

    @Transaction
    suspend fun removePinWithResult(itemKey: String, ownerKind: String, ownerId: String): OfflinePinRemovalResult {
        if (deletePin(itemKey, ownerKind, ownerId) == 0) return OfflinePinRemovalResult(false, null)
        val lastPinRemoved = markRemovingIfUnpinned(itemKey) == 1
        return OfflinePinRemovalResult(true, if (lastPinRemoved) checkNotNull(download(itemKey)).requestId else null)
    }
}

private fun OfflineMediaEntity.validateRequest(requestId: String) {
    require(itemKey.isNotBlank() && sourceId.isNotBlank() && sourceScope.isNotBlank() && requestId.isNotBlank())
    require(if (serverItemId == null) relativePath.isNotBlank() else relativePath.isEmpty() && serverItemId.isNotBlank())
    require(fileName == null && sizeBytes == null && sha256 == null && revisionKey == null)
}

private fun OfflineMediaEntity.checkIdentity(existing: OfflineMediaEntity) {
    check(existing.sourceId == sourceId && existing.sourceScope == sourceScope &&
        existing.relativePath == relativePath && existing.serverItemId == serverItemId && existing.songId == songId) {
        "Offline item identity does not match the existing record"
    }
}
