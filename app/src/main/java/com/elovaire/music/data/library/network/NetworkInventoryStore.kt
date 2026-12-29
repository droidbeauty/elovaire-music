package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.Uri
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventoryDao
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventoryEntity
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventorySourceEntity
import elovaire.music.droidbeauty.app.data.library.db.NetworkScanEpochEntity
import elovaire.music.droidbeauty.app.data.library.db.NetworkScanDirectoryEntity
import elovaire.music.droidbeauty.app.data.library.db.ServerLibraryTrackEntity
import elovaire.music.droidbeauty.app.data.library.db.ServerScanCheckpointEntity
import elovaire.music.droidbeauty.app.platform.readBytesBounded
import elovaire.music.droidbeauty.app.data.library.AudioMediaKindClassifier
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class NetworkInventoryFreshnessToken(val generation: Long, val committedAtMs: Long)
internal data class NetworkInventorySnapshot(
    val entries: List<NetworkInventoryEntry>,
    val token: NetworkInventoryFreshnessToken?,
)

/** Durable, source-scoped listing state. A committed generation is authoritative only after listing succeeds. */
internal class NetworkInventoryStore(
    context: Context,
    private val dao: NetworkInventoryDao,
    sourceStore: NetworkLibrarySourceStore? = null,
) {
    private val legacyMigration = LegacyNetworkInventoryMigration(context, dao, sourceStore)
    val serverLibrary = ServerLibraryInventory(dao)

    suspend fun load(source: NetworkLibrarySource): List<NetworkInventoryEntry> = loadSnapshot(source).entries

    suspend fun loadSnapshot(source: NetworkLibrarySource): NetworkInventorySnapshot {
        legacyMigration.migrateLegacyCache(source)
        val (state, entries) = dao.networkInventorySnapshot(source.id)
        if (state == null || state.locationFingerprint != NetworkSourceIdentity.locationFingerprint(source)) {
            return NetworkInventorySnapshot(emptyList(), null)
        }
        return NetworkInventorySnapshot(entries.map { it.toInventoryEntry(source) },
            NetworkInventoryFreshnessToken(state.generation, state.committedAtMs))
    }

    suspend fun hasFreshListing(source: NetworkLibrarySource, nowMs: Long): Boolean {
        return isFresh(freshnessToken(source), nowMs)
    }

    fun isFresh(token: NetworkInventoryFreshnessToken?, nowMs: Long): Boolean =
        token != null && token.committedAtMs > 0L && nowMs >= token.committedAtMs &&
            nowMs - token.committedAtMs <= FRESHNESS_WINDOW_MS

    suspend fun freshnessToken(source: NetworkLibrarySource): NetworkInventoryFreshnessToken? {
        val state = dao.networkInventorySource(source.id) ?: return null
        if (state.locationFingerprint != NetworkSourceIdentity.locationFingerprint(source)) return null
        return NetworkInventoryFreshnessToken(state.generation, state.committedAtMs)
    }

    suspend fun invalidateFreshness(source: NetworkLibrarySource, token: NetworkInventoryFreshnessToken?) {
        if (token == null) return
        dao.invalidateNetworkInventoryFreshness(source.id, NetworkSourceIdentity.locationFingerprint(source),
            token.generation, token.committedAtMs)
    }

    suspend fun retainPartial(
        source: NetworkLibrarySource,
        token: NetworkInventoryFreshnessToken?,
        entries: List<NetworkInventoryEntry>,
    ): Boolean {
        val previousGeneration = token?.generation ?: 0L
        check(previousGeneration < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        val generation = previousGeneration + 1L
        return dao.mergePartialNetworkInventory(
            source = NetworkInventorySourceEntity(source.id, generation, 0L, NetworkAvailability.Available.name,
                NetworkSourceIdentity.locationFingerprint(source)),
            expectedGeneration = token?.generation,
            expectedCommittedAtMs = token?.committedAtMs,
            entries = entries.map { it.toEntity(source.id, generation) },
        )
    }

    suspend fun scanEpoch(sourceId: String): NetworkScanEpochEntity? = dao.networkScanEpoch(sourceId)

    suspend fun loadPaths(source: NetworkLibrarySource, paths: List<String>): List<NetworkInventoryEntry> =
        paths.chunked(400).flatMap { batch -> dao.networkInventoryByPaths(source.id, batch) }
            .map { it.toInventoryEntry(source) }

    suspend fun unresolvedAfter(source: NetworkLibrarySource, path: String, limit: Int): List<NetworkInventoryEntry> =
        dao.unresolvedNetworkInventory(source.id, path, limit).map { it.toInventoryEntry(source) }

    suspend fun commitScanMetadata(epoch: NetworkScanEpochEntity, nextPath: String?, entries: List<NetworkInventoryEntry>): Boolean {
        val previous = checkNotNull(epoch.inventoryGeneration)
        if (entries.isNotEmpty()) check(previous < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        return dao.commitNetworkScanMetadata(epoch, nextPath, entries.map { it.toEntity(epoch.sourceId, previous + 1L) })
    }

    suspend fun nextScanDirectory(sourceId: String): NetworkScanDirectoryEntity? = dao.nextNetworkScanDirectory(sourceId)

    suspend fun beginScan(source: NetworkLibrarySource, token: NetworkInventoryFreshnessToken?): NetworkScanEpochEntity? {
        val root = NetworkPathPolicy.validateRelativePath(source.shareOrPath) ?: return null
        val epoch = NetworkScanEpochEntity(source.id, UUID.randomUUID().toString(),
            NetworkSourceIdentity.configurationFingerprint(source), NetworkSourceIdentity.locationFingerprint(source),
            token?.generation, token?.committedAtMs)
        return epoch.takeIf { dao.beginNetworkScan(it, NetworkScanDirectoryEntity(source.id, root, 0, false)) }
    }

    suspend fun commitScanDirectory(
        epoch: NetworkScanEpochEntity,
        directory: NetworkScanDirectoryEntity,
        children: List<NetworkDirectoryChild>,
        entries: List<NetworkInventoryEntry>,
    ): Boolean {
        val previous = epoch.inventoryGeneration ?: 0L
        check(previous < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        check(directory.depth in 0 until Int.MAX_VALUE) { "Network directory depth exhausted" }
        val generation = previous + 1L
        return dao.commitNetworkScanDirectory(epoch, directory,
            children.filter(NetworkDirectoryChild::canDescend).map {
                NetworkScanDirectoryEntity(epoch.sourceId, it.entry.path, directory.depth + 1, false)
            }, entries.map { it.toEntity(epoch.sourceId, generation) })
    }

    suspend fun discardScan(sourceId: String) = dao.discardNetworkScan(sourceId)

    suspend fun finishScan(source: NetworkLibrarySource, epoch: NetworkScanEpochEntity, nowMs: Long): Boolean {
        val root = NetworkPathPolicy.validateRelativePath(source.shareOrPath) ?: return false
        return dao.finishNetworkScan(epoch, root, nowMs)
    }

    suspend fun replace(
        source: NetworkLibrarySource,
        entries: List<NetworkInventoryEntry>,
        availability: NetworkAvailability,
        nowMs: Long,
    ) {
        val previous = dao.networkInventorySource(source.id)
        val previousGeneration = previous?.generation ?: 0L
        check(previousGeneration < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        val generation = previousGeneration + 1L
        dao.replaceNetworkInventory(
            source = NetworkInventorySourceEntity(
                sourceId = source.id,
                generation = generation,
                committedAtMs = nowMs,
                availability = availability.name,
                locationFingerprint = NetworkSourceIdentity.locationFingerprint(source),
            ),
            entries = entries.map { it.toEntity(source.id, generation) },
        )
    }

    suspend fun refresh(source: NetworkLibrarySource, availability: NetworkAvailability, nowMs: Long) {
        check(dao.refreshNetworkInventorySource(
            sourceId = source.id,
            committedAtMs = nowMs,
            availability = availability.name,
            locationFingerprint = NetworkSourceIdentity.locationFingerprint(source),
        ) == 1) { "Network inventory changed before refresh" }
    }

    suspend fun applyVerifiedTags(source: NetworkLibrarySource, songs: List<Song>, isCurrent: () -> Boolean = { true }) {
        val context = currentCoroutineContext()
        val entries = songs.mapIndexedNotNull { index, song ->
            if (index % 128 == 0) context.ensureActive()
            if (!NetworkResourceUri.isNetworkUri(song.uri) || NetworkResourceUri.sourceId(song.uri) != source.id) {
                null
            } else {
                NetworkResourceUri.path(song.uri)?.let { it to song }
            }
        }
        if (entries.isEmpty()) return
        OfflineItemCoordination.withSource(source.id) {
            if (isCurrent()) dao.updateVerifiedNetworkTagsBatch(source.id, NetworkSourceIdentity.locationFingerprint(source), entries)
        }
    }

    suspend fun remove(sourceId: String) {
        dao.removeNetworkInventory(sourceId)
    }

    private companion object {
        const val FRESHNESS_WINDOW_MS = 15 * 60 * 1_000L
    }
}

internal class ServerLibraryInventory(private val dao: NetworkInventoryDao) {
    suspend fun load(source: NetworkLibrarySource): List<ServerLibraryTrackEntity> =
        dao.serverLibraryTracks(source.id, serverInventoryScope(source))

    suspend fun generation(source: NetworkLibrarySource): Long = dao.networkInventorySource(source.id)
        ?.takeIf { it.locationFingerprint == serverInventoryScope(source) }?.generation ?: 0L

    suspend fun merge(source: NetworkLibrarySource, tracks: List<RemoteMusicTrack>) {
        val scope = serverInventoryScope(source)
        dao.upsertServerLibraryTracks(tracks.map { it.toEntity(source.id, scope) })
    }

    suspend fun checkpoint(source: NetworkLibrarySource): ServerScanCheckpointEntity? = dao.serverScanCheckpoint(source.id)

    suspend fun startCheckpoint(source: NetworkLibrarySource, expected: ServerScanCheckpointEntity?,
        bucketId: String = "", librarySetHash: String? = null) {
        if (!dao.resetServerScan(source.id, expected, ServerScanCheckpointEntity(source.id, UUID.randomUUID().toString(), serverInventoryScope(source), 0, 0,
                bucketId, librarySetHash, null, null, null))) throw elovaire.music.droidbeauty.app.data.library.db.ServerScanChangedException()
    }

    suspend fun clearCheckpoint(expected: ServerScanCheckpointEntity) {
        dao.resetServerScan(expected.sourceId, expected, null)
    }

    suspend fun commitPage(source: NetworkLibrarySource, expected: ServerScanCheckpointEntity,
        next: ServerScanCheckpointEntity, ids: List<String>, tracks: List<RemoteMusicTrack>) {
        val scope = serverInventoryScope(source)
        dao.commitServerScanPage(expected, next, ids, tracks.map { it.toEntity(source.id, scope) })
    }

    suspend fun finishCheckpoint(expected: ServerScanCheckpointEntity, nowMs: Long) = dao.finishServerScan(expected, nowMs)

    suspend fun hasFreshWalk(source: NetworkLibrarySource, nowMs: Long): Boolean {
        val state = dao.networkInventorySource(source.id) ?: return false
        return state.locationFingerprint == serverInventoryScope(source) && state.committedAtMs > 0L &&
            nowMs >= state.committedAtMs && nowMs - state.committedAtMs <= SERVER_WALK_FRESHNESS_MS
    }

    suspend fun recordWalk(source: NetworkLibrarySource, nowMs: Long) {
        val previous = dao.networkInventorySource(source.id)
        val generation = previous?.generation ?: 0L
        check(generation < Long.MAX_VALUE) { "Network inventory generation exhausted" }
        dao.upsertNetworkInventorySource(NetworkInventorySourceEntity(source.id, generation + 1, nowMs,
            NetworkAvailability.Available.name, serverInventoryScope(source)))
    }

    suspend fun invalidateWalk(source: NetworkLibrarySource) {
        val previous = dao.networkInventorySource(source.id) ?: return
        if (previous.locationFingerprint == serverInventoryScope(source)) {
            dao.invalidateNetworkInventoryFreshness(source.id, previous.locationFingerprint,
                previous.generation, previous.committedAtMs)
        }
    }
}

private fun RemoteMusicTrack.toEntity(sourceId: String, scope: String) = ServerLibraryTrackEntity(
    sourceId, id, scope, albumId, title, artist, album, durationMs, trackNumber, artworkId,
    releaseYear, genre, discNumber, audioFormat, albumArtist,
)

private const val SERVER_WALK_FRESHNESS_MS = 15 * 60 * 1_000L

internal fun serverInventoryScope(source: NetworkLibrarySource): String {
    val account = OfflineMediaIdentity.sourceScope(source)
    val library = source.serverLibraryId ?: return account
    return networkFingerprint(listOf(account, library).joinToString("") { "${it.length}:$it" })
}

private class LegacyNetworkInventoryMigration(
    context: Context,
    private val dao: NetworkInventoryDao,
    private val sourceStore: NetworkLibrarySourceStore?,
) {
    private val appContext = context.applicationContext
    private val legacyCacheFile by lazy(LazyThreadSafetyMode.NONE) {
        appContext.filesDir.resolve("network_library_cache_v1.json")
    }
    private var legacyRootLoaded = false
    private var legacyRoot: JSONObject? = null
    private val legacyMigrationLock = Mutex()

    suspend fun migrateLegacyCache(source: NetworkLibrarySource) {
        if (!legacyCacheFile.isFile) return
        legacyMigrationLock.withLock {
            if (!legacyCacheFile.isFile) return@withLock
            val sources = sourceStore?.sources?.value
                ?.plus(source)
                ?.distinctBy(NetworkLibrarySource::id)
                ?: listOf(source)
            for (candidate in sources) migrateLegacyCacheForSource(candidate)
            if (sourceStore != null && legacyCacheFile.delete()) {
                legacyRoot = null
                legacyRootLoaded = true
            }
        }
    }

    private suspend fun migrateLegacyCacheForSource(source: NetworkLibrarySource) {
        if (dao.networkInventorySource(source.id) != null) return
        val entries = legacyEntries(source)
        if (entries.isEmpty()) return
        val committedAtMs = legacyRoot
            ?.optJSONObject("lastSuccessfulScan")
            ?.optLong(source.id, 0L)
            ?.takeIf { it > 0L }
            ?: 0L
        dao.importLegacyNetworkInventory(
            source = NetworkInventorySourceEntity(
                sourceId = source.id,
                generation = 1L,
                committedAtMs = committedAtMs,
                availability = NetworkAvailability.Available.name,
                locationFingerprint = NetworkSourceIdentity.locationFingerprint(source),
            ),
            entries = entries.map { it.toEntity(source.id, 1L) },
        )
    }

    private fun legacyEntries(source: NetworkLibrarySource): List<NetworkInventoryEntry> {
        if (!legacyRootLoaded) {
            legacyRootLoaded = true
            legacyRoot = runCatching {
                if (!legacyCacheFile.isFile || !isLegacyNetworkInventoryCacheWithinLimit(legacyCacheFile.length())) {
                    return@runCatching null
                }
                JSONObject(
                    legacyCacheFile.inputStream().use { input ->
                        input.readBytesBounded(MAX_LEGACY_NETWORK_INVENTORY_CACHE_BYTES.toInt())
                            .toString(Charsets.UTF_8)
                    },
                )
            }.getOrNull()
        }
        val songs = legacyRoot?.optJSONObject("sources")?.optJSONArray(source.id) ?: return emptyList()
        return buildList {
            repeat(songs.length()) { index ->
                val item = songs.optJSONObject(index) ?: return@repeat
                val uri = runCatching { Uri.parse(item.optString("uri")) }.getOrNull() ?: return@repeat
                val path = NetworkResourceUri.path(uri)
                    ?: item.optString("libraryPath")
                        .removePrefix("network/${source.id}/")
                        .takeIf(String::isNotBlank)
                    ?: return@repeat
                if (!NetworkResourceUri.isNetworkUri(uri) || NetworkResourceUri.sourceId(uri) != source.id) return@repeat
                val normalizedPath = NetworkPathPolicy.normalizeRelativePath(path)
                val song = Song(
                    id = item.optLong("id"),
                    title = item.optString("title"),
                    isExplicit = false,
                    artist = item.optString("artist"),
                    album = item.optString("album"),
                    releaseYear = null,
                    genre = item.optString("genre", "Unknown Genre"),
                    audioFormat = item.optString("audioFormat"),
                    audioQuality = null,
                    fileName = item.optString("fileName").ifBlank { normalizedPath.substringAfterLast('/') },
                    albumId = item.optLong("albumId"),
                    durationMs = item.optLong("durationMs"),
                    trackNumber = item.optInt("trackNumber"),
                    discNumber = item.optInt("discNumber", 1),
                    dateAddedSeconds = item.optLong("dateAddedSeconds"),
                    dateModifiedSeconds = item.optLong("dateModifiedSeconds").takeIf { it > 0L },
                    libraryPath = "network/${source.id}/$normalizedPath",
                    uri = NetworkResourceUri.create(source.id, normalizedPath),
                    artUri = item.optString("artUri").takeIf(String::isNotBlank)?.let(Uri::parse),
                    metadataResolved = item.optBoolean("metadataResolved", true),
                    albumArtist = item.optString("albumArtist").takeIf(String::isNotBlank),
                    volumeNormalization = null,
                    mediaKind = AudioMediaKindClassifier.classify(
                        isAudiobook = null,
                        extension = normalizedPath.substringAfterLast('.', ""),
                        relativePath = normalizedPath,
                        absolutePath = null,
                    ),
                )
                if (song.id != 0L) {
                    add(
                        NetworkInventoryEntry(
                            entry = NetworkFileEntry(path = normalizedPath, isDirectory = false),
                            song = song,
                        ),
                    )
                }
            }
        }
    }
}

internal fun isLegacyNetworkInventoryCacheWithinLimit(sizeBytes: Long): Boolean =
    sizeBytes in 1L..MAX_LEGACY_NETWORK_INVENTORY_CACHE_BYTES

private const val MAX_LEGACY_NETWORK_INVENTORY_CACHE_BYTES = 16L * 1024L * 1024L

internal data class NetworkInventoryEntry(
    val entry: NetworkFileEntry,
    val song: Song,
) {
    fun hasSameRevision(other: NetworkFileEntry): Boolean {
        val hasStrongRevision = entry.modifiedAtMs != null || !entry.etag.isNullOrBlank()
        return hasStrongRevision &&
            entry.sizeBytes == other.sizeBytes &&
            entry.modifiedAtMs == other.modifiedAtMs &&
            entry.etag == other.etag
    }

    internal fun toEntity(sourceId: String, generation: Long): NetworkInventoryEntity {
        return NetworkInventoryEntity(
            sourceId = sourceId,
            relativePath = entry.path,
            sizeBytes = entry.sizeBytes,
            modifiedAtMs = entry.modifiedAtMs,
            etag = entry.etag,
            contentType = entry.contentType,
            sourceEntryId = entry.sourceEntryId,
            songId = song.id,
            albumId = song.albumId,
            title = song.title,
            artist = song.artist,
            album = song.album,
            albumArtist = song.albumArtist,
            releaseYear = song.releaseYear,
            genre = song.genre,
            audioFormat = song.audioFormat,
            audioQuality = song.audioQuality,
            durationMs = song.durationMs,
            trackNumber = song.trackNumber,
            discNumber = song.discNumber,
            dateAddedSeconds = song.dateAddedSeconds,
            dateModifiedSeconds = song.dateModifiedSeconds,
            metadataResolved = song.metadataResolved,
            artUri = song.artUri?.toString(),
            mediaKind = song.mediaKind.name,
            lastSeenGeneration = generation,
            description = song.description,
            trackGainDb = song.volumeNormalization?.trackGainDb,
            albumGainDb = song.volumeNormalization?.albumGainDb,
            trackPeak = song.volumeNormalization?.trackPeak,
            albumPeak = song.volumeNormalization?.albumPeak,
        )
    }
}

internal data class NetworkInventoryIndexes(
    val byPath: Map<String, NetworkInventoryEntry>,
    val bySourceEntryId: Map<String, NetworkInventoryEntry>,
)

/** Only unambiguous source-provided item IDs may preserve identity across a move. */
internal fun buildNetworkInventoryIndexes(entries: List<NetworkInventoryEntry>): NetworkInventoryIndexes {
    val byPath = LinkedHashMap<String, NetworkInventoryEntry>(entries.size)
    val bySourceEntryId = LinkedHashMap<String, NetworkInventoryEntry>(entries.size)
    val ambiguousIds = HashSet<String>()
    entries.forEach { entry ->
        byPath[entry.entry.path] = entry
        entry.entry.sourceEntryId?.takeIf(String::isNotBlank)?.let { id ->
            if (id !in ambiguousIds && bySourceEntryId.putIfAbsent(id, entry) != null) {
                bySourceEntryId.remove(id)
                ambiguousIds += id
            }
        }
    }
    return NetworkInventoryIndexes(byPath, bySourceEntryId)
}

private fun NetworkInventoryEntity.toInventoryEntry(source: NetworkLibrarySource): NetworkInventoryEntry {
    val normalizedPath = NetworkPathPolicy.normalizeRelativePath(relativePath)
    return NetworkInventoryEntry(
        entry = NetworkFileEntry(
            path = normalizedPath,
            isDirectory = false,
            sizeBytes = sizeBytes,
            modifiedAtMs = modifiedAtMs,
            contentType = contentType,
            etag = etag,
            sourceEntryId = sourceEntryId,
        ),
        song = Song(
            id = songId,
            title = title,
            isExplicit = false,
            artist = artist,
            album = album,
            releaseYear = releaseYear,
            genre = genre,
            audioFormat = audioFormat,
            audioQuality = audioQuality,
            fileName = normalizedPath.substringAfterLast('/').ifBlank { "Unknown" },
            albumId = albumId,
            durationMs = durationMs,
            trackNumber = trackNumber,
            discNumber = discNumber,
            dateAddedSeconds = dateAddedSeconds,
            dateModifiedSeconds = dateModifiedSeconds,
            libraryPath = "network/${source.id}/$normalizedPath",
            uri = NetworkResourceUri.create(source.id, normalizedPath),
            artUri = artUri?.takeIf(String::isNotBlank)?.let(Uri::parse),
            metadataResolved = metadataResolved,
            albumArtist = albumArtist,
            description = description,
            volumeNormalization = VolumeNormalizationMetadata(trackGainDb, albumGainDb, trackPeak, albumPeak)
                .takeIf { it.hasUsableGain || it.trackPeak != null || it.albumPeak != null },
            mediaKind = if (
                mediaKind == AudioMediaKind.Audiobook.name ||
                AudioMediaKindClassifier.classify(
                    isAudiobook = null,
                    extension = normalizedPath.substringAfterLast('.', ""),
                    relativePath = normalizedPath,
                    absolutePath = null,
                ) == AudioMediaKind.Audiobook
            ) AudioMediaKind.Audiobook else AudioMediaKind.Music,
        ),
    )
}
