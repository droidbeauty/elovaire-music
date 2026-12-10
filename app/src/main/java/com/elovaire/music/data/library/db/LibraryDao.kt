package elovaire.music.droidbeauty.app.data.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.IOException

internal class ServerScanChangedException(val checkpoint: ServerScanCheckpointEntity? = null) :
    IOException("Server listing changed during indexing")

@Dao
internal interface MediaMutationDao {
    @Query(
        "SELECT * FROM media_mutations " +
            "WHERE recoveryBackupPath IS NOT NULL OR status NOT IN ('Completed', 'Cancelled', 'Failed', 'NeedsRepair') " +
            "ORDER BY updatedAtMs ASC, mutationId ASC LIMIT :limit",
    )
    suspend fun recoverableMutations(limit: Int): List<LibraryMutationEntity>

    @Query(
        "SELECT COUNT(*) FROM media_mutations " +
            "WHERE recoveryBackupPath IS NOT NULL OR status NOT IN ('Completed', 'Cancelled', 'Failed', 'NeedsRepair')",
    )
    suspend fun recoverableMutationCount(): Int

    @Query(
        "SELECT * FROM media_mutations WHERE recoveryNetworkSourceFingerprint IS NULL AND " +
            "(recoveryBackupPath IS NOT NULL OR status NOT IN ('Completed', 'Cancelled', 'Failed', 'NeedsRepair')) " +
            "ORDER BY updatedAtMs ASC, mutationId ASC LIMIT :limit",
    )
    suspend fun recoverableLocalMutations(limit: Int): List<LibraryMutationEntity>

    @Query(
        "SELECT COUNT(*) FROM media_mutations WHERE recoveryNetworkSourceFingerprint IS NULL AND " +
            "(recoveryBackupPath IS NOT NULL OR status NOT IN ('Completed', 'Cancelled', 'Failed', 'NeedsRepair'))",
    )
    suspend fun recoverableLocalMutationCount(): Int

    @Query(
        "SELECT * FROM media_mutations WHERE recoveryNetworkSourceFingerprint IS NOT NULL " +
            "AND recoveryBackupPath IS NOT NULL ORDER BY updatedAtMs ASC, mutationId ASC LIMIT :limit",
    )
    suspend fun recoverableNetworkMutations(limit: Int): List<LibraryMutationEntity>

    @Transaction
    suspend fun recoverableLocalMutationBatch(limit: Int): RecoverableMutationBatch = RecoverableMutationBatch(
        totalCount = recoverableLocalMutationCount(),
        mutations = recoverableLocalMutations(limit),
    )

    @Transaction
    suspend fun recoverableMutationBatch(limit: Int): RecoverableMutationBatch = RecoverableMutationBatch(
        totalCount = recoverableMutationCount(),
        mutations = recoverableMutations(limit),
    )

    @Query("SELECT * FROM media_mutations WHERE mutationId = :mutationId")
    suspend fun mutation(mutationId: String): LibraryMutationEntity?

    @Query("SELECT mutationId FROM media_mutations WHERE uri = :uri AND recoveryBackupPath IS NOT NULL LIMIT 1")
    suspend fun mutationAwaitingFileRecovery(uri: String): String?

    @Upsert
    suspend fun upsertMutation(mutation: LibraryMutationEntity)
}

internal data class RecoverableMutationBatch(
    val totalCount: Int,
    val mutations: List<LibraryMutationEntity>,
)

@Dao
internal interface ServerLibraryQueries {
    @Query("SELECT * FROM server_library_tracks WHERE sourceId = :sourceId AND sourceScope = :sourceScope ORDER BY itemId")
    suspend fun serverLibraryTracks(sourceId: String, sourceScope: String): List<ServerLibraryTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServerLibraryTracks(entries: List<ServerLibraryTrackEntity>)

    @Query("DELETE FROM server_library_tracks WHERE sourceId = :sourceId")
    suspend fun deleteServerLibraryTracks(sourceId: String)

    @Query("""DELETE FROM server_library_tracks WHERE sourceId = :sourceId AND sourceScope = :sourceScope
        AND NOT EXISTS (SELECT 1 FROM server_scan_seen WHERE server_scan_seen.sourceId = :sourceId
            AND server_scan_seen.itemId = server_library_tracks.itemId AND server_scan_seen.verified = 1)""")
    suspend fun deleteUnseenServerLibraryTracks(sourceId: String, sourceScope: String)

