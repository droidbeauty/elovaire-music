package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.platform.readWithProgress

import android.content.Context
import android.net.Uri
import elovaire.music.droidbeauty.app.data.audio.MetadataSourceValues
import com.hierynomus.smbj.common.SMBRuntimeException
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.library.isSupportedAudioExtension
import elovaire.music.droidbeauty.app.data.audio.MediaMetadataRetrieverAdmission
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.AudioMediaKindClassifier
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParserException

internal class NetworkLibraryScanner(
    context: Context,
    private val registry: NetworkFileSystemRegistry,
    private val inventory: NetworkInventoryStore,
    private val onAvailabilityChanged: (String, NetworkProbeResult) -> Unit = { _, _ -> },
    private val clock: AppClock = AndroidAppClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val failureRegistry: elovaire.music.droidbeauty.app.data.library.MediaFailureRegistry =
        elovaire.music.droidbeauty.app.data.library.MediaFailureRegistry(),
    private val retrieverAdmission: MediaMetadataRetrieverAdmission = MediaMetadataRetrieverAdmission(),
    private val resourceTracker: BackendResourceTracker = BackendResourceRegistry,
    metadataReaderOverride: NetworkMetadataReader? = null,
) {
    private val artworkCache by lazy { NetworkArtworkCache(context, clock) }
    private val metadataReader = metadataReaderOverride ?: NetworkMetadataReader(
        registry,
        context,
        failureRegistry = failureRegistry,
        resourceTracker = resourceTracker,
        retrieverAdmission = retrieverAdmission,
    )

    suspend fun scan(
        sources: List<NetworkLibrarySource>,
        forceRefresh: Boolean = false,
        enrichMetadata: Boolean = true,
    ): List<Song> = scanWithStatus(sources, forceRefresh, enrichMetadata).songs

    suspend fun scanWithStatus(
        sources: List<NetworkLibrarySource>,
        forceRefresh: Boolean = false,
        enrichMetadata: Boolean = true,
    ): NetworkLibraryScanResult = withContext(ioDispatcher) {
        val networkScan = resourceTracker.acquire(BackendResourceKind.ActiveNetworkScan)
        val networkRead = resourceTracker.acquire(BackendResourceKind.ActiveNetworkRead)
        try {
            val enabledSources = sources.filter(NetworkLibrarySource::enabled)
            val metadataSemaphore = Semaphore(MAX_CONCURRENT_METADATA_READS)
            val sourceResults = mapNetworkScanWork(enabledSources, MAX_CONCURRENT_SOURCE_SCANS) { source ->
                currentCoroutineContext().ensureActive()
                scanSourceSafely(
                    source = source,
                    forceRefresh = forceRefresh,
                    enrichMetadata = enrichMetadata,
                    metadataSemaphore = metadataSemaphore,
                )
            }
            NetworkLibraryScanResult(
                songs = sourceResults.flatMap(NetworkLibrarySourceScanResult::songs),
                isComplete = sourceResults.all(NetworkLibrarySourceScanResult::isComplete),
            )
        } finally {
            networkRead.close()
            networkScan.close()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun scanSourceSafely(
        source: NetworkLibrarySource,
        forceRefresh: Boolean,
        enrichMetadata: Boolean,
        metadataSemaphore: Semaphore,
    ): NetworkLibrarySourceScanResult {
        val sourceGeneration = registry.sourceGeneration(source.id)
        val credentialGeneration = registry.credentialGeneration(source)
        val transportGeneration = registry.networkGeneration()
        return try {
            scanSource(source, forceRefresh, enrichMetadata, metadataSemaphore, sourceGeneration, credentialGeneration, transportGeneration)
        } catch (_: NetworkScanSupersededException) {
            cachedInventoryFallback(source, sourceGeneration)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        } catch (failure: SMBRuntimeException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        } catch (failure: SecurityException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        } catch (failure: IllegalArgumentException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        } catch (failure: IllegalStateException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        } catch (failure: XmlPullParserException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        } catch (failure: Exception) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, failure)
        }
    }

    private suspend fun publishSourceFailure(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        failure: Throwable,
    ): NetworkLibrarySourceScanResult {
        publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
        return cachedInventoryFallback(source, sourceGeneration)
    }

    private suspend fun cachedInventoryFallback(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
    ): NetworkLibrarySourceScanResult {
        val songs = if (registry.isCurrent(source, sourceGeneration)) {
            loadNetworkInventoryOrEmpty { inventory.load(source) }.map(NetworkInventoryEntry::song)
        } else {
            emptyList()
        }
        return NetworkLibrarySourceScanResult(songs, isComplete = false)
    }

    suspend fun needsRefresh(sources: List<NetworkLibrarySource>, nowMs: Long): Boolean {
        return staleSourceIds(sources, nowMs).isNotEmpty()
    }

    suspend fun applyVerifiedTags(songs: List<Song>) {
        songs.filter { NetworkResourceUri.isNetworkUri(it.uri) }
            .groupBy { NetworkResourceUri.sourceId(it.uri) }
            .forEach { (sourceId, entries) ->
                sourceId?.let(registry::source)?.let { source -> inventory.applyVerifiedTags(source, entries) }
            }
    }

    suspend fun staleSourceIds(
        sources: List<NetworkLibrarySource>,
        nowMs: Long,
    ): Set<String> {
        val stale = linkedSetOf<String>()
        for (source in sources) {
            if (source.enabled && !inventory.hasFreshListing(source, nowMs)) {
                stale += source.id
            }
        }
        return stale
    }

    private suspend fun scanSource(
        source: NetworkLibrarySource,
        forceRefresh: Boolean,
        enrichMetadata: Boolean,
        metadataSemaphore: Semaphore,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
    ): NetworkLibrarySourceScanResult {
        val cached = inventory.load(source)
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        val hasUnresolvedCachedMetadata = cached.any { !it.song.metadataResolved }
        if (!forceRefresh && inventory.hasFreshListing(source, clock.wallTimeMs())) {
            if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
                return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
            }
            if (!enrichMetadata || !hasUnresolvedCachedMetadata) {
                return NetworkLibrarySourceScanResult(cached.map(NetworkInventoryEntry::song), isComplete = true)
            }
            return enrichCommittedInventory(source, sourceGeneration, credentialGeneration, transportGeneration, cached, metadataSemaphore)
        }
        val credentials = registry.credentials(source)
        if (credentials == null) {
            publishAvailability(
                source = source,
                sourceGeneration = sourceGeneration,
                credentialGeneration = credentialGeneration,
                transportGeneration = transportGeneration,
                result = NetworkProbeResult(NetworkAvailability.AuthenticationRequired),
            )
            return cachedInventoryFallback(source, sourceGeneration)
        }
        val listing = listSourceOrNull(source, sourceGeneration, credentialGeneration, transportGeneration, credentials)
            ?: return cachedInventoryFallback(source, sourceGeneration)
        val entries = listing.entries
        val incompleteReason = (listing as? NetworkListingResult.Incomplete)?.reason
        // A source edit/removal may have completed while the blocking listing was in flight.
        // Never commit or republish the result for an obsolete configuration.
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        publishAvailability(
            source,
            sourceGeneration,
            credentialGeneration,
            transportGeneration,
            NetworkProbeResult(
                availability = NetworkAvailability.Available,
                message = incompleteReason?.let { "scan-incomplete:$it" },
            ),
        )
        val audioEntries = normalizeAudioEntries(entries)
        val cachedIndexes = buildNetworkInventoryIndexes(cached)
        val artworkByDirectory = if (enrichMetadata) {
            val bestArtworkByDirectory = LinkedHashMap<String, NetworkArtworkCandidate>()
            entries.forEach { entry ->
                if (entry.isDirectory) return@forEach
                val priority = entry.artworkPriorityOrNull() ?: return@forEach
                val directory = entry.path.substringBeforeLast('/', "")
                val current = bestArtworkByDirectory[directory]
                if (current == null || priority < current.priority) {
                    bestArtworkByDirectory[directory] = NetworkArtworkCandidate(entry, priority)
                }
            }
            bestArtworkByDirectory
                .entries
                .take(MAX_ARTWORKS_PER_SCAN)
                .associate { (directory, candidate) ->
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    directory to artworkCache.uriFor(source, candidate.entry, registry)
                }
                .also { artworkCache.trim() }
        } else {
            emptyMap()
        }
        val inventoryEntries = buildInventoryEntries(
            source = source,
            audioEntries = audioEntries,
            cachedByPath = cachedIndexes.byPath,
            cachedByEntryId = cachedIndexes.bySourceEntryId,
            allowRelocation = incompleteReason == null,
            artworkByDirectory = artworkByDirectory,
            enrichMetadata = enrichMetadata,
            forceRefresh = forceRefresh,
            metadataSemaphore = metadataSemaphore,
            isCurrent = {
                isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            },
        )
        val inventoryChanged = inventoryEntries.size != cached.size || inventoryEntries.any { current ->
            val previous = cachedIndexes.byPath[current.entry.path]
            previous == null ||
                previous != current
        }
        val nowMs = clock.wallTimeMs()
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        if (incompleteReason != null) {
            // A bounded traversal proves only the entries it saw. Preserve the previous
            // inventory for unseen paths and leave its freshness unchanged so a later scan
            // retries the source instead of treating truncation as authoritative deletion.
            return NetworkLibrarySourceScanResult(
                mergePartialNetworkInventory(cached, inventoryEntries),
                isComplete = false,
            )
        }
        if (inventoryChanged) {
            inventory.replace(
                source = source,
                entries = inventoryEntries,
                availability = NetworkAvailability.Available,
                nowMs = nowMs,
            )
        } else {
            inventory.refresh(source, NetworkAvailability.Available, nowMs)
        }
        return NetworkLibrarySourceScanResult(
            inventoryEntries.map(NetworkInventoryEntry::song),
            isComplete = true,
        )
    }

    private suspend fun enrichCommittedInventory(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        cached: List<NetworkInventoryEntry>,
        metadataSemaphore: Semaphore,
    ): NetworkLibrarySourceScanResult {
        val credentials = registry.credentials(source)
        if (credentials == null) {
            publishAvailability(
                source = source,
                sourceGeneration = sourceGeneration,
                credentialGeneration = credentialGeneration,
                transportGeneration = transportGeneration,
                result = NetworkProbeResult(NetworkAvailability.AuthenticationRequired),
            )
            return cachedInventoryFallback(source, sourceGeneration)
        }
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        val cachedIndexes = buildNetworkInventoryIndexes(cached)
        val enriched = buildInventoryEntries(
            source = source,
            audioEntries = cached.map(NetworkInventoryEntry::entry),
            cachedByPath = cachedIndexes.byPath,
            cachedByEntryId = cachedIndexes.bySourceEntryId,
            allowRelocation = false,
            artworkByDirectory = emptyMap(),
            enrichMetadata = true,
            forceRefresh = false,
            metadataSemaphore = metadataSemaphore,
            isCurrent = {
                isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            },
        )
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        if (enriched != cached) {
            inventory.replace(
                source = source,
                entries = enriched,
                availability = NetworkAvailability.Available,
                nowMs = clock.wallTimeMs(),
            )
        }
        return NetworkLibrarySourceScanResult(enriched.map(NetworkInventoryEntry::song), isComplete = true)
    }

    private suspend fun buildInventoryEntries(
        source: NetworkLibrarySource,
        audioEntries: List<NetworkFileEntry>,
        cachedByPath: Map<String, NetworkInventoryEntry>,
        cachedByEntryId: Map<String, NetworkInventoryEntry>,
        allowRelocation: Boolean,
        artworkByDirectory: Map<String, Uri?>,
        enrichMetadata: Boolean,
        forceRefresh: Boolean,
        metadataSemaphore: Semaphore,
        isCurrent: () -> Boolean,
    ): List<NetworkInventoryEntry> {
        val relocations = safeNetworkRelocationCandidates(audioEntries, cachedByEntryId, allowRelocation)
        val buildEntry: suspend (NetworkFileEntry) -> NetworkInventoryEntry = { entry ->
            currentCoroutineContext().ensureActive()
            if (!isCurrent()) throw NetworkScanSupersededException()
            val previous = cachedByPath[entry.path]
                ?: relocations[entry.path]
            if (
                previous != null &&
                    previous.hasSameRevision(entry) &&
                    (!enrichMetadata || (!forceRefresh && previous.song.metadataResolved))
            ) {
                val relocatedSong = previous.song.copy(
                    fileName = entry.path.substringAfterLast('/').ifBlank { "Unknown" },
                    dateModifiedSeconds = entry.modifiedAtMs?.div(1_000L),
                    libraryPath = "network/${source.id}/${entry.path}",
                    uri = NetworkResourceUri.create(source.id, entry.path),
                )
                previous.copy(
                    entry = entry,
                    song = relocatedSong.copy(
                        artUri = artworkByDirectory[entry.path.substringBeforeLast('/', "")] ?: previous.song.artUri,
                    ),
                )
            } else {
                val metadata = if (enrichMetadata) {
                    ElovaireTrace.section("network_metadata_enrichment") {
                        metadataReader.read(source, entry, forceRefresh)
                    }
                } else {
                    null
                }
                if (!isCurrent()) throw NetworkScanSupersededException()
                val provisionalSong = if (previous != null &&
                    (metadata == null || (metadata.succeeded.not() && previous.hasSameRevision(entry)))
                ) {
                    previous.song.copy(
                        fileName = entry.path.substringAfterLast('/').ifBlank { "Unknown" },
                        dateModifiedSeconds = entry.modifiedAtMs?.div(1_000L),
                        libraryPath = "network/${source.id}/${entry.path}",
                        uri = NetworkResourceUri.create(source.id, entry.path),
                        metadataResolved = false,
                        artUri = artworkByDirectory[entry.path.substringBeforeLast('/', "")] ?: previous.song.artUri,
                    )
                } else {
                    null
                }
                NetworkInventoryEntry(
                    entry = entry,
                    song = provisionalSong ?: entry.toSong(
                        source = source,
                        artUri = artworkByDirectory[entry.path.substringBeforeLast('/', "")]
                            ?: previous?.song?.artUri,
                        metadata = metadata,
                        preservedSongId = previous?.song?.id,
                    ),
                )
            }
        }
        return if (!enrichMetadata) {
            audioEntries.map { entry -> buildEntry(entry) }
        } else {
            mapNetworkScanWork(audioEntries, MAX_CONCURRENT_METADATA_READS) { entry ->
                metadataSemaphore.withPermit { buildEntry(entry) }
            }
        }
    }

    private fun publishAvailability(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        result: NetworkProbeResult,
    ) {
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) return
        onAvailabilityChanged(source.id, result)
    }

    private suspend fun listSourceOrNull(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        credentials: NetworkCredentials,
    ): NetworkListingResult? {
        return try {
            runInterruptibleNetworkWork(ioDispatcher) {
                ElovaireTrace.section("network_source_list") {
                    registry.listBlocking(source, credentials)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
            null
        } catch (failure: SMBRuntimeException) {
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
            null
        } catch (failure: IllegalArgumentException) {
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
            null
        } catch (failure: SecurityException) {
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
            null
        } catch (failure: IllegalStateException) {
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
            null
        } catch (failure: XmlPullParserException) {
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
            null
        }
    }

    private fun isCurrentSource(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
    ): Boolean = registry.isCurrent(source, sourceGeneration)

    private fun isCurrent(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
    ): Boolean = isCurrentSource(source, sourceGeneration) &&
        registry.credentialGeneration(source) == credentialGeneration &&
        registry.networkGeneration() == transportGeneration

    private fun ensureCurrent(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
    ) {
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            throw NetworkScanSupersededException()
        }
    }

    private fun NetworkFileEntry.toSong(
        source: NetworkLibrarySource,
        artUri: Uri?,
        metadata: NetworkMetadataReadResult?,
        preservedSongId: Long?,
    ): Song {
        val normalizedPath = NetworkPathPolicy.normalizeRelativePath(path)
        val fileName = normalizedPath.substringAfterLast('/').ifBlank { "Unknown" }
        val filenameTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
        val parent = normalizedPath.substringBeforeLast('/', "")
        val album = parent.substringAfterLast('/').ifBlank { source.name }
        val artistAndTitle = filenameTitle.split(" - ", limit = 2)
        val artist = artistAndTitle.firstOrNull()
            ?.takeIf { artistAndTitle.size == 2 && it.isNotBlank() }
            ?: "Unknown Artist"
        val displayTitle = if (artistAndTitle.size == 2) artistAndTitle[1].trim().ifBlank { filenameTitle } else filenameTitle
        val canonical = metadata.resolveMetadata(
            MetadataSourceValues(
                title = displayTitle,
                artist = artist,
                album = album,
                genre = "Unknown Genre",
                trackNumber = parseTrackNumber(fileName).takeIf { it > 0 }?.toString(),
                discNumber = "1",
            ),
        )
        val extension = fileName.substringAfterLast('.', "").uppercase(Locale.ROOT)
        // Source entry IDs can be reused or shared (for example by hard links). Use the
        // path for new identities; a proven relocation above preserves the existing ID.
        val songId = preservedSongId ?: NetworkSourceIdentity.songId(source.id, normalizedPath)
        return Song(
            id = songId,
            title = canonical.title ?: displayTitle,
            isExplicit = false,
            artist = canonical.artist ?: "Unknown Artist",
            album = canonical.album ?: album,
            releaseYear = canonical.releaseYear,
            genre = canonical.genre ?: "Unknown Genre",
            audioFormat = extension,
            audioQuality = null,
            fileName = fileName,
            albumId = NetworkSourceIdentity.songId(source.id, "album:$parent"),
            durationMs = metadata?.durationMs ?: 0L,
            trackNumber = canonical.trackNumber ?: 0,
            discNumber = canonical.discNumber ?: 1,
            dateAddedSeconds = modifiedAtMs?.div(1_000L) ?: 0L,
            dateModifiedSeconds = modifiedAtMs?.div(1_000L),
            libraryPath = "network/${source.id}/$normalizedPath",
            uri = NetworkResourceUri.create(source.id, normalizedPath),
            artUri = artUri,
            metadataResolved = metadata?.succeeded == true,
            albumArtist = canonical.albumArtist ?: canonical.artist ?: "Unknown Artist",
            volumeNormalization = canonical.volumeNormalization,
            description = canonical.description,
            mediaKind = AudioMediaKindClassifier.classify(
                isAudiobook = null,
                extension = extension,
                relativePath = normalizedPath,
                absolutePath = null,
            ),
        )
    }

    private fun parseTrackNumber(fileName: String): Int {
        return TRACK_PREFIX.find(fileName)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: 0
    }

    private companion object {
        val TRACK_PREFIX = Regex("^(\\d{1,3})[ ._-]")
        const val MAX_ARTWORKS_PER_SCAN = 256
        const val MAX_CONCURRENT_SOURCE_SCANS = 2
        const val MAX_CONCURRENT_METADATA_READS = 2
    }

    private fun Throwable.toProbeResult(): NetworkProbeResult {
        if (this is NetworkLocalNetworkPermissionException) {
            return NetworkProbeResult(NetworkAvailability.LocalNetworkPermissionRequired, this::class.simpleName)
        }
        return NetworkProbeResult(
            availability = remoteIoFailureKind().toNetworkAvailability(),
            message = this::class.simpleName,
        )
    }
}

