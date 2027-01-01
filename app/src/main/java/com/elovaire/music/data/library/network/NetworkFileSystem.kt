package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.core.runBestEffort
import android.content.Context
import elovaire.music.droidbeauty.app.data.artwork.invalidateServerArtwork
import elovaire.music.droidbeauty.app.data.artwork.invalidateNetworkEmbeddedArtwork
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import java.io.IOException
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

internal sealed interface NetworkListingResult {
    val entries: List<NetworkFileEntry>

    data class Complete(override val entries: List<NetworkFileEntry>) : NetworkListingResult

    data class Incomplete(
        override val entries: List<NetworkFileEntry>,
        val reason: String,
        val failure: IOException? = null,
    ) : NetworkListingResult
}

/** A confirmed direct child and whether traversal may enter it. */
internal data class NetworkDirectoryChild(val entry: NetworkFileEntry, val canDescend: Boolean)

internal fun walkNetworkDirectories(
    root: String,
    protocol: NetworkLibraryProtocol,
    maxEntries: Int,
    maxDepth: Int,
    list: (String) -> List<NetworkDirectoryChild>,
): NetworkListingResult {
    val webDav = protocol == NetworkLibraryProtocol.WebDav
    require(webDav || protocol == NetworkLibraryProtocol.Sftp)
    val entries = ArrayList<NetworkFileEntry>()
    val pending = ArrayDeque<Pair<String, Int>>()
    val visited = if (webDav) hashSetOf<String>() else null
    var incomplete: String? = null
    pending.addLast(root to 0)
    while (pending.isNotEmpty()) {
        if (webDav && entries.size >= maxEntries) {
            return NetworkListingResult.Incomplete(entries, incomplete ?: "entry-budget")
        }
        val (path, depth) = pending.removeFirst()
        val directory = if (webDav) NetworkPathPolicy.normalizeRelativePath(path) else path
        if (visited != null) {
            if (!visited.add(directory)) continue
            if (visited.size > MAX_WEB_DAV_DIRECTORIES) return NetworkListingResult.Incomplete(entries, "directory-budget")
        }
        val children = try {
            list(directory)
        } catch (failure: IOException) {
            if (!webDav || entries.isEmpty() || Thread.currentThread().isInterrupted) throw failure
            return NetworkListingResult.Incomplete(entries, "directory-failure", failure)
        }
        for (child in children) {
            if (entries.size >= maxEntries) return NetworkListingResult.Incomplete(entries, "entry-budget")
            entries.add(child.entry)
            if (!child.canDescend) continue
            if (depth < maxDepth) {
                pending.addLast(child.entry.path to depth + 1)
            } else if (webDav) {
                incomplete = "depth-budget"
            } else {
                return NetworkListingResult.Incomplete(entries, "depth-budget")
            }
        }
    }
    return incomplete?.let { NetworkListingResult.Incomplete(entries, it) } ?: NetworkListingResult.Complete(entries)
}

private const val MAX_WEB_DAV_DIRECTORIES = 25_000

internal interface NetworkFileSystem {
    val supportsDirectoryListing: Boolean get() = false
    fun probeBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
    ): NetworkProbeResult

    fun listBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        maxEntries: Int = 100_000,
        maxDepth: Int = 32,
    ): NetworkListingResult

    /** Lists one complete directory. Implementations must fail rather than return a truncated directory. */
    fun listDirectoryBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        directory: String,
    ): List<NetworkDirectoryChild> = throw IOException("Directory listing is unavailable for this protocol")

    fun openBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        position: Long,
        length: Long,
    ): NetworkReadHandle

    fun replaceBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        path: String,
        expectedOriginal: File,
        replacement: File,
        operationId: String,
        recordTemporary: (String) -> Unit,
        resolveTemporary: () -> Unit,
        onCommitStarting: () -> Unit,
    ) {
        throw IOException("Safe replacement is unavailable for this network protocol")
    }

    fun cleanupTemporaryBlocking(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
        targetPath: String,
        temporaryPath: String,
        operationId: String,
        expectedFiles: List<File>,
        onDeleteStarting: () -> Unit,
    ) {
        throw IOException("Safe network cleanup is unavailable for this protocol")
    }

    fun invalidate(sourceId: String) = Unit

    fun invalidateAll() = Unit

    fun release() = Unit
}

