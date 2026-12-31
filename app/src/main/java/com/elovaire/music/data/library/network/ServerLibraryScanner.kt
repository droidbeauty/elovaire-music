package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.library.db.ServerLibraryTrackEntity
import elovaire.music.droidbeauty.app.data.library.db.ServerScanChangedException
import elovaire.music.droidbeauty.app.data.library.db.ServerScanCheckpointEntity
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.Locale
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class ServerLibraryScanner(
    private val registry: NetworkFileSystemRegistry,
    private val inventory: NetworkInventoryStore,
    private val clock: AppClock,
    private val ioDispatcher: CoroutineDispatcher,
    private val serverSourceProvider: (NetworkLibrarySource, NetworkCredentials) -> RemoteMusicSource,
    private val onAvailabilityChanged: (String, NetworkProbeResult) -> Unit,
) {
    suspend fun scan(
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
                val songs = inventory.serverLibrary.load(source).toServerSongs(
                    source, sourceGeneration, credentialGeneration, generation,
                )
                NetworkLibrarySourceScanResult(songs,
                    complete && isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration))
            }
        }
        return networkOperationResult(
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
                val (complete, checkpointed) = registry.withServerListingPermit {
                    var retriedAuthentication = false
                    var result: Pair<Boolean, Boolean>? = null
                    while (result == null) {
                        val server = runInterruptibleNetworkWork(ioDispatcher) { serverSourceProvider(source, credentials) }
                        try {
                            val finished = if (server is OpenSubsonicMusicSource) {
                                scanSubsonicBatch(source, server, sourceGeneration, credentialGeneration, transportGeneration)
                            } else if (server is JellyfinMusicSource) {
                                scanJellyfinBatch(source, server, sourceGeneration, credentialGeneration, transportGeneration)
                            } else {
                                server.visitTracks { tracks ->
                                    currentCoroutineContext().ensureActive()
                                    OfflineItemCoordination.withSource(source.id) {
                                        ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                                        registry.requireListingAccess()
                                        inventory.serverLibrary.merge(source, tracks)
                                    }
                                }
                                true
                            }
                            result = finished to (server is OpenSubsonicMusicSource || server is JellyfinMusicSource)
                        } catch (failure: NetworkRemoteIoException) {
                            if (source.protocol != NetworkLibraryProtocol.Jellyfin || retriedAuthentication ||
                                failure.kind != RemoteIoFailureKind.Authentication) throw failure
                            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                            registry.invalidate(source.id)
                            retriedAuthentication = true
                        }
                    }
                    result
                }
                if (!complete) return cached(complete = false).copy(needsContinuation = true)
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                if (!checkpointed) {
                    OfflineItemCoordination.withSource(source.id) {
                        ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                        inventory.serverLibrary.recordWalk(source, clock.wallTimeMs())
                    }
                }
                publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration,
                    NetworkProbeResult(NetworkAvailability.Available))
                cached(complete = true).let { it.copy(directlyObserved = it.isComplete) }
            },
            onFailure = { failure ->
                currentCoroutineContext().ensureActive()
                if (failure is NetworkRemoteIoException && failure.kind == RemoteIoFailureKind.Authentication) registry.invalidate(source.id)
                OfflineItemCoordination.withSource(source.id) {
                    if (isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) {
                        inventory.serverLibrary.invalidateWalk(source)
                        if (failure is ServerScanChangedException) failure.checkpoint?.let { inventory.serverLibrary.clearCheckpoint(it) }
                    }
                }
                publishAvailability(source, sourceGeneration, credentialGeneration, transportGeneration, failure.toProbeResult())
                cached(complete = false)
            },
        )
    }

    private suspend fun scanSubsonicBatch(source: NetworkLibrarySource, server: OpenSubsonicMusicSource,
        sourceGeneration: Long, credentialGeneration: Long, transportGeneration: Long): Boolean {
        suspend fun currentCheckpoint(): ServerScanCheckpointEntity = OfflineItemCoordination.withSource(source.id) {
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            val existing = inventory.serverLibrary.checkpoint(source)
            if (existing == null || existing.scope != serverInventoryScope(source)) {
                inventory.serverLibrary.startCheckpoint(source, existing)
            }
            requireNotNull(inventory.serverLibrary.checkpoint(source))
        }
        var checkpoint = currentCheckpoint()
        if (checkpoint.phase !in 0..1 || checkpoint.offset < 0 ||
            (checkpoint.anchorOffset == null) != (checkpoint.anchorHash == null)) throw ServerScanChangedException(checkpoint)
        checkpoint.anchorOffset?.let { offset ->
            if (offset < 0 || offset >= checkpoint.offset || idHash(server.trackPage(offset).map { it.id }) != checkpoint.anchorHash) {
                throw ServerScanChangedException(checkpoint)
            }
        }
        repeat(SERVER_SCAN_PAGE_BUDGET) {
            currentCoroutineContext().ensureActive()
            val page = server.trackPage(checkpoint.offset)
            val previous = checkpoint
            if (page.isEmpty() && previous.phase == 1) {
                OfflineItemCoordination.withSource(source.id) {
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    registry.requireListingAccess()
                    inventory.serverLibrary.finishCheckpoint(previous, clock.wallTimeMs())
                }
                return true
            }
            val next = if (page.isEmpty()) previous.copy(phase = 1, offset = 0, anchorOffset = null, anchorHash = null)
                else previous.copy(offset = try { Math.addExact(previous.offset, page.size) } catch (_: ArithmeticException) {
                    throw IOException("Server listing is too large")
                }, anchorOffset = previous.offset, anchorHash = idHash(page.map { it.id }))
            OfflineItemCoordination.withSource(source.id) {
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                registry.requireListingAccess()
                inventory.serverLibrary.commitPage(source, previous, next, page.map { it.id },
                    page.filterNot { it.isVideo }.map(OpenSubsonicTrack::toRemoteMusicTrack))
            }
            checkpoint = next
        }
        return false
    }

    private suspend fun scanJellyfinBatch(source: NetworkLibrarySource, server: JellyfinMusicSource,
        sourceGeneration: Long, credentialGeneration: Long, transportGeneration: Long): Boolean {
        val libraryIds = server.libraries().map { it.id }
        val libraryHash = idHash(libraryIds)
        var checkpoint = OfflineItemCoordination.withSource(source.id) {
            ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
            val existing = inventory.serverLibrary.checkpoint(source)
            if (existing == null || existing.scope != serverInventoryScope(source) || existing.librarySetHash != libraryHash) {
                inventory.serverLibrary.startCheckpoint(source, existing, bucketId = libraryIds.firstOrNull().orEmpty(),
                    librarySetHash = libraryHash)
            }
            requireNotNull(inventory.serverLibrary.checkpoint(source))
        }
        if (checkpoint.phase !in 0..1 || checkpoint.offset < 0 ||
            (checkpoint.anchorOffset == null) != (checkpoint.anchorHash == null) ||
            (checkpoint.bucketId.isNotEmpty() && checkpoint.bucketId !in libraryIds)) throw ServerScanChangedException(checkpoint)
        checkpoint.anchorOffset?.let { offset ->
            if (offset < 0 || offset >= checkpoint.offset) throw ServerScanChangedException(checkpoint)
            val anchor = server.trackPage(checkpoint.bucketId, offset)
            if (anchor.totalCount != checkpoint.expectedTotal || idHash(anchor.items.map { it.id }) != checkpoint.anchorHash) {
                throw ServerScanChangedException(checkpoint)
            }
        }
        repeat(SERVER_SCAN_PAGE_BUDGET) {
            currentCoroutineContext().ensureActive()
            val previous = checkpoint
            if (previous.bucketId.isEmpty() && previous.phase == 1) {
                if (idHash(server.libraries().map { it.id }) != libraryHash) throw ServerScanChangedException(previous)
                OfflineItemCoordination.withSource(source.id) {
                    ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                    registry.requireListingAccess()
                    inventory.serverLibrary.finishCheckpoint(previous, clock.wallTimeMs())
                }
                return true
            }
            val page = if (previous.bucketId.isEmpty()) null else server.trackPage(previous.bucketId, previous.offset)
            val next = nextJellyfinCheckpoint(previous, page, libraryIds)
            OfflineItemCoordination.withSource(source.id) {
                ensureCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)
                registry.requireListingAccess()
                inventory.serverLibrary.commitPage(source, previous, next, page?.items?.map { it.id }.orEmpty(),
                    page?.items?.map(JellyfinTrack::toRemoteMusicTrack).orEmpty())
            }
            checkpoint = next
        }
        return false
    }

    private fun isCurrent(source: NetworkLibrarySource, sourceGeneration: Long, credentialGeneration: Long,
        transportGeneration: Long): Boolean = registry.isCurrent(source, sourceGeneration) &&
        registry.credentialGeneration(source) == credentialGeneration && registry.networkGeneration() == transportGeneration

    private fun ensureCurrent(source: NetworkLibrarySource, sourceGeneration: Long, credentialGeneration: Long,
        transportGeneration: Long) {
        if (!isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) throw NetworkScanSupersededException()
    }

    private fun publishAvailability(source: NetworkLibrarySource, sourceGeneration: Long, credentialGeneration: Long,
        transportGeneration: Long, result: NetworkProbeResult) {
        if (isCurrent(source, sourceGeneration, credentialGeneration, transportGeneration)) onAvailabilityChanged(source.id, result)
    }
}

