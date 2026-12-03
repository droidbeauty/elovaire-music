package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadHandle
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadPurpose
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceReference
import java.io.Closeable
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap

/** A cache read is always preceded by a live, revision-validated remote open. */
@UnstableApi
internal class NetworkCachedRead(
    private val lease: NetworkPlaybackCache.Lease,
    private val registry: NetworkFileSystemRegistry,
    private val sourceId: String,
    private val resource: NetworkResourceReference,
    private val identity: NetworkReadIdentity,
    private val originalSpec: DataSpec,
    initial: NetworkReadHandle,
    private val onNetworkBytes: (Int) -> Unit,
) : Closeable {
    private val upstream = ValidatedCacheUpstream(registry, sourceId, resource, identity, originalSpec.position, initial, onNetworkBytes)
    private val cacheSource = CacheDataSource.Factory()
        .setCache(lease.cache)
        .setUpstreamDataSourceFactory { upstream }
        .setCacheReadDataSourceFactory { VerifiedCacheFileDataSource(lease.integrity) }
        .setCacheWriteDataSinkFactory { NetworkCacheSink(lease.cache, lease.integrity, lease.canWriteCache) }
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        .createDataSource()
    private var closed = false

    fun open(): Long {
        registry.requireCurrentReadIdentity(identity)
        val spec = originalSpec.buildUpon()
            .setKey(networkPlaybackCacheKey(identity, resource))
            .setLength(requireNotNull(upstream.initialLength))
            .build()
        val result = cacheSource.open(spec)
        registry.requireCurrentReadIdentity(identity)
        return result
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        registry.requireCurrentReadIdentity(identity)
        val count = cacheSource.read(buffer, offset, length)
        registry.requireCurrentReadIdentity(identity)
        return count
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            cacheSource.close()
        } finally {
            try {
                upstream.close()
            } finally {
                lease.close()
            }
        }
    }
}

@UnstableApi
private class ValidatedCacheUpstream(
    private val registry: NetworkFileSystemRegistry,
    private val sourceId: String,
    private val resource: NetworkResourceReference,
    private val identity: NetworkReadIdentity,
    private val initialPosition: Long,
    initial: NetworkReadHandle,
    private val onNetworkBytes: (Int) -> Unit,
) : DataSource {
    val initialLength: Long? = initial.length
    private var heldInitial: NetworkReadHandle? = initial
    private var active: NetworkReadHandle? = null
    private var currentUri: Uri? = null
    private var remaining: Long? = null

    override fun addTransferListener(transferListener: TransferListener) = Unit

    override fun open(dataSpec: DataSpec): Long {
        closeActive()
        registry.requireCurrentReadIdentity(identity)
        val initial = heldInitial
        val canReuse = initial != null && dataSpec.position == initialPosition &&
            (dataSpec.length == C.LENGTH_UNSET.toLong() || (initial.length != null && dataSpec.length <= initial.length))
        val handle = if (canReuse) {
            heldInitial = null
            checkNotNull(initial)
        } else {
            heldInitial = null
            initial?.close()
            registry.openResourceBlocking(sourceId, resource, dataSpec.position, dataSpec.length,
                NetworkReadPurpose.Playback, expectedIdentity = identity)
        }
        try {
            registry.requireCurrentReadIdentity(identity)
        } catch (failure: IOException) {
            handle.close()
            throw failure
        }
        active = handle
        currentUri = dataSpec.uri
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) handle.length else minOf(dataSpec.length, handle.length ?: dataSpec.length)
        return remaining ?: C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val handle = active ?: throw IOException("Network cache upstream is not open")
        val count = readNetworkPlayback(handle.input, buffer, offset, length, remaining)
        if (count > 0) {
            remaining = remaining?.minus(count)
            onNetworkBytes(count)
        }
        return count
    }

    override fun getUri(): Uri? = currentUri
    override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

    override fun close() {
        try {
            closeActive()
        } finally {
            heldInitial?.close()
            heldInitial = null
        }
    }

    private fun closeActive() {
        try {
            active?.close()
        } finally {
            active = null
            currentUri = null
            remaining = null
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun isNetworkCacheFailure(failure: Throwable): Boolean {
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = failure
    while (current != null && seen.add(current)) {
        if (current is Cache.CacheException || current is FileDataSource.FileDataSourceException) return true
        current = current.cause
    }
    return false
}