private fun NetworkFileSystem.openValidated(
    source: NetworkLibrarySource,
    credentials: NetworkCredentials,
    path: String,
    position: Long,
    length: Long,
    purpose: NetworkReadPurpose,
    expected: NetworkResourceRevision?,
): NetworkReadHandle {
    return when (expected) {
        is NetworkWebDavRevision -> (this as? WebDavNetworkFileSystem)
            ?.openWithRevision(source, credentials, path, position, length, expected)
            ?: throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Network revision validation is unavailable")
        is NetworkSmbRevision -> (this as? SmbNetworkFileSystem)
            ?.openWithRevision(source, credentials, path, position, length, expected)
            ?: throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Network revision validation is unavailable")
        is NetworkServerRevision -> throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol,
            "Server item revisions cannot be used with a filesystem path")
        null -> if ((purpose == NetworkReadPurpose.Playback || purpose == NetworkReadPurpose.Download) &&
            this is SmbNetworkFileSystem) {
            openWithRevision(source, credentials, path, position, length, null)
        } else {
            openBlocking(source, credentials, path, position, length)
        }
    }
}

private fun NetworkReadIdentity.matchesSource(
    source: NetworkLibrarySource,
    sourceGeneration: Long,
    credentialGeneration: Long,
): Boolean = this.source == source && this.sourceGeneration == sourceGeneration &&
    this.credentialGeneration == credentialGeneration

private fun webDavPlaybackRecovery(
    purpose: NetworkReadPurpose,
    fileSystem: NetworkFileSystem,
    handle: NetworkReadHandle,
    position: Long,
    source: NetworkLibrarySource,
    credentials: NetworkCredentials,
    path: String,
    isCurrentHandle: () -> Boolean,
    invalidationFailure: () -> NetworkRemoteIoException?,
): NetworkRecoveringInputStream? {
    return if (purpose == NetworkReadPurpose.Playback && fileSystem is WebDavNetworkFileSystem &&
        handle.webDavRevision != null && handle.length != null
    ) {
        val cancellation = NetworkOpenCancellation()
        NetworkRecoveringInputStream(handle, position, handle.webDavRevision, isCurrentHandle,
            invalidationFailure = { invalidationFailure() ?: networkSourceChangedFailure() },
            reopen = { offset, remaining, revision ->
                fileSystem.openWithRevision(source, credentials, path, offset, remaining, revision, cancellation)
            },
            cancelOpen = cancellation::cancel,
        )
    } else null
}

private fun NetworkReadPurpose.resourceKind(): BackendResourceKind = when (this) {
    NetworkReadPurpose.Playback -> BackendResourceKind.ActiveNetworkPlaybackRead
    NetworkReadPurpose.Download -> BackendResourceKind.ActiveNetworkRead
    NetworkReadPurpose.Metadata -> BackendResourceKind.ActiveNetworkMetadataRead
    NetworkReadPurpose.Artwork -> BackendResourceKind.ActiveNetworkArtworkRead
    NetworkReadPurpose.Listing -> BackendResourceKind.ActiveNetworkRead
}

// Resource acquisition may fail with any throwable; the open handle must still be closed.
@Suppress("TooGenericExceptionCaught")
private fun acquireHandleResource(
    resourceTracker: BackendResourceTracker,
    purpose: NetworkReadPurpose,
    handle: NetworkReadHandle,
): java.io.Closeable {
    return try {
        resourceTracker.acquire(purpose.resourceKind())
    } catch (failure: Throwable) {
        try {
            handle.close()
        } catch (closeFailure: Throwable) {
            if (closeFailure !== failure) failure.addSuppressed(closeFailure)
        }
        throw failure
    }
}

