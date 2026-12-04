package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

/** Owns source identities and cached server sessions shared by registry operations. */
internal abstract class NetworkSourceSessionRegistry(
    protected val sourceStore: NetworkLibrarySourceStore,
    protected val credentialStore: NetworkCredentialStore,
    protected val localNetworkAccessAllowed: () -> Boolean,
    private val serverSourceProvider: (NetworkLibrarySource, NetworkCredentials) -> RemoteMusicSource,
) {
    protected val released = AtomicBoolean(false)
    private class ServerCacheEpoch(val sourceId: String) { val generation = AtomicLong() }
    private data class CachedServerSource(
        val source: NetworkLibrarySource,
        val sourceGeneration: Long,
        val credentialGeneration: Long,
        val networkGeneration: Long,
        val cacheEpoch: ServerCacheEpoch,
        val cacheGeneration: Long,
        val backend: RemoteMusicSource,
    )
    private val serverSources = ConcurrentHashMap<String, CachedServerSource>()
    private val serverCreationLocks = Array(64) { ReentrantLock() }
    private val serverCacheGenerations = WeakHashMap<String, WeakReference<ServerCacheEpoch>>()
    protected val permissionAllowed = AtomicBoolean(localNetworkAccessAllowed())
    protected val networkGeneration = AtomicLong(0L)

    protected abstract fun checkLocalNetworkAccess(throwOnDenied: Boolean = true): Boolean

    fun source(sourceId: String): NetworkLibrarySource? = sourceStore.sources.value.firstOrNull { it.id == sourceId }

    fun sourceGeneration(sourceId: String): Long = sourceStore.generation(sourceId)

    fun credentialGeneration(source: NetworkLibrarySource): Long = credentialStore.generation(source.credentialKey)

    fun networkGeneration(): Long = networkGeneration.get()

    fun isCurrent(source: NetworkLibrarySource, generation: Long): Boolean =
        sourceStore.isCurrent(source, generation)

    fun credentials(source: NetworkLibrarySource): NetworkCredentials? {
        if (released.get()) return null
        return credentialStore.get(source.id, source.credentialKey)
    }

    fun serverSourceBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials): RemoteMusicSource {
        checkLocalNetworkAccess()
        val sourceGeneration = sourceGeneration(source.id)
        val credentialGeneration = credentialGeneration(source)
        val transportGeneration = networkGeneration()
        val cacheIndex = serverCacheIndex(source.id)
        val cacheEpoch = serverCacheEpoch(source.id)
        val cacheGeneration = cacheEpoch.generation.get()
        fun matches(entry: CachedServerSource) = entry.source == source && entry.sourceGeneration == sourceGeneration &&
            entry.credentialGeneration == credentialGeneration && entry.networkGeneration == transportGeneration &&
            entry.cacheEpoch === cacheEpoch && entry.cacheGeneration == cacheGeneration
        fun requireCurrent() {
            if (released.get() || !isCurrent(source, sourceGeneration) || credentialGeneration(source) != credentialGeneration ||
                networkGeneration() != transportGeneration
            ) throw networkSourceChangedFailure()
            if (cacheEpoch.generation.get() != cacheGeneration || !localNetworkAccessAllowed() ||
                this.credentials(source) != credentials
            ) throw networkSourceChangedFailure()
        }
        requireCurrent()
        serverSources[source.id]?.takeIf(::matches)?.let { return it.backend }
        val lock = serverCreationLocks[cacheIndex]
        try {
            if (!lock.tryLock(10, TimeUnit.SECONDS)) throw IOException("Server session creation is busy")
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Server session creation interrupted", interrupted)
        }
        try {
            requireCurrent()
            serverSources[source.id]?.takeIf(::matches)?.let { return it.backend }
            val backend = serverSourceProvider(source, credentials)
            var stored = false
            var handedOff = false
            return Closeable {
                if (!handedOff) {
                    if (stored) evictServerSource(source.id, backend) else backend.close()
                }
            }.use {
                requireCurrent()
                val entry = CachedServerSource(source, sourceGeneration, credentialGeneration, transportGeneration, cacheEpoch, cacheGeneration, backend)
                val previous = serverSources.put(source.id, entry)
                stored = true
                previous?.backend?.close()
                requireCurrent()
                if (serverSources[source.id] !== entry) throw networkSourceChangedFailure()
                handedOff = true
                backend
            }
        } finally {
            lock.unlock()
        }
    }

    private fun serverCacheIndex(sourceId: String): Int = (sourceId.hashCode() and Int.MAX_VALUE) % serverCreationLocks.size

    private fun serverCacheEpoch(sourceId: String): ServerCacheEpoch = synchronized(serverCacheGenerations) {
        serverCacheGenerations[sourceId]?.get() ?: ServerCacheEpoch(sourceId).also {
            serverCacheGenerations[sourceId] = WeakReference(it)
        }
    }

    protected fun evictServerSource(sourceId: String, expected: RemoteMusicSource? = null) {
        val entry = serverSources[sourceId]
        if (expected != null && entry?.backend !== expected) return
        serverCacheEpoch(sourceId).generation.incrementAndGet()
        if (entry != null && serverSources.remove(sourceId, entry)) entry.backend.close()
    }

    // Every session must be closed even when a different session fails during cleanup.
    @Suppress("TooGenericExceptionCaught")
    protected fun clearServerSources() {
        synchronized(serverCacheGenerations) {
            serverCacheGenerations.values.forEach { it.get()?.generation?.incrementAndGet() }
        }
        var failure: Throwable? = null
        serverSources.entries.forEach { (sourceId, entry) ->
            if (serverSources.remove(sourceId, entry)) try {
                entry.backend.close()
            } catch (closeFailure: Throwable) {
                if (failure == null) failure = closeFailure else if (failure !== closeFailure) failure.addSuppressed(closeFailure)
            }
        }
        failure?.let { throw it }
    }

}
