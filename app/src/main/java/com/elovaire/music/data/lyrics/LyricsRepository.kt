package elovaire.music.droidbeauty.app.data.lyrics

import android.content.Context
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.LinkedHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class LyricsRepository(
    appContext: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: AppClock = AndroidAppClock,
    private val lrclibClient: LrclibClient,
) {
    private val cache = LyricsCache(appContext.applicationContext, clock, ioDispatcher)
    private val localLyricsResolver = LocalLyricsResolver(appContext.applicationContext)
    private data class MemoryEntry(
        val keys: Set<String>,
        val value: LyricsCacheEntry,
    )

    private val memoryLock = Any()
    private val memoryPositiveCache = LinkedHashMap<String, MemoryEntry>(MAX_MEMORY_CACHE_KEYS, 0.75f, true)

    fun clearCacheFor(song: Song) {
        val identity = song.toLyricsIdentity()
        synchronized(memoryLock) {
            memoryPositiveCache.entries.removeIf { (_, value) -> value.keys.any(identity.cacheKeys::contains) }
        }
        cache.remove(identity)
    }

    fun onMemoryPressure(pressure: MemoryPressure) {
        if (pressure == MemoryPressure.Normal) return
        trimMemoryCache(if (pressure == MemoryPressure.Critical) 0 else MODERATE_MEMORY_CACHE_KEYS)
    }

    suspend fun fetchLyrics(
        song: Song,
        allowCachedNotFound: Boolean,
        onlineEnabled: () -> Boolean,
    ): LyricsResult {
        val permitted = onlineEnabled()
        return withContext(ioDispatcher) {
            val identity = song.toLyricsIdentity()
            val local = localLyricsResolver.resolve(song)
            currentCoroutineContext().ensureActive()
            if (local != null) {
                val entry = local.toCacheEntry()
                rememberPositive(identity, entry)
                cache.put(identity, entry)
                return@withContext entry.result
            }
            memoryCachedLyrics(identity)?.takeUnless { it.online }?.let { return@withContext it.result }
            val includeOnline = permitted && onlineEnabled()
            val cached = cache.get(identity, includeNotFound = allowCachedNotFound, includeOnline = includeOnline)
            currentCoroutineContext().ensureActive()
            if (includeOnline && !onlineEnabled()) {
                return@withContext cache.get(identity, allowCachedNotFound, includeOnline = false) ?: LyricsResult.NotFound
            }
            if (cached != null) return@withContext cached
            if (!includeOnline) return@withContext LyricsResult.NotFound
            val result = lrclibClient.fetch(song)
            currentCoroutineContext().ensureActive()
            if (!onlineEnabled()) return@withContext LyricsResult.NotFound
            if (result is LyricsResult.Found || result == LyricsResult.NotFound) {
                val ttl = if (result is LyricsResult.Found) POSITIVE_CACHE_TTL_MS else NEGATIVE_CACHE_TTL_MS
                cache.put(identity, LyricsCacheEntry(result, clock.wallTimeMs() + ttl, online = true))
            }
            if (onlineEnabled()) result else LyricsResult.NotFound
        }
    }

    private fun LocalLyricsMatch.toCacheEntry(): LyricsCacheEntry = LyricsCacheEntry(
        result = LyricsResult.Found(payload),
        expiresAtMillis = clock.wallTimeMs() + POSITIVE_CACHE_TTL_MS,
    )

    private fun memoryCachedLyrics(identity: LyricsIdentity): LyricsCacheEntry? {
        val now = clock.wallTimeMs()
        return synchronized(memoryLock) {
            val match = memoryPositiveCache.entries.firstOrNull { (_, value) ->
                value.keys.any(identity.cacheKeys::contains)
            } ?: return@synchronized null
            if (match.value.value.isExpired(now)) {
                memoryPositiveCache.remove(match.key)
                return@synchronized null
            }
            val touched = match.value
            memoryPositiveCache.remove(match.key)
            memoryPositiveCache[match.key] = touched
            touched.value
        }
    }

    private fun rememberPositive(identity: LyricsIdentity, entry: LyricsCacheEntry) {
        val canonicalKey = identity.cacheKeys.firstOrNull() ?: return
        synchronized(memoryLock) {
            memoryPositiveCache.entries.removeIf { (_, value) -> value.keys.any(identity.cacheKeys::contains) }
            memoryPositiveCache[canonicalKey] = MemoryEntry(identity.cacheKeys.toSet(), entry)
            trimMemoryCacheLocked(MAX_MEMORY_CACHE_KEYS)
        }
    }

    private fun trimMemoryCache(maxKeys: Int) {
        synchronized(memoryLock) { trimMemoryCacheLocked(maxKeys) }
    }

    private fun trimMemoryCacheLocked(maxEntries: Int) {
        if (memoryPositiveCache.size <= maxEntries) return
        val now = clock.wallTimeMs()
        memoryPositiveCache.entries.removeIf { (_, entry) -> entry.value.isExpired(now) }
        while (memoryPositiveCache.size > maxEntries) {
            memoryPositiveCache.entries.iterator().apply {
                if (hasNext()) {
                    next()
                    remove()
                }
            }
        }
    }

    private companion object {
        const val POSITIVE_CACHE_TTL_MS = 30L * 24L * 60L * 60L * 1_000L
        const val NEGATIVE_CACHE_TTL_MS = 24L * 60L * 60L * 1_000L
        const val MAX_MEMORY_CACHE_KEYS = 96
        const val MODERATE_MEMORY_CACHE_KEYS = 24
    }
}
