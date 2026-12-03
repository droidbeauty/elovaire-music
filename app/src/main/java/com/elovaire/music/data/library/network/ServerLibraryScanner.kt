package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.library.db.ServerLibraryTrackEntity
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.Locale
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
                NetworkLibrarySourceScanResult(inventory.serverLibrary.load(source).map {
                    it.toServerSong(source, sourceGeneration, credentialGeneration, generation)
                },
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