private const val SERVER_SCAN_PAGE_BUDGET = 10

private fun nextJellyfinCheckpoint(previous: ServerScanCheckpointEntity, page: JellyfinPage?,
    libraryIds: List<String>): ServerScanCheckpointEntity {
    if (page != null && (previous.expectedTotal != null && page.totalCount != previous.expectedTotal ||
            page.items.isEmpty() && previous.offset < page.totalCount)) throw ServerScanChangedException(previous)
    val end = try { Math.addExact(previous.offset, page?.items?.size ?: 0) } catch (_: ArithmeticException) {
        throw IOException("Server listing is too large")
    }
    if (page != null && end > page.totalCount) throw ServerScanChangedException(previous)
    if (page != null && end < page.totalCount) return previous.copy(offset = end, expectedTotal = page.totalCount,
        anchorOffset = previous.offset, anchorHash = idHash(page.items.map { it.id }))
    val nextBucket = libraryIds.getOrNull(libraryIds.indexOf(previous.bucketId) + 1)
    if (nextBucket != null) return previous.copy(bucketId = nextBucket, offset = 0, expectedTotal = null,
        anchorOffset = null, anchorHash = null)
    return previous.copy(phase = 1, bucketId = if (previous.phase == 0) libraryIds.firstOrNull().orEmpty() else "",
        offset = 0, expectedTotal = null, anchorOffset = null, anchorHash = null)
}

