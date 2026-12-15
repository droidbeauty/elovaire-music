package elovaire.music.droidbeauty.app.data.artwork

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.network.ServerArtworkUri
import elovaire.music.droidbeauty.app.data.library.network.ServerArtworkDiskCache
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileEntry
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadPurpose
import elovaire.music.droidbeauty.app.data.library.network.RangeMediaDataSource
import elovaire.music.droidbeauty.app.data.library.network.ServerArtworkReference
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.core.memoryPressureForTrimLevel
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TreeMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal data class ArtworkRequestKey(
    val uri: Uri,
    val targetPx: Int,
    val purpose: ArtworkPurpose,
) {
    val cacheKey: String = "$uri|$targetPx|${artworkDecodeProfile(uri, purpose)}"
}

internal enum class ArtworkPurpose {
    UiGrid,
    UiLarge,
    Notification,
    PlaylistPreview,
    TagEditorPreview,
    AboutLogo,
}

internal data class ImageTargetSize(
    val widthPx: Int,
    val heightPx: Int,
)

internal fun artworkRequestKey(
    uri: Uri?,
    targetPx: Int,
    purpose: ArtworkPurpose,
): ArtworkRequestKey? {
    val requestUri = uri?.takeIf { it.toString().isNotBlank() } ?: return null
    return ArtworkRequestKey(
        uri = requestUri,
        targetPx = normalizeArtworkRequestSize(targetPx),
        purpose = purpose,
    )
}

internal fun normalizeArtworkRequestSize(size: Int): Int {
    val requested = size.coerceAtLeast(1)
    return when {
        requested <= 96 -> 96
        requested <= 160 -> 160
        requested <= 256 -> 256
        requested <= 384 -> 384
        requested <= 512 -> 512
        requested <= 768 -> 768
        else -> 1024
    }
}

internal fun isLikelyAudioMediaUri(uri: Uri): Boolean {
    val path = uri.toString()
        .substringBefore('?')
        .substringBefore('#')
        .lowercase(Locale.ROOT)
    return path.contains("/audio/media/") || AUDIO_FILE_EXTENSIONS.any(path::endsWith)
}

internal fun shouldUseContentResolverThumbnail(
    uri: Uri,
    purpose: ArtworkPurpose,
): Boolean {
    return purpose != ArtworkPurpose.Notification && !isLikelyAudioMediaUri(uri)
}

private fun artworkDecodeProfile(uri: Uri, purpose: ArtworkPurpose): String {
    val config = when (bitmapConfigForPurpose(purpose)) {
        Bitmap.Config.RGB_565 -> "rgb565"
        else -> "argb8888"
    }
    val source = if (shouldUseContentResolverThumbnail(uri, purpose)) "thumbnail" else "stream"
    return "$config-$source"
}

internal fun loadArtworkBitmap(
    context: Context,
    uri: Uri?,
    targetPx: Int,
    purpose: ArtworkPurpose = if (targetPx <= 256) ArtworkPurpose.UiGrid else ArtworkPurpose.UiLarge,
    resourceTracker: BackendResourceTracker = BackendResourceRegistry,
    onAdmissionRejected: () -> Unit = {},
): Bitmap? {
    val original = uri ?: return null
    val serverArtwork = ServerArtworkUri.isServerArtwork(original)
    val requestUri = if (serverArtwork) currentServerArtworkUri(context, original) ?: return null else original
    ArtworkBitmapCache.ensureRegistered(context.applicationContext, resourceTracker)
    val size = normalizeArtworkRequestSize(targetPx)
    val key = artworkRequestKey(requestUri, size, purpose)
    val cached = key?.let { ArtworkBitmapCache[it.cacheKey] }
    if (cached != null) return cached.takeIf { !serverArtwork || currentServerArtworkUri(context, original) == requestUri }
    val decode = artworkDecoder(context, requestUri, size, purpose, resourceTracker, key?.cacheKey)
    val result = if (key != null) ArtworkBitmapCache.getOrLoad(key.cacheKey, onAdmissionRejected, decode) else decode()
    return result?.takeIf { !serverArtwork || currentServerArtworkUri(context, original) == requestUri }
}

