package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.BaseDataSource
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadHandle
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkWebDavRevision
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadPurpose
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceReference
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaResolver
import elovaire.music.droidbeauty.app.data.library.network.OfflineResolvedRead
import elovaire.music.droidbeauty.app.data.library.network.OfflineFileHandle
import elovaire.music.droidbeauty.app.data.library.network.OfflineStoredFile
import elovaire.music.droidbeauty.app.data.library.network.remoteIoFailureKind
import elovaire.music.droidbeauty.app.core.releaseBestEffort
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.Closeable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Routes only Elovaire's network URI scheme to the protocol adapters. */
@UnstableApi
internal class NetworkDataSourceFactory(
    private val defaultFactory: DefaultDataSource.Factory,
    private val cacheProvider: () -> NetworkPlaybackCache? = { null },
    private val offlineResolverProvider: () -> OfflineMediaResolver? = { null },
    private val snapshotCleanupScope: CoroutineScope? = null,
    private val snapshotCleanupDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val registryProvider: () -> NetworkFileSystemRegistry,
) : DataSource.Factory {
    private val snapshotLock = Any()
    private val snapshots = mutableMapOf<NetworkPlaybackCache.SnapshotLease, android.net.Uri>()
    private var snapshotEpoch = 0L

    override fun createDataSource(): DataSource {
        return RoutingDataSource(defaultFactory, cacheProvider, offlineResolverProvider, registryProvider, this)
    }

    fun withoutSnapshots(): DataSource.Factory = NetworkDataSourceFactory(
        defaultFactory = defaultFactory,
        cacheProvider = cacheProvider,
        offlineResolverProvider = offlineResolverProvider,
        registryProvider = registryProvider,
    )

    internal fun snapshotEpoch(): Long = synchronized(snapshotLock) { snapshotEpoch }

    internal fun snapshotsEnabled(): Boolean = snapshotCleanupScope != null

    internal fun registerSnapshot(epoch: Long, uri: android.net.Uri, lease: NetworkPlaybackCache.SnapshotLease): Boolean =
        synchronized(snapshotLock) {
            if (snapshotCleanupScope == null || snapshotEpoch != epoch) false else {
                snapshots[lease] = uri
                true
            }
        }

    /** Invalidate first on the player thread, then remove files on the existing I/O scope. */
    internal fun retainSnapshots(uris: Set<android.net.Uri>) {
        val retired = synchronized(snapshotLock) {
            snapshotEpoch++
            val removed = snapshots.filterValues { it !in uris }.keys.toList()
            removed.forEach { snapshots.remove(it); it.invalidate() }
            removed
        }
        retire(retired)
    }

    internal fun removeSnapshot(lease: NetworkPlaybackCache.SnapshotLease) {
        val removed = synchronized(snapshotLock) {
            snapshots.remove(lease) != null
        }
        if (removed) {
            lease.invalidate()
            retire(listOf(lease))
        }
    }

    private fun retire(leases: List<NetworkPlaybackCache.SnapshotLease>) {
        if (leases.isEmpty()) return
        checkNotNull(snapshotCleanupScope).launch(snapshotCleanupDispatcher) {
            releaseBestEffort(*leases.map { lease -> { lease.close() } }.toTypedArray())
        }
    }
}