internal class NetworkFileSystemRegistry(
    sourceStore: NetworkLibrarySourceStore,
    credentialStore: NetworkCredentialStore,
    private val fileSystems: Map<NetworkLibraryProtocol, NetworkFileSystem>,
    localNetworkAccessAllowed: () -> Boolean = { true },
    applicationContext: Context? = null,
    private val resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
    serverSourceProvider: (NetworkLibrarySource, NetworkCredentials) -> RemoteMusicSource = ::remoteMusicSource,
) : NetworkSourceSessionRegistry(sourceStore, credentialStore, localNetworkAccessAllowed, serverSourceProvider) {
    private val operationAdmission = NetworkOperationAdmission(resourceTracker = resourceTracker)
    private val activeHandlesLock = Any()
    private val activeHandles = Collections.newSetFromMap(IdentityHashMap<NetworkReadHandle, Boolean>())
    private val _recoveryGeneration = MutableStateFlow(0L)
    val recoveryGeneration = _recoveryGeneration.asStateFlow()
    private val connectivityStateLock = Any()
    private var lastConnectivityGeneration = 0L
    private val connectivityObserver = applicationContext?.let { context ->
        NetworkConnectivityObserver(
            context = context,
            localNetworkAccessAllowed = localNetworkAccessAllowed,
            onStateChanged = { state ->
                synchronized(connectivityStateLock) {
                    if (released.get() ||
                        !shouldApplyNetworkConnectivityGeneration(lastConnectivityGeneration, state.generation)
                    ) return@synchronized
                    lastConnectivityGeneration = state.generation
                    permissionAllowed.set(state.localNetworkAccessAllowed)
                    networkGeneration.incrementAndGet()
                    invalidateAll()
                    if (state.networkAvailable && !state.networkBlocked && state.localNetworkAccessAllowed) {
                        _recoveryGeneration.value = state.generation
                    }
                }
            },
        )
    }

    fun isCurrentServerArtwork(reference: ServerArtworkReference): Boolean {
        if (released.get()) return false
        val source = source(reference.sourceId) ?: return false
        if (reference.embedded && (!permissionAllowed.get() || !localNetworkAccessAllowed())) return false
        val serverProtocol = source.protocol == NetworkLibraryProtocol.OpenSubsonic ||
            source.protocol == NetworkLibraryProtocol.Jellyfin
        return source.enabled && (serverProtocol != reference.embedded) &&
            serverInventoryScope(source) == reference.sourceScope
    }

    fun serverArtworkBlocking(reference: ServerArtworkReference, size: Int): ByteArray {
        checkLocalNetworkAccess()
        if (!isCurrentServerArtwork(reference)) throw networkSourceChangedFailure()
        val source = source(reference.sourceId) ?: throw networkSourceChangedFailure()
        val capturedSourceGeneration = sourceGeneration(source.id)
        val capturedCredentialGeneration = credentialGeneration(source)
        val credentials = credentials(source) ?: throw NetworkRemoteIoException(
            RemoteIoFailureKind.Authentication, "Network library credentials are unavailable")
        val transportGeneration = networkGeneration()
        fun current(): Boolean = isCurrentServerArtwork(reference) && isCurrent(source, capturedSourceGeneration) &&
            credentialGeneration(source) == capturedCredentialGeneration && networkGeneration() == transportGeneration
        return operationAdmission.withPermit(NetworkReadPurpose.Artwork) {
            resourceTracker.acquire(BackendResourceKind.ActiveNetworkArtworkRead).use {
                checkLocalNetworkAccess()
                if (!current()) throw networkSourceChangedFailure()
                val backend = serverSourceBlocking(source, credentials)
                val bytes = try {
                    backend.artwork(reference.artworkId, size)
                } catch (failure: NetworkRemoteIoException) {
                    if (failure.kind != RemoteIoFailureKind.Authentication) throw failure
                    evictServerSource(source.id, backend)
                    if (source.protocol != NetworkLibraryProtocol.Jellyfin || !current()) throw failure
                    val renewed = serverSourceBlocking(source, credentials)
                    try {
                        renewed.artwork(reference.artworkId, size)
                    } catch (retryFailure: NetworkRemoteIoException) {
                        if (retryFailure.kind == RemoteIoFailureKind.Authentication) evictServerSource(source.id, renewed)
                        throw retryFailure
                    }
                }
                if (!current()) throw networkSourceChangedFailure()
                bytes
            }
        }
    }

    fun requireListingAccess() {
        checkLocalNetworkAccess()
    }

    /** Captures the authorization and transport generation for a validator-less snapshot. */
    fun snapshotAccessCheck(sourceId: String): () -> Unit {
        fun requireAccess() {
            if (released.get()) throw networkSourceChangedFailure()
            try {
                checkLocalNetworkAccess()
            } catch (failure: IllegalStateException) {
                if (released.get()) throw networkSourceChangedFailure()
                throw failure
            }
        }
        requireAccess()
        val source = source(sourceId)?.takeIf { it.enabled } ?: throw networkSourceChangedFailure()
        val sourceVersion = sourceGeneration(sourceId)
        val credentialVersion = credentialGeneration(source)
        val routeVersion = networkGeneration()
        val check = {
            requireAccess()
            if (!isCurrent(source, sourceVersion) || credentialGeneration(source) != credentialVersion ||
                networkGeneration() != routeVersion
            ) throw networkSourceChangedFailure()
        }
        check()
        return check
    }

    fun requireCurrentReadIdentity(identity: NetworkReadIdentity) {
        networkHandleInvalidation(
            released = released.get(),
            permissionAllowed = permissionAllowed.get() && localNetworkAccessAllowed(),
            sourceCurrent = sourceStore.isCurrent(identity.source, identity.sourceGeneration),
            credentialsCurrent = credentialStore.generation(identity.source.credentialKey) == identity.credentialGeneration,
            networkCurrent = networkGeneration.get() == identity.networkGeneration,
        )?.let { throw it }
    }

    suspend fun <T> withServerListingPermit(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        val acquired = AtomicReference<NetworkOperationAdmission.Permit?>()
        try {
            try {
                runInterruptible { acquired.set(operationAdmission.acquire(NetworkReadPurpose.Listing)) }
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                throw failure
            }
            resourceTracker.acquire(BackendResourceKind.ActiveNetworkListing).use {
                checkLocalNetworkAccess()
                block()
            }
        } finally {
            acquired.getAndSet(null)?.close()
        }
    }

    fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials): NetworkProbeResult {
        if (!checkLocalNetworkAccess(throwOnDenied = false)) {
            return NetworkProbeResult(NetworkAvailability.LocalNetworkPermissionRequired)
        }
        return operationAdmission.withPermit(NetworkReadPurpose.Listing) {
            val resource = resourceTracker.acquire(BackendResourceKind.ActiveNetworkListing)
            try {
                if (!checkLocalNetworkAccess(throwOnDenied = false)) {
                    return@withPermit NetworkProbeResult(NetworkAvailability.LocalNetworkPermissionRequired)
                }
                if (source.protocol == NetworkLibraryProtocol.OpenSubsonic || source.protocol == NetworkLibraryProtocol.Jellyfin) {
                    networkOperationResult(attempt = {
                        val backend = serverSourceBlocking(source, credentials)
                        try {
                            backend.probe()
                        } catch (failure: NetworkRemoteIoException) {
                            if (failure.kind != RemoteIoFailureKind.Authentication) throw failure
                            evictServerSource(source.id, backend)
                            if (source.protocol != NetworkLibraryProtocol.Jellyfin) throw failure
                            val renewed = serverSourceBlocking(source, credentials)
                            try {
                                renewed.probe()
                            } catch (retryFailure: NetworkRemoteIoException) {
                                if (retryFailure.kind == RemoteIoFailureKind.Authentication) evictServerSource(source.id, renewed)
                                throw retryFailure
                            }
                        }
                        NetworkProbeResult(NetworkAvailability.Available)
                    }, onFailure = {
                        NetworkProbeResult(it.remoteIoFailureKind().toNetworkAvailability(), it::class.simpleName)
                    })
                } else {
                    fileSystems[source.protocol]?.probeBlocking(source, credentials)
                        ?: NetworkProbeResult(NetworkAvailability.Misconfigured, "Protocol is unavailable")
                }
            } finally {
                resource.close()
            }
        }
    }

    fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials): NetworkListingResult {
        checkLocalNetworkAccess()
        return operationAdmission.withPermit(NetworkReadPurpose.Listing) {
            val resource = resourceTracker.acquire(BackendResourceKind.ActiveNetworkListing)
            try {
                checkLocalNetworkAccess()
                fileSystems[source.protocol]?.listBlocking(source, credentials)
                    ?: throw IOException("Network protocol is unavailable")
            } finally {
                resource.close()
            }
        }
    }

    fun supportsDirectoryListing(source: NetworkLibrarySource): Boolean =
        fileSystems[source.protocol]?.supportsDirectoryListing == true

    fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, directory: String): List<NetworkDirectoryChild> {
        checkLocalNetworkAccess()
        return operationAdmission.withPermit(NetworkReadPurpose.Listing) {
            val resource = resourceTracker.acquire(BackendResourceKind.ActiveNetworkListing)
            try {
                checkLocalNetworkAccess()
                fileSystems[source.protocol]?.listDirectoryBlocking(source, credentials, directory)
                    ?: throw IOException("Network protocol is unavailable")
            } finally {
                resource.close()
            }
        }
    }

    fun replaceBlocking(
        sourceId: String,
        path: String,
        expectedOriginal: File,
        replacement: File,
        operationId: String,
        expectedSourceFingerprint: String,
        recordTemporary: (String) -> Unit,
        resolveTemporary: () -> Unit,
        onCommitStarting: () -> Unit,
    ) {
        checkLocalNetworkAccess()
        val transportGeneration = networkGeneration.get()
        val source = source(sourceId) ?: throw IOException("Network library source is unavailable")
        if (NetworkSourceIdentity.locationFingerprint(source) != expectedSourceFingerprint) {
            throw IOException("Network library source changed during editing")
        }
        val sourceGeneration = sourceGeneration(sourceId)
        val credentialGeneration = credentialStore.generation(source.credentialKey)
        val credentials = credentials(source) ?: throw IOException("Network library credentials are unavailable")
        fun requireCurrent() {
            checkLocalNetworkAccess()
            if (!isCurrent(source, sourceGeneration) ||
                credentialStore.generation(source.credentialKey) != credentialGeneration ||
                networkGeneration.get() != transportGeneration
            ) throw IOException("Network library source changed during editing")
        }
        operationAdmission.withPermit(NetworkReadPurpose.Metadata) {
            requireCurrent()
            val fileSystem = fileSystems[source.protocol] ?: throw IOException("Network protocol is unavailable")
            fileSystem.replaceBlocking(source, credentials, path, expectedOriginal, replacement, operationId,
                recordTemporary, resolveTemporary) {
                requireCurrent()
                onCommitStarting()
            }
        }
    }

    fun cleanupTemporaryBlocking(
        sourceId: String,
        targetPath: String,
        temporaryPath: String,
        operationId: String,
        expectedSourceFingerprint: String,
        expectedFiles: List<File>,
    ) {
        checkLocalNetworkAccess()
        val transportGeneration = networkGeneration.get()
        val source = source(sourceId) ?: throw IOException("Network library source is unavailable")
        if (NetworkSourceIdentity.locationFingerprint(source) != expectedSourceFingerprint) {
            throw IOException("Network library source changed during recovery")
        }
        val sourceGeneration = sourceGeneration(sourceId)
        val credentialGeneration = credentialStore.generation(source.credentialKey)
        val credentials = credentials(source) ?: throw IOException("Network library credentials are unavailable")
        fun requireCurrent() {
            checkLocalNetworkAccess()
            if (!isCurrent(source, sourceGeneration) ||
                credentialStore.generation(source.credentialKey) != credentialGeneration ||
                networkGeneration.get() != transportGeneration
            ) throw IOException("Network library source changed during recovery")
        }
        operationAdmission.withPermit(NetworkReadPurpose.Metadata) {
            requireCurrent()
            val fileSystem = fileSystems[source.protocol] ?: throw IOException("Network protocol is unavailable")
            fileSystem.cleanupTemporaryBlocking(source, credentials, targetPath, temporaryPath, operationId,
                expectedFiles, ::requireCurrent)
        }
    }

    fun openBlocking(
        sourceId: String,
        path: String,
        position: Long,
        length: Long,
        purpose: NetworkReadPurpose,
        expectedIdentity: NetworkReadIdentity? = null,
    ): NetworkReadHandle {
        checkLocalNetworkAccess()
        val currentNetworkGeneration = networkGeneration.get()
        val sourceRecord = source(sourceId) ?: throw NetworkRemoteIoException(
            kind = RemoteIoFailureKind.SourceRemoved,
            message = "Network library source is unavailable",
        )
        val credentialGeneration = credentialStore.generation(sourceRecord.credentialKey)
        val credentialRecord = credentials(sourceRecord) ?: throw NetworkRemoteIoException(
            kind = RemoteIoFailureKind.Authentication,
            message = "Network library credentials are unavailable",
        )
        val sourceGeneration = sourceGeneration(sourceId)
        if (expectedIdentity != null && !expectedIdentity.matchesSource(sourceRecord, sourceGeneration, credentialGeneration)) {
            throw NetworkRemoteIoException(RemoteIoFailureKind.SourceRemoved, "Network playback source changed")
        }
        val permit = operationAdmission.acquire(purpose)
        var handedOff = false
        return try {
            checkLocalNetworkAccess()
            val invalidationFailure = {
                networkHandleInvalidation(
                    released = this@NetworkFileSystemRegistry.released.get(),
                    permissionAllowed = permissionAllowed.get(),
                    sourceCurrent = isCurrent(sourceRecord, sourceGeneration),
                    credentialsCurrent = credentialStore.generation(sourceRecord.credentialKey) == credentialGeneration,
                    networkCurrent = networkGeneration.get() == currentNetworkGeneration,
                )
            }
            invalidationFailure()?.let { throw it }
            val fileSystem = fileSystems[sourceRecord.protocol] ?: throw IOException("Network protocol is unavailable")
            val handle = fileSystem.openValidated(
                sourceRecord, credentialRecord, path, position, length, purpose, expectedIdentity?.revision,
            )
            val isCurrentHandle = { invalidationFailure() == null }
            requireCurrentNetworkHandle(handle,
                invalidationFailure = { invalidationFailure() ?: networkSourceChangedFailure() },
                isCurrent = isCurrentHandle,
            )
            val released = AtomicBoolean(false)
            val resource = acquireHandleResource(resourceTracker, purpose, handle)
            val handleReference = java.util.concurrent.atomic.AtomicReference<NetworkReadHandle?>()
            val recovery = webDavPlaybackRecovery(
                purpose, fileSystem, handle, position, sourceRecord, credentialRecord, path,
                isCurrentHandle, invalidationFailure,
            )
            val wrapped = NetworkReadHandle(
                input = if (purpose == NetworkReadPurpose.Playback &&
                    sourceRecord.protocol == NetworkLibraryProtocol.Smb && handle.length != null
                ) {
                    NetworkPlaybackReadAhead(handle.input, handle.length,
                        failure = { invalidationFailure() ?: networkSourceChangedFailure() },
                        isCurrent = isCurrentHandle)
                } else {
                    recovery ?: NetworkGenerationGuardInputStream(handle.input,
                        failure = { invalidationFailure() ?: networkSourceChangedFailure() },
                        isCurrent = isCurrentHandle)
                },
                length = handle.length,
                webDavRevision = handle.webDavRevision,
                smbRevision = handle.smbRevision,
                readIdentity = (handle.webDavRevision ?: handle.smbRevision)?.let {
                    NetworkReadIdentity(sourceRecord, sourceGeneration, credentialGeneration, it, currentNetworkGeneration)
                },
                closeHandle = {
                    if (released.compareAndSet(false, true)) {
                        try {
                            if (recovery == null) handle.closeHandle()
                        } finally {
                            permit.release()
                            resource.close()
                            synchronized(activeHandlesLock) {
                                handleReference.get()?.let(activeHandles::remove)
                            }
                        }
                    }
                },
            )
            handleReference.set(wrapped)
            synchronized(activeHandlesLock) {
                if (this@NetworkFileSystemRegistry.released.get()) {
                    wrapped.close()
                    throw NetworkRemoteIoException(
                        kind = RemoteIoFailureKind.SourceRemoved,
                        message = "Network registry is released",
                    )
                }
                activeHandles += wrapped
            }
            wrapped.also { handedOff = true }
        } finally {
            if (!handedOff) permit.release()
        }
    }

    fun openResourceBlocking(
        sourceId: String,
        resource: NetworkResourceReference,
        position: Long,
        length: Long,
        purpose: NetworkReadPurpose,
        expectedIdentity: NetworkReadIdentity? = null,
    ): NetworkReadHandle = when (resource) {
        is NetworkResourceReference.FilePath -> openBlocking(sourceId, resource.path, position, length, purpose, expectedIdentity)
        is NetworkResourceReference.ServerItem -> openServerItemBlocking(sourceId, resource.itemId, position, length, purpose, expectedIdentity)
    }

    fun openServerItemBlocking(
        sourceId: String,
        itemId: String,
        position: Long,
        length: Long,
        purpose: NetworkReadPurpose,
        expectedIdentity: NetworkReadIdentity? = null,
    ): NetworkReadHandle {
        checkLocalNetworkAccess()
        if (length == 0L) return NetworkReadHandle.empty()
        val transportGeneration = networkGeneration.get()
        val source = source(sourceId) ?: throw networkSourceChangedFailure()
        requireServerItemProtocol(source)
        val sourceGeneration = sourceGeneration(sourceId)
        val credentialGeneration = credentialStore.generation(source.credentialKey)
        val credentials = credentials(source) ?: throw NetworkRemoteIoException(
            RemoteIoFailureKind.Authentication, "Network library credentials are unavailable",
        )
        if (expectedIdentity != null && !expectedIdentity.matchesSource(source, sourceGeneration, credentialGeneration)) {
            throw networkSourceChangedFailure()
        }
        val representation = if (purpose == NetworkReadPurpose.Download) "download" else "stream"
        val expected = expectedServerOriginalRevision(expectedIdentity, itemId, representation)
        val permit = operationAdmission.acquire(purpose)
        var handedOff = false
        try {
            val invalidationFailure = {
                networkHandleInvalidation(released.get(), permissionAllowed.get() && localNetworkAccessAllowed(),
                    isCurrent(source, sourceGeneration), credentialStore.generation(source.credentialKey) == credentialGeneration,
                    networkGeneration.get() == transportGeneration)
            }
            invalidationFailure()?.let { throw it }
            val backend = serverSourceBlocking(source, credentials)
            val read = try {
                backend.openOriginal(itemId, position, length, expected, purpose)
            } catch (failure: NetworkRemoteIoException) {
                if (failure.kind != RemoteIoFailureKind.Authentication) throw failure
                evictServerSource(sourceId, backend)
                if (source.protocol != NetworkLibraryProtocol.Jellyfin) throw failure
                invalidationFailure()?.let { throw it }
                // A Jellyfin access token can expire independently of the stored credentials.
                // Retry once with a fresh session; a rejected login is surfaced to the caller.
                val renewed = serverSourceBlocking(source, credentials)
                try {
                    renewed.openOriginal(itemId, position, length, expected, purpose)
                } catch (retryFailure: NetworkRemoteIoException) {
                    if (retryFailure.kind == RemoteIoFailureKind.Authentication) evictServerSource(sourceId, renewed)
                    throw retryFailure
                }
            }
            if (expected != null && read.revision != expected) {
                read.close()
                throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Server media revision changed")
            }
            val revision = read.revision?.let { NetworkServerRevision(itemId, it.etag, it.totalLength, representation) }
            val raw = NetworkReadHandle(read.input, read.length, serverRevision = revision, closeHandle = read::close)
            val isCurrentHandle = { invalidationFailure() == null }
            requireCurrentNetworkHandle(raw, { invalidationFailure() ?: networkSourceChangedFailure() }, isCurrentHandle)
            val resource = acquireHandleResource(resourceTracker, purpose, raw)
            val closed = AtomicBoolean(false)
            val handleReference = java.util.concurrent.atomic.AtomicReference<NetworkReadHandle?>()
            val wrapped = NetworkReadHandle(
                input = NetworkGenerationGuardInputStream(raw.input,
                    failure = { invalidationFailure() ?: networkSourceChangedFailure() }, isCurrent = isCurrentHandle),
                length = raw.length,
                serverRevision = revision,
                readIdentity = revision?.let { NetworkReadIdentity(source, sourceGeneration, credentialGeneration, it, transportGeneration) },
                closeHandle = {
                    if (closed.compareAndSet(false, true)) {
                        try { raw.closeHandle() } finally {
                            permit.release()
                            resource.close()
                            synchronized(activeHandlesLock) { handleReference.get()?.let(activeHandles::remove) }
                        }
                    }
                },
            )
            handleReference.set(wrapped)
            synchronized(activeHandlesLock) {
                if (released.get()) {
                    wrapped.close()
                    throw networkSourceChangedFailure()
                }
                activeHandles += wrapped
            }
            handedOff = true
            return wrapped
        } finally {
            if (!handedOff) permit.release()
        }
    }

    fun invalidate(sourceId: String) {
        invalidateServerArtwork(sourceId)
        evictServerSource(sourceId)
        fileSystems.values.forEach { it.invalidate(sourceId) }
    }

    fun invalidateAll() {
        invalidateNetworkEmbeddedArtwork()
        try {
            clearServerSources()
        } finally {
            fileSystems.values.forEach(NetworkFileSystem::invalidateAll)
        }
    }

    fun start() {
        synchronized(connectivityStateLock) {
            if (!released.get()) connectivityObserver?.start()
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        invalidateServerArtwork(null)
        try {
            clearServerSources()
        } finally {
            synchronized(connectivityStateLock) { connectivityObserver?.close() }
            operationAdmission.close()
            val handles = synchronized(activeHandlesLock) {
                activeHandles.toList().also { activeHandles.clear() }
            }
            handles.forEach { handle -> runBestEffort { handle.close() } }
            releaseNetworkFileSystems(fileSystems.values)
        }
    }

    override fun checkLocalNetworkAccess(throwOnDenied: Boolean): Boolean {
        check(!released.get()) { "Network file-system registry is released" }
        connectivityObserver?.syncPermission()
        val allowed = synchronized(connectivityStateLock) {
            val allowed = localNetworkAccessAllowed()
            if (!released.get() && permissionAllowed.getAndSet(allowed) != allowed) {
                networkGeneration.incrementAndGet()
                invalidateAll()
            }
            allowed
        }
        if (!allowed && throwOnDenied) throw NetworkLocalNetworkPermissionException()
        return allowed
    }


}