/** Visible requests suspend for admission; synchronous media callers still return immediately. */
internal suspend fun loadArtworkBitmapAwaitingAdmission(
    context: Context,
    uri: Uri?,
    targetPx: Int,
    purpose: ArtworkPurpose = if (targetPx <= 256) ArtworkPurpose.UiGrid else ArtworkPurpose.UiLarge,
    resourceTracker: BackendResourceTracker = BackendResourceRegistry,
): Bitmap? = withContext(Dispatchers.IO) {
    val original = uri ?: return@withContext null
    val serverArtwork = ServerArtworkUri.isServerArtwork(original)
    val requestUri = if (serverArtwork) currentServerArtworkUri(context, original) ?: return@withContext null else original
    ArtworkBitmapCache.ensureRegistered(context.applicationContext, resourceTracker)
    val size = normalizeArtworkRequestSize(targetPx)
    val key = artworkRequestKey(requestUri, size, purpose)
    key?.let { ArtworkBitmapCache[it.cacheKey] }?.let {
        return@withContext it.takeIf { !serverArtwork || currentServerArtworkUri(context, original) == requestUri }
    }
    val decode = artworkDecoder(context, requestUri, size, purpose, resourceTracker, key?.cacheKey)
    val result = if (key == null) decode() else ArtworkBitmapCache.getOrLoadAwaiting(key.cacheKey, decode)
    result?.takeIf { !serverArtwork || currentServerArtworkUri(context, original) == requestUri }
}

internal suspend fun loadArtworkBitmapAwaitingAdmission(
    context: Context,
    key: ArtworkRequestKey,
    resourceTracker: BackendResourceTracker = BackendResourceRegistry,
): Bitmap? = loadArtworkBitmapAwaitingAdmission(context, key.uri, key.targetPx, key.purpose, resourceTracker)

internal fun loadArtworkBitmap(
    context: Context,
    key: ArtworkRequestKey,
    resourceTracker: BackendResourceTracker = BackendResourceRegistry,
): Bitmap? {
    return loadArtworkBitmap(context, key.uri, key.targetPx, key.purpose, resourceTracker)
}

private fun artworkDecoder(
    context: Context,
    uri: Uri,
    size: Int,
    purpose: ArtworkPurpose,
    resourceTracker: BackendResourceTracker,
    cacheKey: String?,
): () -> Bitmap? = decode@{
    if (cacheKey != null && ArtworkBitmapCache.recentlyMissing(cacheKey)) return@decode null
    val artworkResource = resourceTracker.acquire(BackendResourceKind.ActiveArtworkDecode)
    try {
        ElovaireTrace.section("artwork_decode") {
            if (ServerArtworkUri.isServerArtwork(uri)) {
                return@section loadServerArtworkBitmap(context, uri, size, purpose, resourceTracker)
            }
            val targetSize = ImageTargetSize(size, size)
            val audioUri = isLikelyAudioMediaUri(uri) || (uri.scheme == "content" && runCatching {
                context.contentResolver.getType(uri)?.startsWith("audio/", ignoreCase = true) == true
            }.getOrDefault(false))
            val bitmap = if (!audioUri && shouldUseContentResolverThumbnail(uri, purpose)) {
                runCatching {
                    context.contentResolver.loadThumbnail(uri, Size(size, size), null)
                }.getOrNull()
            } else {
                null
            }
            var noEmbeddedPicture = false
            bitmap
                ?: if (audioUri) {
                    null
                } else {
                    decodeBitmapStream(context, uri, targetSize, purpose, resourceTracker)
                }
                ?: decodeEmbeddedArtwork(context, uri, targetSize, purpose, resourceTracker) { noEmbeddedPicture = true }
                ?: if (audioUri && uri.scheme == "content") {
                    runCatching { context.contentResolver.loadThumbnail(uri, Size(size, size), null) }
                        .onFailure { failure ->
                            // Some MediaStore providers return an empty stream for a missing thumbnail.
                            val missingThumbnail = failure is java.io.FileNotFoundException ||
                                (failure is ImageDecoder.DecodeException && failure.cause == null)
                            if (noEmbeddedPicture && uri.authority == "media" && cacheKey != null && missingThumbnail) {
                                ArtworkBitmapCache.recordMissing(cacheKey)
                            }
                        }.getOrNull()
                } else null
        }
    } finally {
        artworkResource.close()
    }
}