@UnstableApi
private class RoutingDataSource(
    private val defaultFactory: DefaultDataSource.Factory,
    private val cacheProvider: () -> NetworkPlaybackCache?,
    private val offlineResolverProvider: () -> OfflineMediaResolver?,
    private val registryProvider: () -> NetworkFileSystemRegistry,
    private val owner: NetworkDataSourceFactory,
) : BaseDataSource(true) {
    private var delegate: DataSource? = null
    private var networkHandle: NetworkReadHandle? = null
    private var offlineRead: OfflineResolvedRead? = null
    private var snapshot: Snapshot? = null
    private var snapshotRead: OfflineFileHandle? = null
    private var snapshotOperation: Closeable? = null
    private var cachedRead: NetworkCachedRead? = null
    private var networkStartPosition = 0L
    private var networkSourceId: String? = null
    private var networkResource: NetworkResourceReference? = null
    private var currentUri: android.net.Uri? = null
    private var networkTransferStarted = false
    private var networkBytesRemaining: Long? = null
    private var networkBytesConsumed = 0L
    private var identityUri: android.net.Uri? = null
    private var readIdentity: NetworkReadIdentity? = null
    private var offlineRevisionKey: String? = null
    private var unverifiedRemoteOpened = false

    override fun open(dataSpec: DataSpec): Long {
        close()
        currentUri = dataSpec.uri
        if (identityUri != dataSpec.uri) {
            snapshot?.let { owner.removeSnapshot(it.lease) }
            snapshot = null
            identityUri = dataSpec.uri
            readIdentity = null
            offlineRevisionKey = null
            unverifiedRemoteOpened = false
        }
        if (!NetworkResourceUri.isNetworkUri(dataSpec.uri)) {
            val local = defaultFactory.createDataSource()
            delegate = local
            return local.open(dataSpec)
        }
        snapshot?.let { return openSnapshot(dataSpec, it) }
        val sourceId = NetworkResourceUri.sourceId(dataSpec.uri)
            ?: throw IOException("Network media source is missing its source identity")
        val itemId = NetworkResourceUri.itemId(dataSpec.uri)
        if (itemId != null) return openServerItem(dataSpec, sourceId, itemId)
        val path = NetworkResourceUri.path(dataSpec.uri)
            ?: throw IOException("Network media source is missing its path")
        if (unverifiedRemoteOpened) {
            throw DataSourceException(NetworkRemoteIoException(RemoteIoFailureKind.Protocol,
                "Network media revision cannot be verified for reopening"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        openOffline(dataSpec, sourceId, NetworkResourceReference.FilePath(path))?.let { return it }
        transferInitializing(dataSpec)
        val epoch = owner.snapshotEpoch()
        val handle = try {
            registryProvider().openBlocking(
                sourceId = sourceId,
                path = path,
                position = dataSpec.position,
                length = dataSpec.length,
                purpose = NetworkReadPurpose.Playback,
                expectedIdentity = readIdentity,
            )
        } catch (failure: IOException) {
            throw failure.asNetworkDataSourceException()
        }
        val snapshotAccess = captureSnapshotAccess(dataSpec, sourceId, handle)
        if (readIdentity == null) readIdentity = handle.readIdentity
        if (handle.readIdentity == null) unverifiedRemoteOpened = true
        tryCreateSnapshot(dataSpec, sourceId, NetworkResourceReference.FilePath(path), handle, epoch, snapshotAccess)
            ?.let { return it }
        networkBytesRemaining = handle.length
        networkStartPosition = dataSpec.position
        networkSourceId = sourceId
        networkResource = NetworkResourceReference.FilePath(path)
        openNetworkCache(dataSpec, sourceId, NetworkResourceReference.FilePath(path), handle)
        transferStarted(dataSpec)
        networkTransferStarted = true
        return handle.length ?: C_LENGTH_UNKNOWN
    }

    private fun openServerItem(dataSpec: DataSpec, sourceId: String, itemId: String): Long {
        if (unverifiedRemoteOpened) {
            throw DataSourceException(NetworkRemoteIoException(RemoteIoFailureKind.Protocol,
                "Network media revision cannot be verified for reopening"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        openOffline(dataSpec, sourceId, NetworkResourceReference.ServerItem(itemId))?.let { return it }
        transferInitializing(dataSpec)
        val epoch = owner.snapshotEpoch()
        val handle = try {
            registryProvider().openServerItemBlocking(sourceId, itemId, dataSpec.position, dataSpec.length,
                NetworkReadPurpose.Playback, readIdentity)
        } catch (failure: IOException) {
            throw failure.asNetworkDataSourceException()
        }
        val snapshotAccess = captureSnapshotAccess(dataSpec, sourceId, handle)
        if (readIdentity == null) readIdentity = handle.readIdentity
        if (handle.readIdentity == null) unverifiedRemoteOpened = true
        tryCreateSnapshot(dataSpec, sourceId, NetworkResourceReference.ServerItem(itemId), handle, epoch, snapshotAccess)
            ?.let { return it }
        networkBytesRemaining = handle.length
        networkStartPosition = dataSpec.position
        networkSourceId = sourceId
        networkResource = NetworkResourceReference.ServerItem(itemId)
        openNetworkCache(dataSpec, sourceId, NetworkResourceReference.ServerItem(itemId), handle)
        transferStarted(dataSpec)
        networkTransferStarted = true
        return handle.length ?: C_LENGTH_UNKNOWN
    }

    private fun snapshotAccessCheck(dataSpec: DataSpec, sourceId: String): (() -> Unit)? =
        if (owner.snapshotsEnabled() && dataSpec.position == 0L && dataSpec.length == C_LENGTH_UNKNOWN &&
            dataSpec.uriPositionOffset == 0L
        ) registryProvider().snapshotAccessCheck(sourceId) else null

    private fun captureSnapshotAccess(
        dataSpec: DataSpec,
        sourceId: String,
        handle: NetworkReadHandle,
    ): (() -> Unit)? {
        if (handle.readIdentity != null) return null
        var handedOff = false
        return try {
            Closeable { if (!handedOff) handle.close() }.use {
                snapshotAccessCheck(dataSpec, sourceId).also { handedOff = true }
            }
        } catch (failure: IOException) {
            if (failure is DataSourceException) throw failure
            throw failure.asNetworkDataSourceException()
        }
    }

    private fun tryCreateSnapshot(
        dataSpec: DataSpec,
        sourceId: String,
        resource: NetworkResourceReference,
        initial: NetworkReadHandle,
        epoch: Long,
        accessCheck: (() -> Unit)?,
    ): Long? {
        val size = initial.length
        if (accessCheck == null || initial.readIdentity != null || size == null || size <= 0L) return null
        var opened = false
        val lease = Closeable { if (!opened) initial.close() }.use {
            cacheProvider()?.reserveSnapshot(sourceId, size).also { opened = true }
        } ?: return null
        if (!owner.registerSnapshot(epoch, dataSpec.uri, lease)) {
            try { initial.close() } finally { lease.close() }
            throw InterruptedIOException("Playback snapshot was superseded")
        }
        val checkCurrent = { accessCheck(); lease.checkCurrent() }
        var handedOff = false
        return try {
            Closeable {
                if (!handedOff) {
                    try { initial.close() } finally { owner.removeSnapshot(lease); snapshot = null }
                }
            }.use {
                transferStarted(dataSpec)
                val stored = try {
                    lease.operation().use {
                        VerifiedPlaybackSnapshotBuilder(lease.files, checkCurrent, {
                            registryProvider().openResourceBlocking(sourceId, resource, 0, C_LENGTH_UNKNOWN,
                                NetworkReadPurpose.Playback)
                        }, ::bytesTransferred).build(initial, size)
                    }
                } finally {
                    transferEnded()
                }
                val completed = Snapshot(lease, stored, checkCurrent)
                snapshot = completed
                openSnapshot(dataSpec, completed).also { handedOff = true }
            }
        } catch (failure: IOException) {
            if (failure is DataSourceException) throw failure
            throw failure.asNetworkDataSourceException()
        }
    }

    private fun openSnapshot(dataSpec: DataSpec, value: Snapshot): Long {
        val operation = value.lease.operation()
        var handedOff = false
        return try {
            Closeable { if (!handedOff) operation.close() }.use {
                val stored = value.stored
                val handle = value.lease.files.openVerified(stored.name, stored.sizeBytes, stored.sha256,
                    dataSpec.position, dataSpec.length, value.checkCurrent)
                snapshotRead = handle
                snapshotOperation = operation
                handedOff = true
                handle.length
            }
        } catch (failure: IOException) {
            throw failure.asNetworkDataSourceException()
        }
    }

    private fun openNetworkCache(
        dataSpec: DataSpec, sourceId: String, resource: NetworkResourceReference, handle: NetworkReadHandle,
    ) {
        val identity = handle.readIdentity
        var acquired = false
        val cacheLease = Closeable { if (!acquired) handle.close() }.use {
            val lease = if (identity != null && handle.length != null && handle.length > 0L && dataSpec.uriPositionOffset == 0L) {
                cacheProvider()?.acquire(sourceId)
            } else null
            acquired = true
            lease
        }
        if (cacheLease == null || identity == null) {
            networkHandle = handle
        } else {
            var constructed = false
            val cached = try {
                Closeable { if (!constructed) handle.close() }.use {
                    NetworkCachedRead(cacheLease, registryProvider(), sourceId, resource, identity, dataSpec, handle) {
                        bytesTransferred(it)
                    }.also { constructed = true }
                }
            } finally {
                if (!constructed) cacheLease.close()
            }
            var opened = false
            try {
                Closeable { if (!opened) cached.close() }.use {
                    cached.open()
                    cachedRead = cached
                    opened = true
                }
            } catch (failure: IOException) {
                if (!isNetworkCacheFailure(failure)) {
                    throw failure.asNetworkDataSourceException()
                }
                networkHandle = try {
                    registryProvider().openResourceBlocking(sourceId, resource, dataSpec.position, dataSpec.length,
                        NetworkReadPurpose.Playback, expectedIdentity = identity)
                } catch (reopenFailure: IOException) {
                    if (reopenFailure !== failure) reopenFailure.addSuppressed(failure)
                    throw reopenFailure.asNetworkDataSourceException()
                }
            }
        }
    }

    private fun openOffline(dataSpec: DataSpec, sourceId: String, resource: NetworkResourceReference): Long? {
        val offline = if (!unverifiedRemoteOpened) {
            offlineResolverProvider()?.let { resolver ->
                try {
                    runBlocking {
                        val expected = readIdentity?.let { OfflineMediaIdentity.revisionKey(it, resource) }
                        when (resource) {
                            is NetworkResourceReference.FilePath -> resolver.open(sourceId, resource.path, dataSpec.position, dataSpec.length, expected)
                            is NetworkResourceReference.ServerItem -> resolver.openServerItem(sourceId, resource.itemId, dataSpec.position, dataSpec.length, expected)
                        }
                    }
                } catch (failure: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Offline media open interrupted").apply { initCause(failure) }
                }
            }
        } else null
        if (offline != null) {
            val expectedOffline = offlineRevisionKey
            val expectedNetwork = readIdentity?.let { OfflineMediaIdentity.revisionKey(it, resource) }
            if (expectedOffline != null && offline.revisionKey != expectedOffline) {
                offline.close()
                throw DataSourceException(NetworkRemoteIoException(RemoteIoFailureKind.Protocol,
                    "Offline media revision changed"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
            }
            if (expectedNetwork == null || expectedNetwork == offline.revisionKey) {
                offlineRevisionKey = offline.revisionKey
                offlineRead = offline
                return offline.length
            }
            offline.close()
        }
        if (offlineRevisionKey != null) {
            throw DataSourceException(NetworkRemoteIoException(RemoteIoFailureKind.Protocol,
                "Offline media snapshot is unavailable"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        return null
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        snapshotRead?.let {
            return try { it.input.read(buffer, offset, length) } catch (failure: IOException) {
                throw failure.asNetworkDataSourceException()
            }
        }
        offlineRead?.let { offline ->
            return try { offline.input.read(buffer, offset, length) } catch (failure: NetworkRemoteIoException) {
                throw DataSourceException(failure, failure.media3ErrorCode())
            }
        }
        cachedRead?.let { cached ->
            val count = try {
                cached.read(buffer, offset, length).also {
                    if (it < 0 && (networkBytesRemaining ?: 0L) > 0L) {
                        throw androidx.media3.datasource.cache.Cache.CacheException("Cached media ended early")
                    }
                }
            } catch (failure: IOException) {
                if (!isNetworkCacheFailure(failure)) {
                    throw failure.asNetworkDataSourceException()
                }
                try {
                    cached.close()
                } catch (closeFailure: IOException) {
                    failure.addSuppressed(closeFailure)
                }
                cachedRead = null
                val source = checkNotNull(networkSourceId)
                val resource = checkNotNull(networkResource)
                val identity = checkNotNull(readIdentity)
                networkHandle = try {
                    registryProvider().openResourceBlocking(source, resource, Math.addExact(networkStartPosition, networkBytesConsumed),
                        networkBytesRemaining ?: -1L, NetworkReadPurpose.Playback, expectedIdentity = identity)
                } catch (reopenFailure: IOException) {
                    if (reopenFailure !== failure) reopenFailure.addSuppressed(failure)
                    throw reopenFailure.asNetworkDataSourceException()
                }
                return read(buffer, offset, length)
            }
            if (count > 0) {
                networkBytesConsumed += count
                networkBytesRemaining = networkBytesRemaining?.minus(count)
            }
            return count
        }
        networkHandle?.let { handle ->
            val read = try {
                readNetworkPlayback(handle.input, buffer, offset, length, networkBytesRemaining)
            } catch (failure: IOException) {
                val remoteFailure = if (readIdentity == null && networkBytesConsumed > 0L) {
                    NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Network media revision cannot be verified for recovery", failure)
                } else {
                    failure.asNetworkPlaybackFailure()
                }
                throw DataSourceException(remoteFailure, remoteFailure.media3ErrorCode())
            }
            if (read > 0) networkBytesConsumed += read
            if (read > 0) networkBytesRemaining = networkBytesRemaining?.minus(read)
            if (read > 0) bytesTransferred(read)
            return read
        }
        return delegate?.read(buffer, offset, length) ?: throw IOException("Data source is not open")
    }

    override fun getUri(): android.net.Uri? = delegate?.uri ?: currentUri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders
        ?: if (offlineRead != null) emptyMap() else (networkHandle?.webDavRevision ?: (readIdentity?.revision as? NetworkWebDavRevision))
            ?.let { mapOf("ETag" to listOf(it.etag)) }.orEmpty()

    override fun close() {
        val shouldEndTransfer = networkTransferStarted
        try {
            try {
                try {
                    try { snapshotRead?.close() } finally { snapshotOperation?.close() }
                } finally {
                    try { offlineRead?.close() } finally { cachedRead?.close() }
                }
            } finally {
                try {
                    networkHandle?.close()
                } finally {
                    delegate?.close()
                }
            }
        } finally {
            cachedRead = null
            snapshotRead = null
            snapshotOperation = null
            offlineRead = null
            networkHandle = null
            networkSourceId = null
            networkResource = null
            networkStartPosition = 0L
            networkBytesRemaining = null
            networkBytesConsumed = 0L
            delegate = null
            currentUri = null
            if (shouldEndTransfer) {
                networkTransferStarted = false
                transferEnded()
            }
        }
    }

    private companion object {
        const val C_LENGTH_UNKNOWN = -1L
    }

    private data class Snapshot(
        val lease: NetworkPlaybackCache.SnapshotLease,
        val stored: OfflineStoredFile,
        val checkCurrent: () -> Unit,
    )
}

internal fun readNetworkPlayback(input: InputStream, buffer: ByteArray, offset: Int, length: Int, remaining: Long?): Int {
    if (offset < 0 || length < 0 || offset > buffer.size || length > buffer.size - offset) {
        throw IndexOutOfBoundsException()
    }
    if (length == 0) return 0
    if (remaining == 0L) return -1
    val requested = if (remaining != null) minOf(length.toLong(), remaining).toInt() else length
    val count = input.read(buffer, offset, requested)
    if (count == 0 || count > requested) {
        throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Network media returned an invalid read length")
    }
    if (count < 0 && remaining != null && remaining > 0L) {
        throw NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "Network media ended before the expected length")
    }
    return count
}

private fun NetworkRemoteIoException.media3ErrorCode(): Int = when (kind) {
    RemoteIoFailureKind.RangeOutOfBounds -> PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
    RemoteIoFailureKind.Authentication,
    RemoteIoFailureKind.Permission,
    -> PlaybackException.ERROR_CODE_IO_NO_PERMISSION
    RemoteIoFailureKind.PathMissing,
    RemoteIoFailureKind.ShareMissing,
    RemoteIoFailureKind.SourceRemoved,
    -> PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
    RemoteIoFailureKind.Timeout -> PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
    RemoteIoFailureKind.HostUnreachable,
    RemoteIoFailureKind.ConnectionReset,
    RemoteIoFailureKind.TransientServer,
    -> PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
    RemoteIoFailureKind.RangeUnsupported,
    RemoteIoFailureKind.SessionInvalid,
    RemoteIoFailureKind.Protocol,
    RemoteIoFailureKind.Interrupted,
    RemoteIoFailureKind.Unknown,
    -> PlaybackException.ERROR_CODE_IO_UNSPECIFIED
}

@UnstableApi
private fun IOException.asNetworkDataSourceException(): DataSourceException {
    val remoteFailure = asNetworkPlaybackFailure()
    return DataSourceException(remoteFailure, remoteFailure.media3ErrorCode())
}

private fun IOException.asNetworkPlaybackFailure(): NetworkRemoteIoException =
    this as? NetworkRemoteIoException ?: NetworkRemoteIoException(
        kind = remoteIoFailureKind(),
        message = "Network media operation failed",
        cause = this,
    )
