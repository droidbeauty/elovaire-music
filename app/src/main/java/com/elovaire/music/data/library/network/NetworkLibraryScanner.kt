package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.platform.readWithProgress

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import elovaire.music.droidbeauty.app.data.audio.MetadataSourceValues
import elovaire.music.droidbeauty.app.data.library.db.ServerLibraryTrackEntity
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
import java.util.concurrent.ConcurrentHashMap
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
    private val serverSourceProvider: (NetworkLibrarySource, NetworkCredentials) -> RemoteMusicSource = registry::serverSourceBlocking,
) {
    private data class ReconciliationProof(
        val epochId: String,
        val sourceGeneration: Long,
        val credentialGeneration: Long,
        val transportGeneration: Long,
    )

    private enum class CheckpointFinish { Superseded, Completed, Restarted }

    // A persisted frontier survives process death, but authority to remove unseen entries does not.
    private val reconciliationProofs = ConcurrentHashMap<String, ReconciliationProof>()
    private val artworkCache by lazy { NetworkArtworkCache(context, clock) }
    private val metadataReader = metadataReaderOverride ?: NetworkMetadataReader(
        registry,
        context,
        failureRegistry = failureRegistry,
        resourceTracker = resourceTracker,
        retrieverAdmission = retrieverAdmission,
    )
    private val entryBuilder = NetworkInventoryEntryBuilder(metadataReader)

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
                continuationSourceIds = enabledSources.zip(sourceResults).filter { it.second.needsContinuation }
                    .mapTo(linkedSetOf()) { it.first.id },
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
        if (source.protocol == NetworkLibraryProtocol.OpenSubsonic || source.protocol == NetworkLibraryProtocol.Jellyfin) {
            return scanServerSource(source, sourceGeneration, credentialGeneration, transportGeneration, forceRefresh)
        }
        var snapshot: NetworkInventorySnapshot? = null
        var completedNormally = false
        return try {
            snapshot = inventory.loadSnapshot(source)
            scanSource(source, forceRefresh, enrichMetadata, metadataSemaphore, sourceGeneration, credentialGeneration,
                transportGeneration, snapshot).also { completedNormally = true }
        } catch (_: NetworkScanSupersededException) {
            cachedInventoryFallback(source, sourceGeneration)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } catch (failure: SMBRuntimeException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } catch (failure: SecurityException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } catch (failure: IllegalArgumentException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } catch (failure: IllegalStateException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } catch (failure: XmlPullParserException) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } catch (failure: Exception) {
            publishSourceFailure(source, sourceGeneration, credentialGeneration, transportGeneration, snapshot, failure)
        } finally {
            if (!completedNormally) reconciliationProofs.remove(source.id)
        }
    }

    private suspend fun scanServerSource(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        forceRefresh: Boolean,
    ): NetworkLibrarySourceScanResult {
        suspend fun cached(complete: Boolean): NetworkLibrarySourceScanResult = OfflineItemCoordination.withSource(source.id) {
            if (!registry.isCurrent(source, sourceGeneration) || registry.credentialGeneration(source) != credentialGeneration) {
                NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
            } else {
                val generation = inventory.serverLibrary.generation(source)
                NetworkLibrarySourceScanResult(inventory.serverLibrary.load(source).map {
                    it.toServerSong(source, sourceGeneration, credentialGeneration, generation)
                },
                    complete && isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration))
            }
        }
        return networkProbeResult(
            attempt = {
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                val fresh = OfflineItemCoordination.withSource(source.id) {
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    !forceRefresh && inventory.serverLibrary.hasFreshWalk(source, clock.wallTimeMs())
                }
                if (fresh) return cached(complete = true)
                OfflineItemCoordination.withSource(source.id) {
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    inventory.serverLibrary.invalidateWalk(source)
                }
                registry.requireListingAccess()
                val credentials = registry.credentials(source) ?: throw NetworkRemoteIoException(
                    RemoteIoFailureKind.Authentication, "Network library credentials are unavailable",
                )
                registry.withServerListingPermit {
                    var retriedAuthentication = false
                    while (true) {
                        val server = runInterruptibleNetworkWork(ioDispatcher) { serverSourceProvider(source, credentials) }
                        try {
                            server.visitTracks { tracks ->
                                currentCoroutineContext().ensureActive()
                                OfflineItemCoordination.withSource(source.id) {
                                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                                    registry.requireListingAccess()
                                    inventory.serverLibrary.merge(source, tracks)
                                }
                            }
                            break
                        } catch (failure: NetworkRemoteIoException) {
                            if (source.protocol != NetworkLibraryProtocol.Jellyfin || retriedAuthentication ||
                                failure.kind != RemoteIoFailureKind.Authentication) throw failure
                            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                            registry.invalidate(source.id)
                            retriedAuthentication = true
                        }
                    }
                }
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                OfflineItemCoordination.withSource(source.id) {
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    inventory.serverLibrary.recordWalk(source, clock.wallTimeMs())
                }
                publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration,
                    NetworkProbeResult(NetworkAvailability.Available))
                cached(complete = true)
            },
            onFailure = { failure ->
                currentCoroutineContext().ensureActive()
                if (failure is NetworkRemoteIoException && failure.kind == RemoteIoFailureKind.Authentication) registry.invalidate(source.id)
                OfflineItemCoordination.withSource(source.id) {
                    if (isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
                        inventory.serverLibrary.invalidateWalk(source)
                    }
                }
                publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
                cached(complete = false)
            },
        )
    }

    private suspend fun recordFailedListing(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        token: NetworkInventoryFreshnessToken?,
        result: NetworkProbeResult,
    ) = OfflineItemCoordination.withSource(source.id) {
        if (isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration) &&
            inventory.freshnessToken(source) == token) {
            inventory.invalidateFreshness(source, token)
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, result)
        }
    }

    private suspend fun publishSourceFailure(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        snapshot: NetworkInventorySnapshot?,
        failure: Throwable,
    ): NetworkLibrarySourceScanResult {
        if (snapshot != null && failure !is SQLiteException) {
            try {
                recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration,
                    snapshot.token, failure.toProbeResult())
            } catch (databaseFailure: SQLiteException) {
                failure.addSuppressed(databaseFailure)
            }
        }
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
                sourceId?.let(registry::source)?.let { source ->
                    val generation = registry.sourceGeneration(source.id)
                    val credentials = registry.credentialGeneration(source)
                    inventory.applyVerifiedTags(source, entries) {
                        registry.isCurrent(source, generation) && registry.credentialGeneration(source) == credentials
                    }
                }
            }
    }

    suspend fun staleSourceIds(
        sources: List<NetworkLibrarySource>,
        nowMs: Long,
    ): Set<String> {
        val stale = linkedSetOf<String>()
        for (source in sources) {
            val fresh = if (source.protocol == NetworkLibraryProtocol.OpenSubsonic || source.protocol == NetworkLibraryProtocol.Jellyfin) {
                inventory.serverLibrary.hasFreshWalk(source, nowMs)
            } else inventory.hasFreshListing(source, nowMs)
            if (source.enabled && !fresh) {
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
        snapshot: NetworkInventorySnapshot,
    ): NetworkLibrarySourceScanResult {
        val cached = snapshot.entries
        val freshnessToken = snapshot.token
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        val hasUnresolvedCachedMetadata = cached.any { !it.song.metadataResolved }
        if (!forceRefresh && inventory.isFresh(freshnessToken, clock.wallTimeMs())) {
            if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
                return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
            }
            if (!enrichMetadata || !hasUnresolvedCachedMetadata) {
                return OfflineItemCoordination.withSource(source.id) {
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    if (inventory.freshnessToken(source) != freshnessToken) cachedInventoryFallback(source, sourceGeneration)
                    else NetworkLibrarySourceScanResult(cached.map(NetworkInventoryEntry::song), isComplete = true)
                }
            }
            return enrichCommittedInventory(source, sourceGeneration, credentialGeneration, transportGeneration,
                cached, freshnessToken, metadataSemaphore)
        }
        val credentials = registry.credentials(source)
        if (credentials == null) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, freshnessToken,
                NetworkProbeResult(NetworkAvailability.AuthenticationRequired))
            return cachedInventoryFallback(source, sourceGeneration)
        }
        if (registry.supportsDirectoryListing(source)) {
            val epoch = inventory.scanEpoch(source.id)
            if (epoch != null) {
                val compatible = epoch.sourceScope == NetworkSourceIdentity.configurationFingerprint(source) &&
                    epoch.locationFingerprint == NetworkSourceIdentity.locationFingerprint(source) &&
                    epoch.inventoryGeneration == freshnessToken?.generation &&
                    epoch.inventoryCommittedAtMs == freshnessToken?.committedAtMs
                if (!compatible || (forceRefresh && inventory.nextScanDirectory(source.id) == null)) {
                    OfflineItemCoordination.withSource(source.id) {
                        ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                        if (inventory.scanEpoch(source.id) == epoch) inventory.discardScan(source.id)
                    }
                } else {
                    return resumeDirectoryScan(source, credentials, sourceGeneration, credentialGeneration,
                        transportGeneration, enrichMetadata, metadataSemaphore)
                }
            }
        }
        val listing = listSourceOrNull(source, sourceGeneration, credentialGeneration, transportGeneration, credentials, freshnessToken)
        if (listing == null) {
            return cachedInventoryFallback(source, sourceGeneration)
        }
        val entries = listing.entries
        val incompleteReason = (listing as? NetworkListingResult.Incomplete)?.reason
        // A source edit/removal may have completed while the blocking listing was in flight.
        // Never commit or republish the result for an obsolete configuration.
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        val audioEntries = normalizeAudioEntries(entries)
        val cachedIndexes = buildNetworkInventoryIndexes(cached)
        val artworkByDirectory = if (enrichMetadata) {
            selectNetworkArtworkCandidates(entries)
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
        val inventoryEntries = entryBuilder.build(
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
        return commitListing(source, sourceGeneration, credentialGeneration, transportGeneration,
            snapshot, listing, inventoryEntries, inventoryChanged, nowMs)
    }

    private suspend fun commitListing(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        snapshot: NetworkInventorySnapshot,
        listing: NetworkListingResult,
        inventoryEntries: List<NetworkInventoryEntry>,
        inventoryChanged: Boolean,
        nowMs: Long,
    ): NetworkLibrarySourceScanResult {
        val cached = snapshot.entries
        val freshnessToken = snapshot.token
        val incompleteReason = (listing as? NetworkListingResult.Incomplete)?.reason
        return OfflineItemCoordination.withSource(source.id) {
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            if (inventory.freshnessToken(source) != freshnessToken) {
                return@withSource cachedInventoryFallback(source, sourceGeneration)
            }
            val listingFailure = (listing as? NetworkListingResult.Incomplete)?.failure
            publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration,
                listingFailure?.toProbeResult()
                    ?: NetworkProbeResult(NetworkAvailability.Available, incompleteReason?.let { "scan-incomplete:$it" }))
            if (incompleteReason != null) {
                // Persist only observed paths and never delete unseen inventory. A different
                // source scope or newer generation refuses the merge rather than mixing data.
                if (!inventory.retainPartial(source, freshnessToken, inventoryEntries)) {
                    return@withSource cachedInventoryFallback(source, sourceGeneration)
                }
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                val epoch = if (incompleteReason in setOf("entry-budget", "directory-budget", "depth-budget") &&
                    source.protocol in setOf(NetworkLibraryProtocol.WebDav, NetworkLibraryProtocol.Sftp) && registry.supportsDirectoryListing(source)
                ) inventory.beginScan(source, inventory.freshnessToken(source)) else null
                if (epoch != null) reconciliationProofs[source.id] = ReconciliationProof(
                    epoch.epochId, sourceGeneration, credentialGeneration, transportGeneration)
                NetworkLibrarySourceScanResult(mergePartialNetworkInventory(cached, inventoryEntries),
                    isComplete = false, needsContinuation = epoch != null)
            } else {
                if (inventoryChanged || freshnessToken == null) {
                    inventory.replace(source, inventoryEntries, NetworkAvailability.Available, nowMs)
                } else {
                    inventory.refresh(source, NetworkAvailability.Available, nowMs)
                }
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                NetworkLibrarySourceScanResult(inventoryEntries.map(NetworkInventoryEntry::song), isComplete = true)
            }
        }
    }

    private suspend fun resumeDirectoryScan(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        enrichMetadata: Boolean,
        metadataSemaphore: Semaphore,
    ): NetworkLibrarySourceScanResult {
        repeat(MAX_DIRECTORIES_PER_SCAN_BATCH) {
            currentCoroutineContext().ensureActive()
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            val epoch = inventory.scanEpoch(source.id) ?: return cachedInventoryFallback(source, sourceGeneration)
            val directory = inventory.nextScanDirectory(source.id)
                ?: return if (enrichMetadata || epoch.metadataAfterPath != null) {
                    enrichCheckpointBatch(source, sourceGeneration, credentialGeneration, transportGeneration,
                        epoch, metadataSemaphore)
                } else if (inventory.unresolvedAfter(source, "", 1).isNotEmpty()) {
                    cachedInventoryFallback(source, sourceGeneration)
                } else finishOrRestartCheckpoint(source, sourceGeneration, credentialGeneration, transportGeneration, epoch)
            val children = try {
                runInterruptibleNetworkWork(ioDispatcher) {
                    registry.listDirectoryBlocking(source, credentials, directory.path)
                }
            } catch (failure: IOException) {
                reconciliationProofs.remove(source.id)
                OfflineItemCoordination.withSource(source.id) {
                    if (isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration) &&
                        inventory.scanEpoch(source.id) == epoch) {
                        publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration,
                            failure.toProbeResult())
                    }
                }
                return cachedInventoryFallback(source, sourceGeneration)
            }
            if (children.any { it.entry.isDirectory && !it.canDescend }) reconciliationProofs.remove(source.id)
            val audioEntries = normalizeAudioEntries(children.map { it.entry })
            val indexes = buildNetworkInventoryIndexes(inventory.loadPaths(source, audioEntries.map { it.path }))
            val entries = entryBuilder.build(source, audioEntries,
                indexes.byPath, indexes.bySourceEntryId, allowRelocation = false, artworkByDirectory = emptyMap(),
                enrichMetadata = enrichMetadata, forceRefresh = false, metadataSemaphore = metadataSemaphore,
                isCurrent = { isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration) })
            val committed = OfflineItemCoordination.withSource(source.id) {
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                inventory.commitScanDirectory(epoch, directory, children, entries).also { success ->
                    if (success) publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration,
                        NetworkProbeResult(NetworkAvailability.Available, "scan-incomplete:reconciliation-pending"))
                }
            }
            if (!committed) return cachedInventoryFallback(source, sourceGeneration)
        }
        val hasMore = inventory.nextScanDirectory(source.id) != null
        if (!hasMore && enrichMetadata) {
            val epoch = inventory.scanEpoch(source.id) ?: return cachedInventoryFallback(source, sourceGeneration)
            return enrichCheckpointBatch(source, sourceGeneration, credentialGeneration, transportGeneration,
                epoch, metadataSemaphore)
        }
        if (!hasMore) {
            val epoch = inventory.scanEpoch(source.id) ?: return cachedInventoryFallback(source, sourceGeneration)
            if (inventory.unresolvedAfter(source, "", 1).isNotEmpty()) return cachedInventoryFallback(source, sourceGeneration)
            return finishOrRestartCheckpoint(source, sourceGeneration, credentialGeneration, transportGeneration, epoch)
        }
        return cachedInventoryFallback(source, sourceGeneration).copy(needsContinuation = true)
    }

    private suspend fun enrichCheckpointBatch(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        epoch: elovaire.music.droidbeauty.app.data.library.db.NetworkScanEpochEntity,
        metadataSemaphore: Semaphore,
    ): NetworkLibrarySourceScanResult {
        val cursor = epoch.metadataAfterPath ?: ""
        val previous = inventory.unresolvedAfter(source, cursor, MAX_METADATA_PER_SCAN_BATCH)
        val indexes = buildNetworkInventoryIndexes(previous)
        val enriched = entryBuilder.build(source, previous.map(NetworkInventoryEntry::entry),
            indexes.byPath, indexes.bySourceEntryId, allowRelocation = false, artworkByDirectory = emptyMap(),
            enrichMetadata = true, forceRefresh = false, metadataSemaphore = metadataSemaphore,
            isCurrent = { isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration) })
        val changed = enriched.filterIndexed { index, entry -> entry != previous[index] }
        val nextPath = previous.lastOrNull()?.entry?.path.takeIf { previous.size == MAX_METADATA_PER_SCAN_BATCH }
        val committed = OfflineItemCoordination.withSource(source.id) {
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            inventory.commitScanMetadata(epoch, nextPath, changed)
        }
        if (!committed) return cachedInventoryFallback(source, sourceGeneration)
        if (nextPath != null) return cachedInventoryFallback(source, sourceGeneration).copy(needsContinuation = true)
        val finished = inventory.scanEpoch(source.id) ?: return cachedInventoryFallback(source, sourceGeneration)
        return finishOrRestartCheckpoint(source, sourceGeneration, credentialGeneration, transportGeneration, finished)
    }

    private suspend fun finishOrRestartCheckpoint(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        epoch: elovaire.music.droidbeauty.app.data.library.db.NetworkScanEpochEntity,
    ): NetworkLibrarySourceScanResult {
        val proof = ReconciliationProof(epoch.epochId, sourceGeneration, credentialGeneration, transportGeneration)
        val result = OfflineItemCoordination.withSource(source.id) {
            registry.requireListingAccess()
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            if (inventory.scanEpoch(source.id) != epoch) return@withSource CheckpointFinish.Superseded
            if (reconciliationProofs.remove(source.id, proof)) {
                if (inventory.finishScan(source, epoch, clock.wallTimeMs())) CheckpointFinish.Completed
                else CheckpointFinish.Superseded
            } else {
                val next = inventory.beginScan(source, inventory.freshnessToken(source))
                    ?: return@withSource CheckpointFinish.Superseded
                reconciliationProofs[source.id] = ReconciliationProof(
                    next.epochId, sourceGeneration, credentialGeneration, transportGeneration)
                CheckpointFinish.Restarted
            }
        }
        val cached = cachedInventoryFallback(source, sourceGeneration)
        return cached.copy(isComplete = result == CheckpointFinish.Completed, needsContinuation = result == CheckpointFinish.Restarted)
    }

    private suspend fun enrichCommittedInventory(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
        cached: List<NetworkInventoryEntry>,
        freshnessToken: NetworkInventoryFreshnessToken?,
        metadataSemaphore: Semaphore,
    ): NetworkLibrarySourceScanResult {
        val credentials = registry.credentials(source)
        if (credentials == null) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, freshnessToken,
                NetworkProbeResult(NetworkAvailability.AuthenticationRequired))
            return cachedInventoryFallback(source, sourceGeneration)
        }
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
            return NetworkLibrarySourceScanResult(emptyList(), isComplete = false)
        }
        val cachedIndexes = buildNetworkInventoryIndexes(cached)
        val enriched = entryBuilder.build(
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
        return OfflineItemCoordination.withSource(source.id) {
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            if (inventory.freshnessToken(source) != freshnessToken) {
                return@withSource cachedInventoryFallback(source, sourceGeneration)
            }
            if (enriched != cached) {
                inventory.replace(source, enriched, NetworkAvailability.Available, clock.wallTimeMs())
            }
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            NetworkLibrarySourceScanResult(enriched.map(NetworkInventoryEntry::song), isComplete = true)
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
        token: NetworkInventoryFreshnessToken?,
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
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, token, failure.toProbeResult())
            null
        } catch (failure: SMBRuntimeException) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, token, failure.toProbeResult())
            null
        } catch (failure: IllegalArgumentException) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, token, failure.toProbeResult())
            null
        } catch (failure: SecurityException) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, token, failure.toProbeResult())
            null
        } catch (failure: IllegalStateException) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, token, failure.toProbeResult())
            null
        } catch (failure: XmlPullParserException) {
            recordFailedListing(source, sourceGeneration, credentialGeneration, transportGeneration, token, failure.toProbeResult())
            null
        }
    }

    private fun isCurrent(
        source: NetworkLibrarySource,
        sourceGeneration: Long,
        credentialGeneration: Long,
        transportGeneration: Long,
    ): Boolean = registry.isCurrent(source, sourceGeneration) &&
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

    private companion object {
        const val MAX_ARTWORKS_PER_SCAN = 256
        const val MAX_CONCURRENT_SOURCE_SCANS = 2
        const val MAX_DIRECTORIES_PER_SCAN_BATCH = 32
        const val MAX_METADATA_PER_SCAN_BATCH = 32
    }
}