internal suspend fun loadNetworkInventoryOrEmpty(
    load: suspend () -> List<NetworkInventoryEntry>,
): List<NetworkInventoryEntry> = try {
    load()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    emptyList()
}

internal fun mergePartialNetworkInventory(
    cached: List<NetworkInventoryEntry>,
    discovered: List<NetworkInventoryEntry>,
): List<Song> {
    val merged = LinkedHashMap<String, NetworkInventoryEntry>(cached.size + discovered.size)
    cached.forEach { merged[it.entry.path] = it }
    discovered.forEach { merged[it.entry.path] = it }
    return merged.values.map(NetworkInventoryEntry::song)
}

private fun normalizeAudioEntries(entries: List<NetworkFileEntry>): List<NetworkFileEntry> {
    return buildList {
        val seenPaths = HashSet<String>()
        entries.forEach { entry ->
            if (entry.isDirectory || !isSupportedAudioExtension(entry.path.substringAfterLast('.', ""))) {
                return@forEach
            }
            val normalizedPath = NetworkPathPolicy.normalizeRelativePath(entry.path)
            if (seenPaths.add(normalizedPath)) {
                add(if (entry.path == normalizedPath) entry else entry.copy(path = normalizedPath))
            }
        }
    }
}

private data class NetworkArtworkCandidate(
    val entry: NetworkFileEntry,
    val priority: Int,
)

