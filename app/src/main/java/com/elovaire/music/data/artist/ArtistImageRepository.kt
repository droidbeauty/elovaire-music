package elovaire.music.droidbeauty.app.data.artist

import android.content.Context
import android.net.Uri
import android.util.Log
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.data.artwork.isArtworkFileDecodable
import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import elovaire.music.droidbeauty.app.data.network.PublicServiceUrlPolicy
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.core.isWallTimeDeadlineFresh
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.artwork.ArtworkCacheEntry
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.Locale
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

sealed interface ArtistBackdropState {
    data object Loading : ArtistBackdropState
    data class Fallback(
        val localArtworkUri: Uri?,
        val artistKey: String,
        val remoteArtworkUri: Uri? = null,
    ) : ArtistBackdropState {
        val artworkUri: Uri?
            get() = remoteArtworkUri ?: localArtworkUri
    }
}

internal interface ArtistImageReader : ArtistDiscographyReader {
    fun imageState(artistName: String, localArtworkUri: Uri?): Flow<ArtistBackdropState>

    fun backdropState(
        artistName: String,
        songs: List<Song>,
        albums: List<Album>,
    ): Flow<ArtistBackdropState>
}

internal fun selectLocalArtistArtwork(
    songs: List<Song>,
    albums: List<Album>,
): Uri? {
    val albumArtwork = albums
        .asSequence()
        .filter { it.artUri != null }
        .minWithOrNull(ARTIST_ALBUM_ARTWORK_COMPARATOR)
        ?.artUri
    if (albumArtwork != null) return albumArtwork
    return songs
        .asSequence()
        .filter { it.artUri != null }
        .minWithOrNull(ARTIST_SONG_ARTWORK_COMPARATOR)
        ?.artUri
}