private const val MAX_CONCURRENT_METADATA_READS = 2

private fun ServerLibraryTrackEntity.toServerSong(source: NetworkLibrarySource, sourceGeneration: Long,
    credentialGeneration: Long, inventoryGeneration: Long): Song {
    val identityScope = networkFingerprint(listOf(source.id, NetworkSourceIdentity.locationFingerprint(source), source.username)
        .joinToString("") { "${it.length}:$it" })
    val albumIdentity = albumItemId ?: networkFingerprint(listOf(artist, album).joinToString("") { "${it.length}:$it" })
    return Song(
        id = NetworkSourceIdentity.songId(identityScope, "", "server-track:$itemId"),
        title = title.ifBlank { "Unknown" },
        isExplicit = false,
        artist = artist.ifBlank { "Unknown Artist" },
        album = album.ifBlank { source.name },
        releaseYear = releaseYear,
        genre = genre ?: "Unknown Genre",
        audioFormat = audioFormat.orEmpty().uppercase(Locale.ROOT),
        audioQuality = null,
        fileName = title.ifBlank { "Unknown" },
        albumId = NetworkSourceIdentity.songId(identityScope, "", "server-album:$albumIdentity"),
        durationMs = durationMs.coerceAtLeast(0L),
        trackNumber = trackNumber.coerceAtLeast(0),
        discNumber = discNumber ?: 1,
        dateAddedSeconds = 0L,
        uri = NetworkResourceUri.createItem(source.id, itemId),
        artUri = artworkId?.let { ServerArtworkUri.create(source, sourceGeneration, credentialGeneration, it, inventoryGeneration) },
        metadataResolved = true,
        albumArtist = albumArtist,
    )
}