private fun requireServerItemProtocol(source: NetworkLibrarySource) {
    if (source.protocol != NetworkLibraryProtocol.OpenSubsonic && source.protocol != NetworkLibraryProtocol.Jellyfin) {
        throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Source does not support server items")
    }
}

internal fun releaseNetworkFileSystems(fileSystems: Collection<NetworkFileSystem>) {
    var failure: Throwable? = null
    fileSystems.distinct().forEach { fileSystem ->
        try {
            fileSystem.release()
        } catch (releaseFailure: Throwable) {
            if (failure == null) failure = releaseFailure else if (failure !== releaseFailure) {
                failure.addSuppressed(releaseFailure)
            }
        }
    }
    failure?.let { throw it }
}

internal fun shouldApplyNetworkConnectivityGeneration(
    currentGeneration: Long,
    incomingGeneration: Long,
): Boolean = incomingGeneration > currentGeneration

@Suppress("TooGenericExceptionCaught")
internal fun requireCurrentNetworkHandle(
    handle: NetworkReadHandle,
    invalidationFailure: () -> NetworkRemoteIoException = { networkSourceChangedFailure() },
    isCurrent: () -> Boolean,
) {
    if (isCurrent()) return
    val failure = invalidationFailure()
    try {
        handle.close()
    } catch (closeFailure: Exception) {
        if (closeFailure !== failure) failure.addSuppressed(closeFailure)
    }
    throw failure
}