private fun loadServerArtworkBitmap(context: Context, uri: Uri, size: Int, purpose: ArtworkPurpose,
    resourceTracker: BackendResourceTracker): Bitmap? {
    val reference = ServerArtworkUri.parse(uri) ?: return null
    val registry = serverArtworkRegistry(context, uri) ?: return null
    if (reference.embedded) return loadEmbeddedNetworkArtwork(registry, reference, size, purpose, resourceTracker) {
        currentServerArtworkUri(context, uri) == uri
    }
    val disk = ServerArtworkDiskCache(context)
    fun current() = currentServerArtworkUri(context, uri) == uri
    return try {
        disk.withArtworkLock(reference) {
            if (!current()) return@withArtworkLock null
            val stored = disk.read(reference)
            if (stored != null) {
                val bitmap = decodeArtworkBytes(stored, size, purpose)
                if (bitmap != null) return@withArtworkLock bitmap.takeIf { current() }
                disk.remove(reference)
            }
            val bytes = registry.serverArtworkBlocking(reference, 1024)
            val bitmap = decodeArtworkBytes(bytes, size, purpose) ?: return@withArtworkLock null
            if (!current()) return@withArtworkLock null
            try { disk.store(reference, bytes, ::current) } catch (_: java.io.IOException) { /* Artwork remains usable in memory. */ }
            bitmap.takeIf { current() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

internal fun loadEmbeddedNetworkArtwork(
    registry: NetworkFileSystemRegistry,
    reference: ServerArtworkReference,
    size: Int,
    purpose: ArtworkPurpose,
    resourceTracker: BackendResourceTracker,
    isCurrent: () -> Boolean,
): Bitmap? = ArtworkBitmapCache.withRetrieverPermit {
    try {
        val source = registry.source(reference.sourceId) ?: return@withRetrieverPermit null
        val transportGeneration = registry.networkGeneration()
        fun current(): Boolean = isCurrent() && registry.isCurrent(source, reference.sourceGeneration) &&
            registry.credentialGeneration(source) == reference.credentialGeneration &&
            registry.networkGeneration() == transportGeneration
        if (!current()) return@withRetrieverPermit null
        val (fileSize, readIdentity) = if (reference.embeddedSize != null) {
            reference.embeddedSize to null
        } else {
            registry.openBlocking(source.id, reference.artworkId, 0L, -1L, NetworkReadPurpose.Artwork)
                .use { it.length to it.readIdentity }
        }
        if (fileSize == null) return@withRetrieverPermit null
        if (fileSize <= 0L || !current()) return@withRetrieverPermit null
        val retriever = MediaMetadataRetriever()
        val resource = resourceTracker.acquire(BackendResourceKind.ActiveRetriever)
        try {
            retriever.setDataSource(RangeMediaDataSource(registry, source,
                NetworkFileEntry(reference.artworkId, false), fileSize,
                maxReadBytes = MAX_ENCODED_ARTWORK_BYTES.toLong() + 2L * 1024L * 1024L,
                purpose = NetworkReadPurpose.Artwork, isCurrent = ::current, initialIdentity = readIdentity))
            val bytes = retriever.embeddedPicture ?: return@withRetrieverPermit null
            if (!current()) return@withRetrieverPermit null
            decodeArtworkBytes(bytes, size, purpose)?.takeIf { current() }
        } finally {
            try { retriever.release() } finally { resource.close() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

private fun serverArtworkRegistry(context: Context, uri: Uri): elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry? {
    val reference = ServerArtworkUri.parse(uri) ?: return null
    val app = context.applicationContext as? ElovaireApp ?: return null
    if (!app.integrityCoordinator.allowsAccess()) return null
    val registry = try { app.existingContainer()?.offlineNetworkRegistry() } catch (_: IllegalStateException) { null }
    return registry?.takeIf { it.isCurrentServerArtwork(reference) }
}

internal fun currentServerArtworkUri(context: Context, uri: Uri): Uri? {
    val reference = ServerArtworkUri.parse(uri) ?: return null
    val registry = serverArtworkRegistry(context, uri) ?: return null
    val source = registry.source(reference.sourceId) ?: return null
    val current = if (reference.embedded) ServerArtworkUri.createEmbedded(source, registry.sourceGeneration(source.id),
        registry.credentialGeneration(source), reference.artworkId, reference.embeddedSize, reference.inventoryGeneration)
    else ServerArtworkUri.create(source, registry.sourceGeneration(source.id), registry.credentialGeneration(source),
        reference.artworkId, reference.inventoryGeneration)
    return current.takeIf { registry.isCurrentServerArtwork(ServerArtworkUri.parse(it) ?: return null) }
}

internal suspend fun <T> awaitArtworkLoad(future: CompletableFuture<T>): Result<T> =
    suspendCancellableCoroutine { continuation ->
        future.whenComplete { value, failure ->
            if (failure == null) {
                continuation.resume(Result.success(value))
            } else {
                continuation.resume(Result.failure(if (failure is CompletionException) failure.cause ?: failure else failure))
            }
        }
    }

internal fun decodeArtworkBytes(
    bytes: ByteArray,
    targetPx: Int,
    purpose: ArtworkPurpose = ArtworkPurpose.TagEditorPreview,
): Bitmap? {
    if (bytes.isEmpty() || bytes.size > MAX_ENCODED_ARTWORK_BYTES) return null
    val size = normalizeArtworkRequestSize(targetPx)
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sampledOptions = artworkDecodeOptions(bounds, ImageTargetSize(size, size), purpose)
            ?: return@runCatching null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampledOptions)
    }.getOrNull()
}

internal fun isArtworkFileDecodable(file: File): Boolean {
    return runCatching {
        FileInputStream(file).use { input ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(input, null, bounds)
            isArtworkBoundsSafe(bounds.outWidth, bounds.outHeight)
        }
    }.getOrDefault(false)
}

internal fun encodeArtworkForMediaSession(bitmap: Bitmap): ByteArray? {
    fun encode(quality: Int): ByteArray? {
        val output = ByteArrayOutputStream(
            (bitmap.width * bitmap.height / 3).coerceAtLeast(16 * 1024),
        )
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) return null
        return output.toByteArray().takeIf { it.size <= MAX_MEDIA_SESSION_ARTWORK_BYTES }
    }
    return encode(94) ?: encode(84)
}

private fun decodeBitmapStream(
    context: Context,
    uri: Uri,
    targetSize: ImageTargetSize,
    purpose: ArtworkPurpose,
    resourceTracker: BackendResourceTracker,
): Bitmap? {
    return runCatching {
        if (uri.scheme.equals("https", ignoreCase = true)) return@runCatching null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openArtworkInputStream(context, uri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, options)
        }
        val sampledOptions = artworkDecodeOptions(options, targetSize, purpose)
            ?: return@runCatching null
        openArtworkInputStream(context, uri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, sampledOptions)
        }
    }.getOrNull()
}

private fun openArtworkInputStream(context: Context, uri: Uri): InputStream? {
    return if (uri.scheme == "file") {
        uri.path?.let(::FileInputStream)
    } else {
        context.contentResolver.openInputStream(uri)
    }
}

private fun decodeEmbeddedArtwork(
    context: Context,
    uri: Uri,
    targetSize: ImageTargetSize,
    purpose: ArtworkPurpose,
    resourceTracker: BackendResourceTracker,
    onNoPicture: () -> Unit,
): Bitmap? {
    return ArtworkBitmapCache.withRetrieverPermit {
        runCatching {
            val retriever = MediaMetadataRetriever()
            val resource = resourceTracker.acquire(BackendResourceKind.ActiveRetriever)
            try {
                retriever.setDataSource(context, uri)
                val bytes = retriever.embeddedPicture ?: run {
                    onNoPicture()
                    return@runCatching null
                }
                if (bytes.size > MAX_ENCODED_ARTWORK_BYTES) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sampledOptions = artworkDecodeOptions(bounds, targetSize, purpose)
                    ?: return@runCatching null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampledOptions)
            } finally {
                runCatching { retriever.release() }
                resource.close()
            }
        }.getOrNull()
    }
}

private const val MAX_ENCODED_ARTWORK_BYTES = 16 * 1024 * 1024
private const val MAX_MEDIA_SESSION_ARTWORK_BYTES = 2 * 1024 * 1024
private const val MAX_ARTWORK_DIMENSION = 8_192
private const val MAX_ARTWORK_PIXELS = 40_000_000L
private val AUDIO_FILE_EXTENSIONS = setOf(
    ".aac",
    ".flac",
    ".m4a",
    ".m4b",
    ".mp3",
    ".ogg",
    ".oga",
    ".opus",
    ".wav",
    ".webm",
)

internal fun isArtworkBoundsSafe(width: Int, height: Int): Boolean {
    return width in 1..MAX_ARTWORK_DIMENSION &&
        height in 1..MAX_ARTWORK_DIMENSION &&
        width.toLong() * height <= MAX_ARTWORK_PIXELS
}

private fun artworkDecodeOptions(
    bounds: BitmapFactory.Options,
    targetSize: ImageTargetSize,
    purpose: ArtworkPurpose,
): BitmapFactory.Options? {
    if (!isArtworkBoundsSafe(bounds.outWidth, bounds.outHeight)) return null
    return BitmapFactory.Options().apply {
        inPreferredConfig = bitmapConfigForPurpose(purpose)
        inSampleSize = calculateInSampleSize(
            outWidth = bounds.outWidth,
            outHeight = bounds.outHeight,
            targetSize = targetSize,
        )
    }
}

private fun calculateInSampleSize(
    outWidth: Int,
    outHeight: Int,
    targetSize: ImageTargetSize,
): Int {
    if (outWidth <= 0 || outHeight <= 0 || targetSize.widthPx <= 0 || targetSize.heightPx <= 0) return 1
    var sampleSize = 1
    val halfWidth = outWidth / 2
    val halfHeight = outHeight / 2
    while (
        halfWidth / sampleSize >= targetSize.widthPx &&
        halfHeight / sampleSize >= targetSize.heightPx
    ) {
        sampleSize *= 2
    }
    return sampleSize.coerceAtLeast(1)
}

internal fun bitmapConfigForPurpose(purpose: ArtworkPurpose): Bitmap.Config {
    return when (purpose) {
        ArtworkPurpose.UiGrid,
        ArtworkPurpose.PlaylistPreview,
        -> Bitmap.Config.RGB_565

        ArtworkPurpose.UiLarge,
        ArtworkPurpose.Notification,
        ArtworkPurpose.TagEditorPreview,
        ArtworkPurpose.AboutLogo,
        -> Bitmap.Config.ARGB_8888
    }
}

/** One bounded decoded-bitmap cache shared by UI and notification artwork consumers. */
internal object ArtworkBitmapCache {
    private val maxCacheBytes = (Runtime.getRuntime().maxMemory() / 16L)
        .coerceAtMost(8L * 1024L * 1024L)
        .coerceAtLeast(2L * 1024L * 1024L)
        .toInt()
    private var callbacksRegistered = false
    private var callbackResource: Closeable? = null
    private val indexedBitmaps = mutableMapOf<String, TreeMap<Int, Bitmap>>()
    private val cache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }

        override fun entryRemoved(
            evicted: Boolean,
            key: String,
            oldValue: Bitmap,
            newValue: Bitmap?,
        ) {
            val parsed = parseArtworkCacheKey(key) ?: return
            val sizes = indexedBitmaps[parsed.first] ?: return
            if (sizes[parsed.second] === oldValue) {
                sizes.remove(parsed.second)
                if (sizes.isEmpty()) indexedBitmaps.remove(parsed.first)
            }
        }
    }
    private class PendingArtworkLoad {
        val future = CompletableFuture<Bitmap?>()
        @Volatile
        var invalidated = false
    }

    // Bound repeated probes during navigation. A tag edit invalidates even an in-flight miss.
    private val missingUntil = LruCache<String, Long>(128)
    private const val MISSING_ARTWORK_RETRY_MS = 5_000L

    @Synchronized
    fun recentlyMissing(key: String): Boolean {
        val deadline = missingUntil.get(key) ?: return false
        if (AndroidAppClock.elapsedTimeMs() < deadline) return true
        missingUntil.remove(key)
        return false
    }

    @Synchronized
    fun recordMissing(key: String) {
        if (inFlight[key]?.invalidated == false) {
            missingUntil.put(key, AndroidAppClock.elapsedTimeMs() + MISSING_ARTWORK_RETRY_MS)
        }
    }

    private val inFlight = mutableMapOf<String, PendingArtworkLoad>()
    private val retrieverAdmission = java.util.concurrent.Semaphore(3, true)
    private val _completedDecodes = MutableStateFlow(0L)
    private const val MAX_IN_FLIGHT = 8

    fun <T> withRetrieverPermit(block: () -> T): T? {
        try {
            retrieverAdmission.acquire()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        }
        return try {
            block()
        } finally {
            retrieverAdmission.release()
        }
    }

    @Synchronized
    fun ensureRegistered(
        appContext: Context,
        resourceTracker: BackendResourceTracker = BackendResourceRegistry,
    ) {
        if (callbacksRegistered) return
        appContext.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated Android callback")
            override fun onLowMemory() = Unit

            override fun onTrimMemory(level: Int) {
                trim(level)
            }
        })
        callbacksRegistered = true
        callbackResource = resourceTracker.acquire(BackendResourceKind.ActiveRegisteredCallback)
    }

    @Synchronized
    operator fun get(key: String): Bitmap? = cache.get(key)

    @Synchronized
    fun bestForUri(
        uri: Uri,
        requestedSize: Int,
        purpose: ArtworkPurpose,
    ): Bitmap? {
        val profile = artworkDecodeProfile(uri, purpose)
        val sizes = indexedBitmaps["$uri|$profile"] ?: return null
        val size = sizes.ceilingKey(requestedSize) ?: sizes.lastEntry()?.key ?: return null
        return cache.get("$uri|$size|$profile")
    }

    @Synchronized
    fun sameSizeForEquivalentPurpose(
        uri: Uri,
        requestedSize: Int,
        purpose: ArtworkPurpose,
    ): Bitmap? {
        return cache.get("$uri|$requestedSize|${artworkDecodeProfile(uri, purpose)}")
    }

    fun put(key: String, bitmap: Bitmap) {
        synchronized(this) {
            missingUntil.remove(key)
            cache.put(key, bitmap)
            if (cache.get(key) !== bitmap) return
            val parsed = parseArtworkCacheKey(key) ?: return
            indexedBitmaps.getOrPut(parsed.first) { TreeMap() }[parsed.second] = bitmap
        }
    }

    fun getOrLoad(
        key: String,
        onAdmissionRejected: () -> Unit = {},
        decode: () -> Bitmap?,
    ): Bitmap? {
        while (true) {
            var ownedLoad: PendingArtworkLoad? = null
            val waitFor: PendingArtworkLoad?
            synchronized(this) {
                cache.get(key)?.let { return it }
                val existing = inFlight[key]
                if (existing != null) {
                    waitFor = existing
                } else if (inFlight.size < MAX_IN_FLIGHT) {
                    ownedLoad = PendingArtworkLoad().also { inFlight[key] = it }
                    waitFor = null
                } else {
                    // Synchronous callers do not park behind unrelated work. Suspending
                    // UI callers retry on completion, without holding an IO thread.
                    onAdmissionRejected()
                    return null
                }
            }
            if (ownedLoad == null) {
                val completed = waitFor ?: continue
                try {
                    val loaded = completed.future.get()
                    if (!completed.invalidated) return loaded
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                } catch (_: CancellationException) {
                    // An independent owner was cancelled; retry for this caller.
                } catch (failure: ExecutionException) {
                    val cause = failure.cause ?: failure
                    if (!completed.invalidated && cause !is CancellationException) throw cause
                }
            } else {
                val pending = requireNotNull(ownedLoad)
                val loaded = decodeAndComplete(key, pending, decode)
                if (!pending.invalidated) return loaded
            }
        }
    }

    suspend fun getOrLoadAwaiting(key: String, decode: () -> Bitmap?): Bitmap? {
        while (true) {
            currentCoroutineContext().ensureActive()
            val completedRevision = _completedDecodes.value
            var cached: Bitmap? = null
            var sharedLoad: PendingArtworkLoad? = null
            var ownedLoad: PendingArtworkLoad? = null
            var waitForAdmission = false
            synchronized(this) {
                cached = cache.get(key)
                if (cached == null) {
                    val existing = inFlight[key]
                    if (existing != null) {
                        sharedLoad = existing
                    } else if (inFlight.size < MAX_IN_FLIGHT) {
                        PendingArtworkLoad().also { pending ->
                            inFlight[key] = pending
                            ownedLoad = pending
                        }
                    } else {
                        waitForAdmission = true
                    }
                }
            }
            cached?.let { return it }
            sharedLoad?.let { pending ->
                val result = awaitArtworkLoad(pending.future)
                if (!pending.invalidated && result.exceptionOrNull() !is CancellationException) {
                    return result.getOrThrow()
                }
                continue
            }
            if (waitForAdmission) {
                _completedDecodes.first { it != completedRevision }
                continue
            }

            val pending = requireNotNull(ownedLoad)
            val loaded = decodeAndComplete(key, pending, decode)
            if (!pending.invalidated) return loaded
        }
    }

    private fun decodeAndComplete(key: String, pending: PendingArtworkLoad, decode: () -> Bitmap?): Bitmap? {
        val outcome = runCatching {
            val loaded = decode()
            synchronized(this) {
                if (pending.invalidated) null else loaded?.also { put(key, it) }
            }
        }
        // Keep invalidated work admitted until its decoder finishes, and release its slot
        // before waking waiters so they can request the updated cover without spinning.
        synchronized(this) {
            inFlight.remove(key)
            _completedDecodes.value += 1L
        }
        outcome.fold(pending.future::complete, pending.future::completeExceptionally)
        return outcome.getOrThrow()
    }

    @Synchronized
    fun removeAllMatchingUris(uris: Collection<String>) {
        if (uris.isEmpty()) return
        val invalidatedUris = uris.toHashSet()
        if (missingUntil.size() > 0) {
            missingUntil.snapshot().keys.forEach { key ->
                if (key in invalidatedUris || artworkCacheKeyUri(key) in invalidatedUris) missingUntil.remove(key)
            }
        }
        inFlight.forEach { (key, pending) ->
            if (key in invalidatedUris || artworkCacheKeyUri(key) in invalidatedUris) {
                pending.invalidated = true
            }
        }
        cache.snapshot().keys.forEach { key ->
            if (key in invalidatedUris || artworkCacheKeyUri(key) in invalidatedUris) {
                cache.remove(key)
            }
        }
    }

    @Synchronized
    fun removeServerArtwork(sourceId: String?, embeddedOnly: Boolean = false) {
        fun matches(key: String): Boolean {
            val uri = artworkCacheKeyUri(key) ?: return false
            val reference = ServerArtworkUri.parse(Uri.parse(uri)) ?: return false
            return (!embeddedOnly || reference.embedded) && (sourceId == null || reference.sourceId == sourceId)
        }
        inFlight.forEach { (key, pending) -> if (matches(key)) pending.invalidated = true }
        cache.snapshot().keys.filter(::matches).forEach(cache::remove)
    }

    @Synchronized
    private fun trim(level: Int) {
        when (memoryPressureForTrimLevel(level)) {
            MemoryPressure.Critical -> {
                missingUntil.evictAll()
                cache.evictAll()
                ArtworkGradientCache.clear()
            }
            MemoryPressure.Moderate -> {
                cache.trimToSize((maxCacheBytes / 2).coerceAtLeast(1))
                ArtworkGradientCache.clear()
            }
            MemoryPressure.Normal -> Unit
        }
    }

    private fun parseArtworkCacheKey(key: String): Pair<String, Int>? {
        val purposeSeparator = key.lastIndexOf('|')
        val sizeSeparator = key.lastIndexOf('|', purposeSeparator - 1)
        if (purposeSeparator <= 0 || sizeSeparator <= 0) return null
        val size = key.substring(sizeSeparator + 1, purposeSeparator).toIntOrNull() ?: return null
        return "${key.substring(0, sizeSeparator)}|${key.substring(purposeSeparator + 1)}" to size
    }
}