private fun idHash(ids: List<String>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    ids.forEach { id ->
        val bytes = id.toByteArray(Charsets.UTF_8)
        digest.update((bytes.size ushr 24).toByte())
        digest.update((bytes.size ushr 16).toByte())
        digest.update((bytes.size ushr 8).toByte())
        digest.update(bytes.size.toByte())
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal fun List<ServerLibraryTrackEntity>.toServerSongs(
    source: NetworkLibrarySource,
    sourceGeneration: Long,
    credentialGeneration: Long,
    inventoryGeneration: Long,
): List<Song> {
    val identityScope = serverSongIdentityScope(source)
    // Keep shared identifiers local to this inventory generation.
    val albumIds = HashMap<String, Long>()
    val artworkUris = HashMap<Pair<String, String>, android.net.Uri>()
    return map { track ->
        val albumIdentity = track.albumItemId ?: networkFingerprint(
            "${track.artist.length}:${track.artist}${track.album.length}:${track.album}",
        )
        val albumId = albumIds.getOrPut(albumIdentity) {
            NetworkSourceIdentity.songId(identityScope, "", "server-album:$albumIdentity")
        }
        val artUri = track.artworkId?.let { id ->
            artworkUris.getOrPut(track.sourceScope to id) {
                ServerArtworkUri.create(source, sourceGeneration, credentialGeneration, id, inventoryGeneration, track.sourceScope)
            }
        }
        track.toServerSong(source, identityScope, albumId, artUri)
    }
}

private fun ServerLibraryTrackEntity.toServerSong(
    source: NetworkLibrarySource,
    identityScope: String,
    albumId: Long,
    artUri: android.net.Uri?,
): Song {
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
        albumId = albumId,
        durationMs = durationMs.coerceAtLeast(0L),
        trackNumber = trackNumber.coerceAtLeast(0),
        discNumber = discNumber ?: 1,
        dateAddedSeconds = 0L,
        uri = NetworkResourceUri.createItem(source.id, itemId),
        artUri = artUri,
        metadataResolved = true,
        albumArtist = albumArtist,
    )
}

internal fun serverSongIdentityScope(source: NetworkLibrarySource): String =
    networkFingerprint(listOf(source.id, NetworkSourceIdentity.locationFingerprint(source), source.username)
        .joinToString("") { "${it.length}:$it" })