internal inline fun <T> networkOperationResult(
    attempt: () -> T,
    onFailure: (Exception) -> T,
): T = try {
    attempt()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    onFailure(failure)
}

internal inline fun <T> consumeWhile(
    iterator: Iterator<T>,
    shouldContinue: () -> Boolean,
    consume: (T) -> Unit,
) {
    while (shouldContinue() && iterator.hasNext()) consume(iterator.next())
}

/** Reserves one slot for range reads so a directory crawl cannot consume all network capacity. */
internal class NetworkOperationAdmission(
    backgroundCapacity: Int = 3,
    playbackCapacity: Int = 2,
    private val maxWaitMs: Long = MAX_WAIT_MS,
    private val resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
) {
    init {
        require(backgroundCapacity > 0)
        require(playbackCapacity > 0)
        require(maxWaitMs >= 0L)
    }

    private val background = Semaphore(backgroundCapacity, true)
    // Crossfade/prebuffer can keep the outgoing and incoming player reading at once.
    private val playback = Semaphore(playbackCapacity, true)
    private val activeBackground = AtomicInteger()
    private val activePlayback = AtomicInteger()
    private val waitingBackground = AtomicInteger()
    private val waitingPlayback = AtomicInteger()
    private val closed = AtomicBoolean(false)
    private val waitingThreads = ConcurrentHashMap.newKeySet<Thread>()

    fun <T> withPermit(purpose: NetworkReadPurpose, block: () -> T): T {
        acquire(purpose).use {
            return block()
        }
    }

    fun acquire(purpose: NetworkReadPurpose): Permit {
        if (closed.get()) throw IOException("Network operation admission is closed")
        val semaphore = if (purpose == NetworkReadPurpose.Playback) playback else background
        val active = if (purpose == NetworkReadPurpose.Playback) activePlayback else activeBackground
        val waiting = if (purpose == NetworkReadPurpose.Playback) waitingPlayback else waitingBackground
        waiting.incrementAndGet()
        resourceTracker.adjust(purpose.waitingResourceKind(), 1)
        try {
            acquire(semaphore)
            active.incrementAndGet()
            return Permit(semaphore, active)
        } finally {
            waiting.decrementAndGet()
            resourceTracker.adjust(purpose.waitingResourceKind(), -1)
        }
    }

    private fun acquire(semaphore: Semaphore) {
        val thread = Thread.currentThread()
        waitingThreads += thread
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxWaitMs)
        try {
            if (closed.get()) throw IOException("Network operation admission is closed")
            val remainingNs = deadline - System.nanoTime()
            if (!semaphore.tryAcquire(remainingNs.coerceAtLeast(0L), TimeUnit.NANOSECONDS)) {
                throw IOException("Network operation capacity is temporarily exhausted")
            }
            if (closed.get()) {
                semaphore.release()
                throw IOException("Network operation admission is closed")
            }
            return
        } catch (interrupted: InterruptedException) {
            if (closed.get()) throw IOException("Network operation admission is closed", interrupted)
            Thread.currentThread().interrupt()
            throw IOException("Network operation admission interrupted", interrupted)
        } finally {
            waitingThreads.remove(thread)
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        waitingThreads.toList().forEach(Thread::interrupt)
    }

    internal data class Snapshot(
        val activeBackground: Int,
        val activePlayback: Int,
        val waitingBackground: Int,
        val waitingPlayback: Int,
    )

    fun snapshot(): Snapshot = Snapshot(
        activeBackground = activeBackground.get(),
        activePlayback = activePlayback.get(),
        waitingBackground = waitingBackground.get(),
        waitingPlayback = waitingPlayback.get(),
    )

    class Permit(
        private val semaphore: Semaphore,
        private val active: AtomicInteger?,
    ) : AutoCloseable {
        private val released = AtomicBoolean(false)

        fun release() {
            if (released.compareAndSet(false, true)) {
                active?.decrementAndGet()
                semaphore.release()
            }
        }

        override fun close() = release()
    }

    private companion object {
        const val MAX_WAIT_MS = 10_000L
    }
}

