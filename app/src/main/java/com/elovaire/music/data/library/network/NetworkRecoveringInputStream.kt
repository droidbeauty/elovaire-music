package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.core.AndroidAppClock
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadLocalRandom
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/** Resumes only when the adapter can prove that the original representation is unchanged. */
internal class NetworkRecoveringInputStream(
    initial: NetworkReadHandle,
    private val start: Long,
    private val revision: NetworkWebDavRevision,
    private val isCurrent: () -> Boolean,
    private val invalidationFailure: () -> NetworkRemoteIoException = { networkSourceChangedFailure() },
    private val reopen: (Long, Long, NetworkWebDavRevision) -> NetworkReadHandle,
    private val delay: ((Long) -> Unit)? = null,
    private val cancelOpen: () -> Unit = {},
) : InputStream() {
    private val closed = AtomicBoolean(false)
    private val closedSignal = CountDownLatch(1)
    @Volatile private var handle = initial
    private val length = requireNotNull(initial.length)
    private var consumed = 0L
    private var retries = 0

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (offset < 0 || length < 0 || offset > buffer.size || length > buffer.size - offset) throw IndexOutOfBoundsException()
        if (length == 0) return 0
        while (true) {
            checkCurrent()
            val remaining = this.length - consumed
            if (remaining == 0L) return -1
            try {
                val count = handle.input.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
                if (count < 0) throw NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "Network media ended early")
                if (count == 0 || count > remaining || count > length) {
                    throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Network media returned an invalid read length")
                }
                checkCurrent()
                consumed += count
                return count
            } catch (failure: IOException) {
                var lastFailure = failure
                try {
                    handle.close()
                } catch (closeFailure: IOException) {
                    failure.addSuppressed(closeFailure)
                    throw failure
                }
                while (true) {
                    val serverDelay = retryDelay(lastFailure) ?: throw lastFailure
                    if (retries >= MAX_RETRIES || serverDelay > MAX_SERVER_DELAY_MS) throw lastFailure
                    retries++
                    val waitMs = maxOf(serverDelay, retries * BASE_DELAY_MS + ThreadLocalRandom.current().nextLong(JITTER_MS))
                    try {
                        if (delay != null) delay.invoke(waitMs) else closedSignal.await(waitMs, TimeUnit.MILLISECONDS)
                    } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw InterruptedIOException("Network playback recovery interrupted").apply { initCause(interrupted) }
                    }
                    checkCurrent()
                    val replacement = try {
                        reopen(Math.addExact(start, consumed), remaining, revision)
                    } catch (reopenFailure: IOException) {
                        lastFailure = reopenFailure
                        continue
                    }
                    if (replacement.length != remaining || replacement.webDavRevision != revision) {
                        replacement.close()
                        throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Network media revision changed")
                    }
                    if (closed.get() || !isCurrent()) {
                        replacement.close()
                        checkCurrent()
                    }
                    handle = replacement
                    if (closed.get()) {
                        replacement.close()
                        throw IOException("Network playback stream is closed")
                    }
                    break
                }
            }
        }
    }

    private fun checkCurrent() {
        if (closed.get()) throw networkSourceChangedFailure()
        if (!isCurrent()) throw invalidationFailure()
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            closedSignal.countDown()
            try {
                cancelOpen()
            } finally {
                handle.close()
            }
        }
    }

    private fun retryDelay(failure: IOException): Long? {
        if (failure is WebDavHttpException && failure.kind == RemoteIoFailureKind.TransientServer) {
            val header = failure.retryAfter ?: return 0L
            return parseWebDavRetryAfterMillis(header, AndroidAppClock.wallTimeMs())
        }
        return when (failure.remoteIoFailureKind()) {
            RemoteIoFailureKind.Timeout, RemoteIoFailureKind.ConnectionReset,
            RemoteIoFailureKind.HostUnreachable, RemoteIoFailureKind.SessionInvalid -> 0L
            else -> null
        }
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val BASE_DELAY_MS = 100L
        const val JITTER_MS = 50L
        const val MAX_SERVER_DELAY_MS = 5_000L
    }
}

internal fun parseWebDavRetryAfterMillis(value: String, nowMillis: Long): Long? {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.all(Char::isDigit)) {
        val seconds = trimmed.toLongOrNull() ?: return Long.MAX_VALUE
        return if (seconds > Long.MAX_VALUE / 1_000L) Long.MAX_VALUE else seconds * 1_000L
    }
    val deadline = runCatching { ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        ?: return null
    return if (deadline <= nowMillis) 0L else runCatching { Math.subtractExact(deadline, nowMillis) }.getOrDefault(Long.MAX_VALUE)
}
