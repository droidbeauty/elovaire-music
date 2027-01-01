package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.core.AndroidAppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class PlaybackProgressTicker(
    private val scope: CoroutineScope,
    private val intervalMs: () -> Long,
    private val onTick: () -> Boolean,
    private val elapsedTimeMs: () -> Long = AndroidAppClock::elapsedTimeMs,
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        val ticker = scope.launch(start = CoroutineStart.LAZY) {
            val runningJob = currentCoroutineContext()[Job]
            try {
                var nextDeadlineMs = elapsedTimeMs()
                while (isActive) {
                    val shouldContinue = onTick()
                    if (!shouldContinue || !isActive) break
                    val interval = intervalMs().coerceAtLeast(MIN_INTERVAL_MS)
                    nextDeadlineMs += interval
                    val nowMs = elapsedTimeMs()
                    if (nextDeadlineMs <= nowMs) {
                        nextDeadlineMs = nowMs + interval
                    }
                    delay(nextDeadlineMs - nowMs)
                }
            } finally {
                if (job === runningJob) {
                    job = null
                }
            }
        }
        job = ticker
        ticker.start()
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private companion object {
        const val MIN_INTERVAL_MS = 50L
    }
}