private fun NetworkReadPurpose.waitingResourceKind(): BackendResourceKind = when (this) {
    NetworkReadPurpose.Playback -> BackendResourceKind.WaitingNetworkPlaybackRead
    NetworkReadPurpose.Metadata,
    NetworkReadPurpose.Download,
    NetworkReadPurpose.Artwork,
    NetworkReadPurpose.Listing,
    -> BackendResourceKind.WaitingNetworkBackgroundRead
}

internal fun networkSourceChangedFailure() = NetworkRemoteIoException(
    RemoteIoFailureKind.SourceRemoved, "Network library source changed",
)

internal fun networkHandleInvalidation(
    released: Boolean,
    permissionAllowed: Boolean,
    sourceCurrent: Boolean,
    credentialsCurrent: Boolean,
    networkCurrent: Boolean,
): NetworkRemoteIoException? = when {
    released || !sourceCurrent || !credentialsCurrent -> networkSourceChangedFailure()
    !permissionAllowed -> NetworkLocalNetworkPermissionException()
    !networkCurrent -> NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "Network route changed")
    else -> null
}

private fun expectedServerOriginalRevision(
    identity: NetworkReadIdentity?,
    itemId: String,
    representation: String,
): ServerOriginalRevision? = identity?.revision?.let { revision ->
    if (revision !is NetworkServerRevision || revision.itemId != itemId || revision.representation != representation) {
        throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Server item identity changed")
    }
    ServerOriginalRevision(revision.etag, revision.totalLength)
}
