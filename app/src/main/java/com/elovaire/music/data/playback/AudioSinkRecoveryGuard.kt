package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import java.util.Collections
import java.util.IdentityHashMap

@UnstableApi
internal fun Throwable.audioSinkFailure(): Exception? {
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = this
    while (current != null && seen.add(current)) {
        if (current is AudioSink.InitializationException || current is AudioSink.WriteException ||
            current is AudioSink.ConfigurationException
        ) return current
        current = current.cause
    }
    return null
}

internal data class AudioSinkRecoveryKey(
    val playbackRevision: Long,
    val routeGeneration: Long,
    val failureCategory: String,
)

@UnstableApi
internal class AudioSinkRecoveryGuard {
    private var claimedKey: AudioSinkRecoveryKey? = null
    private var softwareFallbackRouteGeneration: Long? = null
    private var upscalerFallbackRouteGeneration: Long? = null

    fun claim(key: AudioSinkRecoveryKey, error: Exception): Boolean {
        // DefaultAudioSink adjusts its clock for this diagnostic and continues playback.
        if (error is AudioSink.UnexpectedDiscontinuityException) return false
        if (claimedKey == key) return false
        claimedKey = key
        return true
    }

    fun reset() {
        claimedKey = null
    }

    fun activateSoftwareFallback(routeGeneration: Long) {
        softwareFallbackRouteGeneration = routeGeneration
        upscalerFallbackRouteGeneration = null
        claimedKey = null
    }

    fun isSoftwareFallbackActive(routeGeneration: Long): Boolean {
        return softwareFallbackRouteGeneration == routeGeneration
    }

    fun activateUpscalerFallback(routeGeneration: Long) {
        check(isSoftwareFallbackActive(routeGeneration))
        upscalerFallbackRouteGeneration = routeGeneration
    }

    fun isUpscalerFallbackActive(routeGeneration: Long): Boolean {
        return upscalerFallbackRouteGeneration == routeGeneration
    }

    fun retryAfterSettingsChange(routeGeneration: Long) {
        if (isSoftwareFallbackActive(routeGeneration)) {
            softwareFallbackRouteGeneration = null
            upscalerFallbackRouteGeneration = null
            claimedKey = null
        }
    }
}