internal class ArtistImageRepository(
    private val resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
    private val client: ArtistImageClient = YouTubeMusicArtistImageClient(resourceTracker),
    private val scope: CoroutineScope,
    private val appContext: Context? = null,
    private val clock: AppClock = AndroidAppClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onlineServicesEnabled: () -> Boolean = { true },
    private val artworkTransport: BoundedHttpTransport = BoundedHttpTransport(
        connectTimeoutMs = REMOTE_ARTWORK_CONNECT_TIMEOUT_MS,
        readTimeoutMs = REMOTE_ARTWORK_READ_TIMEOUT_MS,
        resourceTracker = resourceTracker,
    ),
    private val onUnexpectedFailure: (RuntimeException) -> Unit = {
        Log.w(TAG, safePrivacyFailureMessage("Artist artwork request failed", it))
    },
) : ArtistImageReader {
    private data class CachedImage(
        val uri: Uri?,
        val expiresAtMs: Long,
    )

    private var released = false
    private val cacheLock = Any()
    private val remoteArtworkCache = LinkedHashMap<String, CachedImage>(CACHE_CAPACITY, 0.75f, true)
    private val coverSlots = Semaphore(3)
    private val inFlight = LinkedHashMap<String, Deferred<Uri?>>()
    private val artistDiscographyReader = CachedArtistDiscographyReader(
        context = appContext,
        transport = artworkTransport,
        clock = clock,
        ioDispatcher = ioDispatcher,
        onlineServicesEnabled = onlineServicesEnabled,
    )

    private val cleanup = scope.launch(ioDispatcher) {
        appContext?.cacheDir?.resolve(ARTIST_IMAGE_CACHE_DIRECTORY)
            ?.listFiles()
            ?.filter { it.isFile && it.extension == "tmp" }
            ?.forEach(File::delete)
    }

    override fun imageState(
        artistName: String,
        localArtworkUri: Uri?,
    ): Flow<ArtistBackdropState> = flow {
        val artistKey = artistName.trim().lowercase(Locale.ROOT).replace(ARTIST_KEY_WHITESPACE, " ")
        emit(
            ArtistBackdropState.Fallback(
                localArtworkUri = localArtworkUri,
                artistKey = artistKey,
            ),
        )
        val remoteArtworkUri = resolveRemoteArtwork(artistName, artistKey)
        if (remoteArtworkUri != null) {
            emit(
                ArtistBackdropState.Fallback(
                    localArtworkUri = localArtworkUri,
                    artistKey = artistKey,
                    remoteArtworkUri = remoteArtworkUri,
                ),
            )
        }
    }.flowOn(ioDispatcher)

    override fun backdropState(
        artistName: String,
        songs: List<Song>,
        albums: List<Album>,
    ): Flow<ArtistBackdropState> {
        val localArtworkUri = selectLocalArtistArtwork(songs, albums)
        return imageState(artistName, localArtworkUri)
    }

    override suspend fun albumArtwork(releaseGroupId: String): Uri? {
        if (!MUSICBRAINZ_ID_REGEX.matches(releaseGroupId) || !onlineServicesEnabled()) return null
        return withContext(ioDispatcher) {
            coverSlots.withPermit {
                resolveRemoteArtwork(releaseGroupId, "release-group:$releaseGroupId", album = true)
            }
        }
    }

    override suspend fun albumDetails(releaseGroupId: String): AlbumDetails? =
        artistDiscographyReader.albumDetails(releaseGroupId)

    override suspend fun discography(artistName: String): ArtistDiscographyResult =
        artistDiscographyReader.discography(artistName)

    fun onMemoryPressure(pressure: MemoryPressure) {
        if (pressure == MemoryPressure.Normal) return
        synchronized(cacheLock) {
            remoteArtworkCache.clear()
        }
    }

    fun release() {
        val requests = synchronized(cacheLock) {
            if (released) return
            released = true
            remoteArtworkCache.clear()
            inFlight.values.toList().also { inFlight.clear() }
        }
        cleanup.cancel()
        requests.forEach { it.cancel() }
    }

    private suspend fun resolveRemoteArtwork(artistName: String, artistKey: String, album: Boolean = false): Uri? {
        if (!onlineServicesEnabled() || artistKey.isBlank() || artistKey == UNKNOWN_ARTIST_KEY) return null
        val cached = synchronized(cacheLock) { remoteArtworkCache[artistKey] }
        if (cached != null) {
            val ttl = if (cached.uri == null) NEGATIVE_CACHE_TTL_MS else POSITIVE_CACHE_TTL_MS
            if (isWallTimeDeadlineFresh(clock.wallTimeMs(), cached.expiresAtMs, ttl) &&
                isCachedArtistArtworkAvailable(cached.uri)
            ) return cached.uri.takeIf { onlineServicesEnabled() }
        }
        val request = synchronized(cacheLock) {
            if (released) return null
            val current = remoteArtworkCache[artistKey]
            if (current !== cached && current != null) return current.uri
            remoteArtworkCache.remove(artistKey)
            inFlight[artistKey]?.let { return@synchronized it }
            if (inFlight.size >= MAX_IN_FLIGHT) return null
            // The repository owns the request. Cancelling one collector cannot cancel other waiters.
            val task = scope.async(ioDispatcher, start = CoroutineStart.LAZY) {
                cleanup.join()
                lookupArtwork(artistName, artistKey, album)
            }
            inFlight[artistKey] = task
            task.invokeOnCompletion { synchronized(cacheLock) { inFlight.remove(artistKey, task) } }
            task
        }
        return request.await().takeIf { onlineServicesEnabled() }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun lookupArtwork(artistName: String, artistKey: String, album: Boolean): Uri? {
        if (!onlineServicesEnabled()) return null
        val uri = try {
            cachedArtworkFile(artistKey)?.let(Uri::fromFile) ?: if (album) {
                val url = Uri.parse("https://coverartarchive.org/release-group/$artistName/front-250")
                persistArtwork(url, artistKey, PublicServiceUrlPolicy::albumCover)
            } else when (val lookup = client.findArtistImage(artistName)) {
                is ArtistImageLookup.Found -> {
                    if (!isSecureArtistImageUri(lookup.uri)) return null
                    persistArtwork(lookup.uri, artistKey)
                }
                ArtistImageLookup.NotFound -> null
                ArtistImageLookup.Failed -> return null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            return null
        } catch (failure: RuntimeException) {
            onUnexpectedFailure(failure)
            return null
        }
        currentCoroutineContext().ensureActive()
        synchronized(cacheLock) {
            if (released || !onlineServicesEnabled()) return null
            val ttl = if (uri == null) NEGATIVE_CACHE_TTL_MS else POSITIVE_CACHE_TTL_MS
            remoteArtworkCache[artistKey] = CachedImage(uri, clock.wallTimeMs() + ttl)
            trimMemoryCacheLocked()
        }
        return uri
    }

    private fun cachedArtworkFile(artistKey: String): File? {
        val directory = appContext
            ?.cacheDir
            ?.resolve(ARTIST_IMAGE_CACHE_DIRECTORY)
            ?: return null
        val key = artistKey.artistCacheKey()
        directory.resolve("$key.tmp").delete()
        val file = directory.resolve("$key.img")
        if (!file.isFile) return null
        val ageMs = clock.wallTimeMs() - file.lastModified()
        if (ageMs !in 0L..POSITIVE_CACHE_TTL_MS || file.length() !in 1L..MAX_REMOTE_ARTWORK_BYTES.toLong() ||
            !isArtworkFileDecodable(file)
        ) {
            file.delete()
            return null
        }
        return file
    }

    private suspend fun persistArtwork(
        uri: Uri,
        artistKey: String,
        policy: (URL) -> Boolean = PublicServiceUrlPolicy::artistImage,
    ): Uri? {
        if (!onlineServicesEnabled()) return null
        val context = appContext ?: return null
        val directory = context.cacheDir.resolve(ARTIST_IMAGE_CACHE_DIRECTORY)
        if (!directory.exists() && !directory.mkdirs()) return null
        val key = artistKey.artistCacheKey()
        val cachedFile = directory.resolve("$key.img")
        val temporaryFile = directory.resolve("$key.tmp")
        var committed = false
        return try {
            val response = artworkTransport.getToFile(
                rawUrl = uri.toString(),
                target = temporaryFile,
                headers = mapOf("Accept" to "image/*", "User-Agent" to "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)"),
                maxBytes = MAX_REMOTE_ARTWORK_BYTES,
                allowCrossOriginRedirect = true,
                urlPolicy = { onlineServicesEnabled() && policy(it) },
            )
            if (!onlineServicesEnabled() || response.statusCode == 404) return null
            if (response.statusCode !in 200..299 || response.bytesWritten <= 0L || !isArtworkFileDecodable(temporaryFile)) {
                throw IOException("Artwork unavailable")
            }
            try {
                Files.move(
                    temporaryFile.toPath(),
                    cachedFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temporaryFile.toPath(),
                    cachedFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            if (!cachedFile.isFile || cachedFile.length() <= 0L) {
                cachedFile.delete()
                return null
            }
            committed = true
            trimDiskArtworkCache(directory, cachedFile)
            Uri.fromFile(cachedFile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        } finally {
            if (!committed) temporaryFile.delete()
        }
    }

    private fun trimMemoryCacheLocked() {
        val now = clock.wallTimeMs()
        remoteArtworkCache.entries.removeIf { (_, value) -> value.expiresAtMs <= now }
        while (remoteArtworkCache.size > CACHE_CAPACITY) {
            remoteArtworkCache.remove(remoteArtworkCache.keys.first())
        }
    }

    internal fun trimDiskArtworkCache(directory: File, keep: File) {
        val artwork = directory.listFiles().orEmpty()
            .filter { it != keep && it.extension == "img" && it.isFile }
            .map(::ArtworkCacheEntry)
        var totalBytes = keep.length()
        if (artwork.size < DISK_CACHE_FILE_LIMIT &&
            totalBytes + artwork.sumOf { it.size } <= MAX_DISK_CACHE_BYTES
        ) return

        artwork.sortedByDescending { it.modified }.forEachIndexed { index, entry ->
            if (index < DISK_CACHE_FILE_LIMIT - 1 && totalBytes + entry.size <= MAX_DISK_CACHE_BYTES) {
                totalBytes += entry.size
            } else {
                entry.file.delete()
            }
        }
    }

    private companion object {
        const val TAG = "ArtistImageRepository"
        const val UNKNOWN_ARTIST_KEY = "unknown artist"
        const val ARTIST_IMAGE_CACHE_DIRECTORY = "artist-images"
        const val MAX_REMOTE_ARTWORK_BYTES = 2 * 1024 * 1024
        const val REMOTE_ARTWORK_CONNECT_TIMEOUT_MS = 5_000
        const val REMOTE_ARTWORK_READ_TIMEOUT_MS = 5_000
        const val CACHE_CAPACITY = 64
        const val MAX_IN_FLIGHT = 8
        const val POSITIVE_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1_000L
        const val NEGATIVE_CACHE_TTL_MS = 10L * 60L * 1_000L
        const val DISK_CACHE_FILE_LIMIT = 64
        const val MAX_DISK_CACHE_BYTES = 16L * 1024L * 1024L
        val ARTIST_KEY_WHITESPACE = Regex("\\s+")
    }
}

internal fun isSecureArtistImageUri(uri: Uri): Boolean =
    runCatching { PublicServiceUrlPolicy.artistImage(URL(uri.toString())) }.getOrDefault(false)

internal fun isCachedArtistArtworkAvailable(uri: Uri?): Boolean {
    if (uri?.scheme.equals("https", ignoreCase = true)) return false
    if (!uri?.scheme.equals("file", ignoreCase = true)) return true
    val path = uri?.path ?: return false
    val file = File(path)
    return file.isFile && file.length() > 0L
}

private val ARTIST_ALBUM_ARTWORK_COMPARATOR = compareByDescending<Album> { it.songCount }
    .thenBy { it.title.lowercase(Locale.ROOT) }

private val ARTIST_SONG_ARTWORK_COMPARATOR = compareByDescending<Song> { it.durationMs }
    .thenBy { it.album.lowercase(Locale.ROOT) }
