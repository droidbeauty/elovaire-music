package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import elovaire.music.droidbeauty.app.data.library.network.WebDavHttpException
import elovaire.music.droidbeauty.app.data.library.network.boundedWebDavRetryAfterMillis

/** Leaves local-media policy unchanged and limits retry of typed network failures. */
@UnstableApi
internal class NetworkLoadErrorHandlingPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorInfo): Long {
        val normalDelay = super.getRetryDelayMsFor(loadErrorInfo)
        return networkRetryDelay(loadErrorInfo.exception, loadErrorInfo.errorCount, normalDelay, AndroidAppClock.wallTimeMs())
    }
}

internal fun networkRetryDelay(failure: Throwable, errorCount: Int, defaultDelay: Long, nowMs: Long): Long {
    var current: Throwable? = failure
    var seen: MutableSet<Throwable>? = null
    while (current != null) {
        if (current is NetworkRemoteIoException) {
            if (errorCount > 2 || defaultDelay == C.TIME_UNSET) return C.TIME_UNSET
            when (current.kind) {
                RemoteIoFailureKind.Timeout, RemoteIoFailureKind.ConnectionReset,
                RemoteIoFailureKind.HostUnreachable, RemoteIoFailureKind.SessionInvalid,
                RemoteIoFailureKind.TransientServer -> Unit
                else -> return C.TIME_UNSET
            }
            if (current is WebDavHttpException && current.retryAfter != null) {
                val delay = boundedWebDavRetryAfterMillis(current.retryAfter, nowMs) ?: return C.TIME_UNSET
                return maxOf(defaultDelay, delay)
            }
            return defaultDelay
        }
        val cause = current.cause ?: break
        if (cause !is NetworkRemoteIoException) {
            val visited = seen ?: java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
                .also { seen = it }
            if (!visited.add(current)) break
        }
        current = cause
    }
    return defaultDelay
}