    @Query("SELECT * FROM server_scan_checkpoints WHERE sourceId = :sourceId")
    suspend fun serverScanCheckpoint(sourceId: String): ServerScanCheckpointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putServerScanCheckpoint(checkpoint: ServerScanCheckpointEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertServerScanSeen(entries: List<ServerScanSeenEntity>): List<Long>

    @Query("UPDATE server_scan_seen SET verified = 1 WHERE sourceId = :sourceId AND bucketId = :bucketId AND verified = 0 AND itemId IN (:itemIds)")
    suspend fun verifyServerScanSeen(sourceId: String, bucketId: String, itemIds: List<String>): Int

    @Query("SELECT COUNT(*) FROM server_scan_seen WHERE sourceId = :sourceId AND verified = 0")
    suspend fun unverifiedServerScanCount(sourceId: String): Int

    @Query("DELETE FROM server_scan_seen WHERE sourceId = :sourceId")
    suspend fun deleteServerScanSeen(sourceId: String)

    @Query("DELETE FROM server_scan_checkpoints WHERE sourceId = :sourceId")
    suspend fun deleteServerScanCheckpoint(sourceId: String)
}

@Dao
internal interface NetworkInventoryQueries {
    @Query("SELECT * FROM network_inventory WHERE sourceId = :sourceId ORDER BY relativePath ASC")
    suspend fun networkInventory(sourceId: String): List<NetworkInventoryEntity>

    @Query("SELECT * FROM network_inventory WHERE sourceId = :sourceId AND relativePath IN (:paths)")
    suspend fun networkInventoryByPaths(sourceId: String, paths: List<String>): List<NetworkInventoryEntity>

    @Query("SELECT * FROM network_inventory WHERE sourceId = :sourceId AND metadataResolved = 0 AND lastSeenGeneration >= 0 AND relativePath > :afterPath ORDER BY relativePath LIMIT :limit")
    suspend fun unresolvedNetworkInventory(sourceId: String, afterPath: String, limit: Int): List<NetworkInventoryEntity>

    @Query("SELECT * FROM network_inventory_sources WHERE sourceId = :sourceId")
    suspend fun networkInventorySource(sourceId: String): NetworkInventorySourceEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM network_inventory WHERE sourceId = :sourceId)")
    suspend fun hasNetworkInventory(sourceId: String): Boolean