private class NetworkInventoryEntryBuilder(private val metadataReader: NetworkMetadataReader) {
    suspend fun build(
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

}

private val TRACK_PREFIX = Regex("^(\\d{1,3})[ ._-]")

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

private fun Throwable.toProbeResult(): NetworkProbeResult {
    if (this is NetworkLocalNetworkPermissionException) {
        return NetworkProbeResult(NetworkAvailability.LocalNetworkPermissionRequired, this::class.simpleName)
    }
    return NetworkProbeResult(
        availability = remoteIoFailureKind().toNetworkAvailability(),
        message = this::class.simpleName,
    )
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

private fun selectNetworkArtworkCandidates(entries: List<NetworkFileEntry>): Map<String, NetworkArtworkCandidate> {
    val candidates = LinkedHashMap<String, NetworkArtworkCandidate>()
    entries.forEach { entry ->
        if (entry.isDirectory) return@forEach
        val priority = entry.artworkPriorityOrNull() ?: return@forEach
        val directory = entry.path.substringBeforeLast('/', "")
        val current = candidates[directory]
        if (current == null || priority < current.priority) {
            candidates[directory] = NetworkArtworkCandidate(entry, priority)
        }
    }
    return candidates
}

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
        val target = directory.resolve("${networkArtworkCacheKey(source, entry)}.$extension")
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
                val listedEtag = entry.etag?.trim()?.takeIf(STRONG_ARTWORK_ETAG::matches)
                if (listedEtag != null && handle.webDavRevision?.etag != listedEtag) return false
                val openedSize = handle.webDavRevision?.totalLength ?: handle.smbRevision?.totalLength
                if (entry.sizeBytes != null && openedSize != null && entry.sizeBytes != openedSize) return false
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
            completed = total > 0L && (entry.sizeBytes == null || total == entry.sizeBytes)
            return completed
        } finally {
            if (!completed) temporary.delete()
        }
    }

    private companion object {
        val STRONG_ARTWORK_ETAG = Regex("\"[^\"\\x00-\\x20\\x7f]*\"")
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

internal fun networkArtworkCacheKey(source: NetworkLibrarySource, entry: NetworkFileEntry): String {
    val fields = listOf(
        "verified-artwork-v2",
        source.id,
        NetworkSourceIdentity.locationFingerprint(source),
        source.username,
        source.credentialKey,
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
    val continuationSourceIds: Set<String> = emptySet(),
)

private class NetworkScanSupersededException : IOException("Network scan was superseded")

private data class NetworkLibrarySourceScanResult(
    val songs: List<Song>,
    val isComplete: Boolean,
    val needsContinuation: Boolean = false,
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