internal fun artworkCacheKeyUri(key: String): String? {
    val purposeSeparator = key.lastIndexOf('|')
    val sizeSeparator = key.lastIndexOf('|', purposeSeparator - 1)
    return if (purposeSeparator <= 0 || sizeSeparator <= 0) null else key.substring(0, sizeSeparator)
}

internal fun invalidateArtworkBitmapCache(uris: Collection<String>) {
    ArtworkBitmapCache.removeAllMatchingUris(uris)
    ArtworkGradientCache.removeMatching(uris.toSet())
}

/** Presentation-independent artwork cache for colors derived from the same media artwork. */
internal object ArtworkGradientCache {
    private const val MAX_GRADIENTS = 160
    private val _invalidationRevision = MutableStateFlow(0L)
    val invalidationRevision = _invalidationRevision.asStateFlow()
    private val observers = mutableSetOf<Observation>()

    // Keep only mounted consumers. A stopped lifecycle still records matching changes.
    class Observation(private val uris: List<Uri>) {
        private val revision = MutableStateFlow(_invalidationRevision.value)
        val changes = revision.asStateFlow()

        fun start() {
            synchronized(ArtworkGradientCache) {
                observers.add(this)
                // Cover an edit between composition and effect registration.
                revision.value = _invalidationRevision.value
            }
        }