    @Query("UPDATE network_inventory_sources SET generation = generation + 1 " +
        "WHERE sourceId = :sourceId AND locationFingerprint = :fingerprint AND generation < 9223372036854775807")
    suspend fun advanceNetworkInventoryGeneration(sourceId: String, fingerprint: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNetworkInventory(entries: List<NetworkInventoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNetworkInventorySource(source: NetworkInventorySourceEntity)

    @Query("UPDATE network_inventory_sources SET generation = generation + 1, committedAtMs = :committedAtMs, " +
        "availability = :availability WHERE sourceId = :sourceId AND locationFingerprint = :locationFingerprint " +
        "AND generation < 9223372036854775807")
    suspend fun refreshNetworkInventorySource(
        sourceId: String,
        committedAtMs: Long,
        availability: String,
        locationFingerprint: String,
    ): Int

    @Query("UPDATE network_inventory_sources SET generation = generation + 1, committedAtMs = 0 WHERE sourceId = :sourceId " +
        "AND locationFingerprint = :fingerprint AND generation = :generation AND committedAtMs = :committedAtMs " +
        "AND generation < 9223372036854775807")
    suspend fun invalidateNetworkInventoryFreshness(
        sourceId: String, fingerprint: String, generation: Long, committedAtMs: Long,
    ): Int

    @Query("DELETE FROM network_inventory WHERE sourceId = :sourceId AND lastSeenGeneration != :generation")
    suspend fun deleteUnseenNetworkInventory(sourceId: String, generation: Long)

    @Query("UPDATE network_inventory SET lastSeenGeneration = -1 WHERE sourceId = :sourceId")
    suspend fun markNetworkInventoryUnseen(sourceId: String)

    @Query("DELETE FROM network_inventory WHERE sourceId = :sourceId AND lastSeenGeneration = -1 " +
        "AND (:root = '' OR substr(relativePath, 1, length(:root) + 1) = :root || '/')")
    suspend fun deleteCheckpointUnseenNetworkInventory(sourceId: String, root: String)

    @Query("DELETE FROM network_inventory WHERE sourceId = :sourceId")
    suspend fun deleteNetworkInventory(sourceId: String)

    @Query("DELETE FROM network_inventory_sources WHERE sourceId = :sourceId")
    suspend fun deleteNetworkInventorySource(sourceId: String)

}

@Dao
internal interface NetworkScanQueries {
    @Query("SELECT * FROM network_scan_epochs WHERE sourceId = :sourceId")
    suspend fun networkScanEpoch(sourceId: String): NetworkScanEpochEntity?

    @Query("SELECT * FROM network_scan_directories WHERE sourceId = :sourceId AND complete = 0 ORDER BY depth, path LIMIT 1")
    suspend fun nextNetworkScanDirectory(sourceId: String): NetworkScanDirectoryEntity?

    @Query("SELECT * FROM network_scan_directories WHERE sourceId = :sourceId AND path = :path")
    suspend fun networkScanDirectory(sourceId: String, path: String): NetworkScanDirectoryEntity?

    @Query("DELETE FROM network_scan_directories WHERE sourceId = :sourceId")
    suspend fun deleteNetworkScanDirectories(sourceId: String)

    @Query("DELETE FROM network_scan_epochs WHERE sourceId = :sourceId")
    suspend fun deleteNetworkScanEpoch(sourceId: String)

    @Transaction
    suspend fun discardNetworkScan(sourceId: String) {
        deleteNetworkScanDirectories(sourceId)
        deleteNetworkScanEpoch(sourceId)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putNetworkScanEpoch(epoch: NetworkScanEpochEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addNetworkScanDirectories(directories: List<NetworkScanDirectoryEntity>)

    @Query("UPDATE network_scan_directories SET complete = 1 WHERE sourceId = :sourceId AND path = :path AND complete = 0")
    suspend fun completeNetworkScanDirectory(sourceId: String, path: String): Int

    @Query("SELECT :nextPath > :previousPath COLLATE BINARY")
    suspend fun networkPathFollows(nextPath: String, previousPath: String): Boolean

}

@Dao
internal interface NetworkInventoryDao : NetworkInventoryQueries, NetworkScanQueries, ServerLibraryQueries {
    @Transaction
    suspend fun networkInventorySnapshot(sourceId: String): Pair<NetworkInventorySourceEntity?, List<NetworkInventoryEntity>> =
        networkInventorySource(sourceId) to networkInventory(sourceId)

    @Query(
        "UPDATE network_inventory SET title = :title, artist = :artist, album = :album, albumArtist = :albumArtist, " +
            "releaseYear = :releaseYear, genre = :genre, trackNumber = :trackNumber, discNumber = :discNumber, " +
            "description = :description, metadataResolved = 0 WHERE sourceId = :sourceId AND relativePath = :path " +
            "AND songId = :songId AND EXISTS (SELECT 1 FROM network_inventory_sources WHERE sourceId = :sourceId " +
            "AND locationFingerprint = :fingerprint)",
    )
    suspend fun updateVerifiedNetworkTags(
        sourceId: String,
        path: String,
        songId: Long,
        fingerprint: String,
        title: String,
        artist: String,
        album: String,
        albumArtist: String?,
        releaseYear: Int?,
        genre: String,
        trackNumber: Int,
        discNumber: Int,
        description: String?,
    ): Int

    @Transaction
    suspend fun updateVerifiedNetworkTagsBatch(
        sourceId: String,
        fingerprint: String,
        entries: List<Pair<String, Song>>,
    ) {
        var updated = 0
        entries.forEach { (path, song) ->
            updated += updateVerifiedNetworkTags(
                sourceId, path, song.id, fingerprint, song.title, song.artist, song.album,
                song.albumArtist, song.releaseYear, song.genre, song.trackNumber, song.discNumber,
                song.description,
            )
        }
        if (updated > 0) check(advanceNetworkInventoryGeneration(sourceId, fingerprint) == 1)
    }

    @Transaction
    suspend fun removeNetworkInventory(sourceId: String) {
        deleteServerScanSeen(sourceId)
        deleteServerScanCheckpoint(sourceId)
        deleteServerLibraryTracks(sourceId)
        deleteNetworkScanDirectories(sourceId)
        deleteNetworkScanEpoch(sourceId)
        deleteNetworkInventory(sourceId)
        deleteNetworkInventorySource(sourceId)
    }

    @Transaction
    suspend fun resetServerScan(sourceId: String, expected: ServerScanCheckpointEntity?, checkpoint: ServerScanCheckpointEntity?): Boolean {
        if (serverScanCheckpoint(sourceId) != expected) return false
        deleteServerScanSeen(sourceId)
        deleteServerScanCheckpoint(sourceId)
        if (checkpoint != null) putServerScanCheckpoint(checkpoint)
        return true
    }

    @Transaction
    suspend fun commitServerScanPage(
        expected: ServerScanCheckpointEntity,
        next: ServerScanCheckpointEntity,
        itemIds: List<String>,
        entries: List<ServerLibraryTrackEntity>,
    ) {
        if (serverScanCheckpoint(expected.sourceId) != expected || itemIds.size != itemIds.distinct().size) {
            throw ServerScanChangedException(expected)
        }
        if (expected.phase == 0) {
            if (insertServerScanSeen(itemIds.map { ServerScanSeenEntity(expected.sourceId, expected.bucketId, it) }).any { it == -1L }) {
                throw ServerScanChangedException(expected)
            }
        } else if (itemIds.isNotEmpty() && verifyServerScanSeen(expected.sourceId, expected.bucketId, itemIds) != itemIds.size) {
            throw ServerScanChangedException(expected)
        }
        upsertServerLibraryTracks(entries)
        putServerScanCheckpoint(next)
    }

    @Transaction
    suspend fun finishServerScan(expected: ServerScanCheckpointEntity, nowMs: Long) {
        if (serverScanCheckpoint(expected.sourceId) != expected || unverifiedServerScanCount(expected.sourceId) != 0) {
            throw ServerScanChangedException(expected)
        }
        val previous = networkInventorySource(expected.sourceId)
        val generation = previous?.generation ?: 0L
        check(generation < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        deleteUnseenServerLibraryTracks(expected.sourceId, expected.scope)
        upsertNetworkInventorySource(NetworkInventorySourceEntity(expected.sourceId, generation + 1, nowMs,
            "Available", expected.scope))
        deleteServerScanSeen(expected.sourceId)
        deleteServerScanCheckpoint(expected.sourceId)
    }

    @Transaction
    suspend fun beginNetworkScan(epoch: NetworkScanEpochEntity, root: NetworkScanDirectoryEntity): Boolean {
        require(root.sourceId == epoch.sourceId && root.depth == 0 && !root.complete)
        require((epoch.inventoryGeneration == null) == (epoch.inventoryCommittedAtMs == null))
        val current = networkInventorySource(epoch.sourceId)
        if (epoch.inventoryGeneration == null) {
            if (current != null || hasNetworkInventory(epoch.sourceId)) return false
        } else if (current == null || current.locationFingerprint != epoch.locationFingerprint ||
            current.generation != epoch.inventoryGeneration || current.committedAtMs != epoch.inventoryCommittedAtMs) return false
        deleteNetworkScanDirectories(epoch.sourceId)
        markNetworkInventoryUnseen(epoch.sourceId)
        putNetworkScanEpoch(epoch)
        addNetworkScanDirectories(listOf(root))
        return true
    }

    /** Complete only after the caller has verified an uninterrupted authoritative traversal. */
    @Transaction
    suspend fun finishNetworkScan(epoch: NetworkScanEpochEntity, root: String, nowMs: Long): Boolean {
        if (nowMs <= 0L || networkScanEpoch(epoch.sourceId) != epoch || epoch.metadataAfterPath != null ||
            nextNetworkScanDirectory(epoch.sourceId) != null) return false
        val current = networkInventorySource(epoch.sourceId) ?: return false
        if (current.locationFingerprint != epoch.locationFingerprint || current.generation != epoch.inventoryGeneration ||
            current.committedAtMs != epoch.inventoryCommittedAtMs || current.committedAtMs != 0L) return false
        check(current.generation < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        deleteCheckpointUnseenNetworkInventory(epoch.sourceId, root)
        upsertNetworkInventorySource(current.copy(generation = current.generation + 1L, committedAtMs = nowMs))
        deleteNetworkScanDirectories(epoch.sourceId)
        deleteNetworkScanEpoch(epoch.sourceId)
        return true
    }

    /** Publish one complete directory and its frontier together; unseen inventory is retained. */
    @Transaction
    suspend fun commitNetworkScanDirectory(
        epoch: NetworkScanEpochEntity,
        directory: NetworkScanDirectoryEntity,
        children: List<NetworkScanDirectoryEntity>,
        entries: List<NetworkInventoryEntity>,
    ): Boolean {
        if (networkScanEpoch(epoch.sourceId) != epoch || epoch.metadataAfterPath != null || directory.sourceId != epoch.sourceId || directory.complete ||
            networkScanDirectory(epoch.sourceId, directory.path) != directory) return false
        val current = networkInventorySource(epoch.sourceId)
        if (epoch.inventoryGeneration == null) {
            if (current != null || hasNetworkInventory(epoch.sourceId)) return false
        } else if (current == null || current.locationFingerprint != epoch.locationFingerprint ||
            current.generation != epoch.inventoryGeneration || current.committedAtMs != epoch.inventoryCommittedAtMs) return false
        val previous = epoch.inventoryGeneration ?: 0L
        check(previous < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        val generation = previous + 1L
        require(directory.depth in 0 until Int.MAX_VALUE)
        require(entries.all { it.sourceId == epoch.sourceId && it.lastSeenGeneration == generation &&
            it.relativePath.substringBeforeLast('/', "") == directory.path })
        require(children.all { it.sourceId == epoch.sourceId && !it.complete && it.depth == directory.depth + 1 &&
            it.path.substringBeforeLast('/', "") == directory.path && it.path != directory.path })
        if (entries.isNotEmpty()) upsertNetworkInventory(entries)
        upsertNetworkInventorySource(NetworkInventorySourceEntity(epoch.sourceId, generation, 0L, "Available", epoch.locationFingerprint))
        addNetworkScanDirectories(children)
        check(completeNetworkScanDirectory(epoch.sourceId, directory.path) == 1)
        putNetworkScanEpoch(epoch.copy(inventoryGeneration = generation, inventoryCommittedAtMs = 0L))
        return true
    }

    /** Enrich entries without granting authority to delete anything omitted by a partial crawl. */
    @Transaction
    suspend fun commitNetworkScanMetadata(epoch: NetworkScanEpochEntity, nextPath: String?, entries: List<NetworkInventoryEntity>): Boolean {
        if (networkScanEpoch(epoch.sourceId) != epoch || nextNetworkScanDirectory(epoch.sourceId) != null) return false
        require(nextPath == null || networkPathFollows(nextPath, epoch.metadataAfterPath.orEmpty()))
        val current = networkInventorySource(epoch.sourceId) ?: return false
        if (current.locationFingerprint != epoch.locationFingerprint || current.generation != epoch.inventoryGeneration ||
            current.committedAtMs != epoch.inventoryCommittedAtMs || current.committedAtMs != 0L) return false
        val generation = if (entries.isEmpty()) current.generation else {
            check(current.generation < Long.MAX_VALUE) { "Network inventory generation exhausted" }
            val next = current.generation + 1L
            require(entries.all { it.sourceId == epoch.sourceId && it.lastSeenGeneration == next })
            upsertNetworkInventory(entries)
            upsertNetworkInventorySource(current.copy(generation = next, committedAtMs = 0L))
            next
        }
        putNetworkScanEpoch(epoch.copy(inventoryGeneration = generation, inventoryCommittedAtMs = 0L, metadataAfterPath = nextPath))
        return true
    }

    @Transaction
    suspend fun replaceNetworkInventory(
        source: NetworkInventorySourceEntity,
        entries: List<NetworkInventoryEntity>,
    ) {
        if (entries.isNotEmpty()) upsertNetworkInventory(entries)
        deleteUnseenNetworkInventory(source.sourceId, source.generation)
        upsertNetworkInventorySource(source)
    }

    /** Import a legacy cache only if no newer inventory has appeared. */
    @Transaction
    suspend fun importLegacyNetworkInventory(
        source: NetworkInventorySourceEntity,
        entries: List<NetworkInventoryEntity>,
    ): Boolean {
        if (networkInventorySource(source.sourceId) != null || hasNetworkInventory(source.sourceId)) return false
        require(entries.all { it.sourceId == source.sourceId && it.lastSeenGeneration == source.generation })
        if (entries.isNotEmpty()) upsertNetworkInventory(entries)
        upsertNetworkInventorySource(source)
        return true
    }

    /** Add observed entries without treating any unseen path as deleted. */
    @Transaction
    suspend fun mergePartialNetworkInventory(
        source: NetworkInventorySourceEntity,
        expectedGeneration: Long?,
        expectedCommittedAtMs: Long?,
        entries: List<NetworkInventoryEntity>,
    ): Boolean {
        val current = networkInventorySource(source.sourceId)
        if (expectedGeneration == null) {
            if (current != null || hasNetworkInventory(source.sourceId)) return false
        } else if (current == null || current.locationFingerprint != source.locationFingerprint ||
            current.generation != expectedGeneration || current.committedAtMs != expectedCommittedAtMs) {
            return false
        }
        require((expectedGeneration ?: 0L) < Long.MAX_VALUE && source.generation == (expectedGeneration ?: 0L) + 1L)
        require(source.committedAtMs == 0L && entries.all { it.sourceId == source.sourceId && it.lastSeenGeneration == source.generation })
        if (entries.isNotEmpty()) upsertNetworkInventory(entries)
        upsertNetworkInventorySource(source)
        return true
    }
}