internal fun NetworkFileEntry.artworkPriorityOrNull(): Int? {
    return when (path.substringAfterLast('/').lowercase(Locale.ROOT)) {
        "cover.jpg", "cover.jpeg", "cover.png" -> 0
        "folder.jpg", "folder.jpeg", "folder.png" -> 1
        "front.jpg", "front.jpeg", "front.png" -> 2
        else -> null
    }
}

private class NetworkArtworkCache(
    context: Context,
    private val clock: AppClock,
) {
    private val directory = context.applicationContext.filesDir.resolve("network_artwork_v1")

    init {
        removeStaleNetworkArtworkTemps(directory, clock.wallTimeMs())
    }

    fun uriFor(
        source: NetworkLibrarySource,
        entry: NetworkFileEntry,
        registry: NetworkFileSystemRegistry,
    ): Uri? {
        val extension = entry.path.substringAfterLast('.', "bin").lowercase(Locale.ROOT)
        val target = directory.resolve("${cacheKey(source.id, entry)}.$extension")
        if (target.isFile && target.length() in 1..MAX_ARTWORK_BYTES) return Uri.fromFile(target)
        return try {
            directory.mkdirs()
            val temporary = File.createTempFile("${target.name}.", ".tmp", directory)
            try {
                if (!downloadArtwork(temporary, source, entry, registry)) return null
                ElovaireTrace.section("artwork_disk_commit") {
                    if (!temporary.renameTo(target)) return null
                }
                Uri.fromFile(target)
            } finally {
                temporary.delete()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: SMBRuntimeException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun trim() {
        trimNetworkArtworkFiles(
            directory = directory,
            maxArtworkBytes = MAX_ARTWORK_BYTES,
            maxArtworkFiles = MAX_ARTWORK_FILES,
            maxCacheBytes = MAX_ARTWORK_CACHE_BYTES,
        )
    }

    private fun downloadArtwork(
        temporary: File,
        source: NetworkLibrarySource,
        entry: NetworkFileEntry,
        registry: NetworkFileSystemRegistry,
    ): Boolean {
        var completed = false
        try {
            var total = 0L
            registry.openBlocking(
                sourceId = source.id,
                path = entry.path,
                position = 0L,
                length = MAX_ARTWORK_BYTES + 1L,
                purpose = NetworkReadPurpose.Artwork,
            ).use { handle ->
                if (handle.length != null && handle.length > MAX_ARTWORK_BYTES) return false
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = handle.input.readWithProgress(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_ARTWORK_BYTES) return false
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            completed = total > 0L
            return completed
        } finally {
            if (!completed) temporary.delete()
        }
    }

    private fun cacheKey(sourceId: String, entry: NetworkFileEntry): String {
        return networkArtworkCacheKey(sourceId, entry)
    }

    private companion object {
        const val MAX_ARTWORK_BYTES = 4L * 1024L * 1024L
        const val MAX_ARTWORK_FILES = 256
        const val MAX_ARTWORK_CACHE_BYTES = 128L * 1024L * 1024L
    }
}

internal fun removeStaleNetworkArtworkTemps(directory: File, nowMs: Long) {
    directory.listFiles()?.forEach { file ->
        val modified = file.lastModified()
        if (file.isFile && file.name.endsWith(".tmp") && modified > 0L &&
            nowMs >= modified && nowMs - modified > 24L * 60L * 60L * 1_000L
        ) {
            file.delete()
        }
    }
}

internal fun networkArtworkCacheKey(sourceId: String, entry: NetworkFileEntry): String {
    val fields = listOf(
        sourceId,
        entry.path,
        entry.sizeBytes?.toString(),
        entry.modifiedAtMs?.toString(),
        entry.etag,
    )
    val identity = fields.joinToString(separator = "") { value ->
        value?.let { "${it.length}:$it" } ?: "-:"
    }
    return networkFingerprint(identity)
}

internal fun trimNetworkArtworkFiles(
    directory: File,
    maxArtworkBytes: Long,
    maxArtworkFiles: Int,
    maxCacheBytes: Long,
) {
    val allFiles = directory.listFiles().orEmpty()
    allFiles.filter { file ->
        !file.name.endsWith(".tmp") && (!file.isFile || file.length() !in 1..maxArtworkBytes)
    }.forEach(File::delete)
    val files = allFiles
        .filter { it.isFile && !it.name.endsWith(".tmp") && it.length() in 1..maxArtworkBytes }
        .sortedBy(File::lastModified)
    var totalBytes = files.sumOf(File::length)
    var remaining = files.size
    files.forEach { file ->
        if (remaining <= maxArtworkFiles && totalBytes <= maxCacheBytes) return@forEach
        val size = file.length()
        if (file.delete()) {
            remaining -= 1
            totalBytes -= size
        }
    }
}

internal data class NetworkLibraryScanResult(
    val songs: List<Song>,
    val isComplete: Boolean,
)

private class NetworkScanSupersededException : IOException("Network scan was superseded")

private data class NetworkLibrarySourceScanResult(
    val songs: List<Song>,
    val isComplete: Boolean,
)

/** Revision validators are resource-scoped and cannot establish a rename. */
internal fun safeNetworkRelocationCandidates(
    current: List<NetworkFileEntry>,
    previousById: Map<String, NetworkInventoryEntry>,
    completeListing: Boolean,
): Map<String, NetworkInventoryEntry> {
    if (!completeListing) return emptyMap()
    val currentPaths = current.mapTo(HashSet()) { it.path }
    val idCounts = current.mapNotNull { it.sourceEntryId?.takeIf(String::isNotBlank) }
        .groupingBy { it }.eachCount()
    return current.mapNotNull { entry ->
        val id = entry.sourceEntryId ?: return@mapNotNull null
        if (idCounts[id] != 1) return@mapNotNull null
        val previous = previousById[id] ?: return@mapNotNull null
        if (previous.entry.path in currentPaths || !previous.hasSameRevision(entry)) return@mapNotNull null
        entry.path to previous
    }.toMap()
}