        fun stop() {
            synchronized(ArtworkGradientCache) { observers.remove(this) }
        }

        fun invalidate(next: Long, matches: (Uri) -> Boolean) {
            if (uris.any(matches)) revision.value = next
        }
    }

    private fun invalidate(matches: (Uri) -> Boolean) {
        val next = _invalidationRevision.value + 1
        _invalidationRevision.value = next
        observers.forEach { it.invalidate(next, matches) }
    }

    private val gradients = object : LinkedHashMap<String, List<Int>>(MAX_GRADIENTS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Int>>?): Boolean {
            return size > MAX_GRADIENTS
        }
    }
    private val accents = object : LinkedHashMap<String, Int>(MAX_GRADIENTS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean {
            return size > MAX_GRADIENTS
        }
    }

    @Synchronized
    fun gradient(key: String): List<Int>? = gradients[key]

    @Synchronized
    fun putGradient(
        key: String,
        gradient: List<Int>,
        expectedInvalidationRevision: Long = _invalidationRevision.value,
    ) {
        if (expectedInvalidationRevision != _invalidationRevision.value) return
        gradients[key] = gradient
    }

    @Synchronized
    fun accent(key: String): Int? = accents[key]

    @Synchronized
    fun putAccent(
        key: String,
        color: Int,
        expectedInvalidationRevision: Long = _invalidationRevision.value,
    ) {
        if (expectedInvalidationRevision != _invalidationRevision.value) return
        accents[key] = color
    }

    @Synchronized
    fun removeMatching(uriKeys: Set<String>) {
        if (uriKeys.isEmpty()) return
        fun matchesUri(key: String): Boolean {
            var separator = key.indexOf('|')
            while (separator >= 0) {
                if (key.substring(0, separator) in uriKeys) return true
                separator = key.indexOf('|', separator + 1)
            }
            return false
        }
        gradients.keys.removeAll(::matchesUri)
        accents.keys.removeAll(::matchesUri)
        invalidate { it.toString() in uriKeys }
    }

    @Synchronized
    fun clear() {
        gradients.clear()
        accents.clear()
    }

    @Synchronized
    fun removeServerArtwork(sourceId: String?, embeddedOnly: Boolean = false) {
        fun matches(key: String): Boolean {
            val reference = ServerArtworkUri.parse(Uri.parse(key.substringBefore('|'))) ?: return false
            return (!embeddedOnly || reference.embedded) && (sourceId == null || reference.sourceId == sourceId)
        }
        gradients.keys.removeAll(::matches)
        accents.keys.removeAll(::matches)
        invalidate { matches(it.toString()) }
    }
}

internal fun invalidateServerArtwork(sourceId: String?) {
    ArtworkBitmapCache.removeServerArtwork(sourceId)
    ArtworkGradientCache.removeServerArtwork(sourceId)
}

internal fun invalidateNetworkEmbeddedArtwork() {
    ArtworkBitmapCache.removeServerArtwork(null, embeddedOnly = true)
    ArtworkGradientCache.removeServerArtwork(null, embeddedOnly = true)
}

internal fun invalidateArtworkCaches(uris: Collection<Uri?>) {
    val keys = uris
        .filterNotNull()
        .map(Uri::toString)
        .filter(String::isNotBlank)
        .toSet()
    if (keys.isEmpty()) return
    invalidateArtworkBitmapCache(keys)
}
