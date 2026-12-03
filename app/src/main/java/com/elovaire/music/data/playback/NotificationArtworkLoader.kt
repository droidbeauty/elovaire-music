package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerNotificationManager
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.ArtworkRequestKey
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import elovaire.music.droidbeauty.app.data.artwork.currentServerArtworkUri
import elovaire.music.droidbeauty.app.data.artwork.encodeArtworkForMediaSession
import elovaire.music.droidbeauty.app.data.artwork.loadArtworkBitmapAwaitingAdmission
import elovaire.music.droidbeauty.app.data.library.network.ServerArtworkUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
internal class NotificationArtworkLoader(
    private val context: Context,
    private val scope: CoroutineScope,
    private val resourceTracker: BackendResourceTracker = BackendResourceRegistry,
) {
    private val pendingLoads = linkedMapOf<String, Job>()
    private val pendingCallbacks = linkedMapOf<String, MutableList<ArtworkCallbackRequest>>()
    private var currentKey: ArtworkRequestKey? = null

    private data class ArtworkCallbackRequest(
        val isStillCurrent: (ArtworkRequestKey) -> Boolean,
        val callback: PlayerNotificationManager.BitmapCallback,
        val onMediaSessionArtworkLoaded: ((ByteArray) -> Unit)?,
    )

    init {
        ArtworkBitmapCache.ensureRegistered(context.applicationContext, resourceTracker)
    }

    fun setCurrentArtwork(
        mediaUri: Uri?,
        fallbackArtUri: Uri?,
    ) {
        currentKey = notificationArtworkSources(mediaUri, fallbackArtUri)
            .firstOrNull()
            ?.let(::notificationArtworkLoadKey)
        trimPendingLoads(currentKey)
    }

    fun cachedBitmap(
        mediaUri: Uri?,
        fallbackArtUri: Uri?,
    ): Bitmap? {
        return notificationArtworkSources(mediaUri, fallbackArtUri).firstNotNullOfOrNull { uri ->
            val cacheUri = if (ServerArtworkUri.isServerArtwork(uri)) currentServerArtworkUri(context, uri) else uri
            cacheUri?.let { ArtworkBitmapCache[notificationArtworkLoadKey(it).cacheKey] }
        }
    }

    fun loadAsync(
        mediaUri: Uri?,
        fallbackArtUri: Uri?,
        isStillCurrent: (ArtworkRequestKey) -> Boolean,
        callback: PlayerNotificationManager.BitmapCallback,
        onMediaSessionArtworkLoaded: ((ByteArray) -> Unit)? = null,
    ) {
        val sources = notificationArtworkSources(mediaUri, fallbackArtUri)
        val primaryUri = sources.firstOrNull() ?: return
        val expectedServerUri = if (ServerArtworkUri.isServerArtwork(primaryUri))
            currentServerArtworkUri(context, primaryUri) ?: return else null
        val key = notificationArtworkLoadKey(primaryUri)
        val cacheKey = key.cacheKey
        val request = ArtworkCallbackRequest(isStillCurrent, callback, onMediaSessionArtworkLoaded)
        if (pendingLoads[cacheKey]?.isActive == true) {
            appendPendingArtworkCallback(pendingCallbacks, cacheKey, request)
            return
        }
        pendingCallbacks[cacheKey] = mutableListOf(request)
        pendingLoads[cacheKey] = scope.launch(Dispatchers.IO) {
            try {
                val bitmap = loadNotificationArtworkBitmap(context, sources, resourceTracker)
                val mediaSessionArtwork = bitmap?.let(::encodeArtworkForMediaSession)
                if (BuildConfig.DEBUG && bitmap != null) {
                    Log.d(
                        TAG,
                        "decoded width=${bitmap.width} height=${bitmap.height} " +
                            "config=${bitmap.config} media_session_bytes=${mediaSessionArtwork?.size ?: 0} " +
                            "source_count=${sources.size}",
                    )
                }
                withContext(Dispatchers.Main.immediate) {
                    val currentCallbacks = pendingCallbacks[cacheKey]
                        .orEmpty()
                        .filter { it.isStillCurrent(key) }
                    val artworkCurrent = expectedServerUri == null || currentServerArtworkUri(context, key.uri) == expectedServerUri
                    if (bitmap != null && artworkCurrent && currentCallbacks.isNotEmpty()) {
                        mediaSessionArtwork?.let { bytes ->
                            currentCallbacks.firstNotNullOfOrNull(ArtworkCallbackRequest::onMediaSessionArtworkLoaded)
                                ?.invoke(bytes)
                        }
                        currentCallbacks.forEach { it.callback.onBitmap(bitmap) }
                    }
                }
            } finally {
                val completedJob = currentCoroutineContext()[Job]
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (completedJob != null) {
                        if (pendingLoads[cacheKey] === completedJob) {
                            pendingCallbacks.remove(cacheKey)
                            removePendingArtworkLoadIfCurrent(pendingLoads, cacheKey, completedJob)
                        }
                    }
                }
            }
        }
    }

    fun clear() {
        currentKey = null
        pendingLoads.values.forEach(Job::cancel)
        pendingLoads.clear()
        pendingCallbacks.clear()
    }

    fun isCurrent(key: ArtworkRequestKey): Boolean = currentKey == key

    private fun trimPendingLoads(activeKey: ArtworkRequestKey?) {
        val activeCacheKey = activeKey?.cacheKey
        val iterator = pendingLoads.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key == activeCacheKey) continue
            entry.value.cancel()
            pendingCallbacks.remove(entry.key)
            iterator.remove()
        }
    }
}

internal fun <T> appendPendingArtworkCallback(
    pendingCallbacks: MutableMap<String, MutableList<T>>,
    cacheKey: String,
    callback: T,
) {
    pendingCallbacks.getOrPut(cacheKey, ::mutableListOf).add(callback)
}

internal fun removePendingArtworkLoadIfCurrent(
    pendingLoads: MutableMap<String, Job>,
    cacheKey: String,
    completedJob: Job,
) {
    if (pendingLoads[cacheKey] === completedJob) pendingLoads.remove(cacheKey)
}

internal fun notificationArtworkSources(
    mediaUri: Uri?,
    fallbackArtUri: Uri?,
): List<Uri> {
    val fallback = fallbackArtUri?.takeIf { it.toString().isNotBlank() }
    val media = mediaUri?.takeIf { it.toString().isNotBlank() }
    return when {
        fallback == null -> media?.let(::listOf).orEmpty()
        media == null || media == fallback -> listOf(fallback)
        else -> listOf(fallback, media)
    }
}

internal fun notificationArtworkLoadKey(uri: Uri): ArtworkRequestKey {
    return requireNotNull(
        artworkRequestKey(
            uri = uri,
            targetPx = NOTIFICATION_ARTWORK_SIZE_PX,
            purpose = ArtworkPurpose.Notification,
        ),
    )
}

internal suspend fun loadNotificationArtworkBitmap(
    context: Context,
    sources: List<Uri>,
    resourceTracker: BackendResourceTracker,
): Bitmap? {
    return sources.firstNotNullOfOrNull { source ->
        loadArtworkBitmapAwaitingAdmission(context, notificationArtworkLoadKey(source), resourceTracker)
    }
}

private const val NOTIFICATION_ARTWORK_SIZE_PX = 1024
private const val TAG = "NotificationArtwork"
