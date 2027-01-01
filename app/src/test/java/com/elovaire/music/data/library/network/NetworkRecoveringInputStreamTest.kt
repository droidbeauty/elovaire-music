package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.network.parseHttpRetryAfterMillis
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.SocketException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkRecoveringInputStreamTest {
    private val revision = NetworkWebDavRevision("\"v1\"", 6)
    private fun handle(input: InputStream, length: Long, revision: NetworkWebDavRevision? = this.revision) =
        NetworkReadHandle(input, length, revision) { }

    @Test
    fun invalidationDuringReadCannotResumeTheOldHandle() {
        var current = true
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                current = false
                return super.read(b, off, len)
            }
        }
        NetworkRecoveringInputStream(handle(input, 2), 0, revision,
            isCurrent = { current.also { current = true } },
            invalidationFailure = { NetworkRemoteIoException(RemoteIoFailureKind.ConnectionReset, "changed") },
            reopen = { _, _, _ -> error("stale reopen") }, delay = { error("stale delay") }).use {
            repeat(2) { _ -> assertThrows(NetworkRemoteIoException::class.java) { it.read() } }
        }
    }

    @Test
    fun terminalReadFailureCannotLeakMoreBytesOrWaitAfterInvalidation() {
        var current = true
        var reads = 0
        val first = object : ByteArrayInputStream(byteArrayOf(42)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (++reads > 1) return super.read(b, off, len)
                current = false
                throw SocketException("disconnected")
            }
        }
        NetworkRecoveringInputStream(handle(first, 6), 0, revision, { current },
            reopen = { _, _, _ -> error("stale reopen") }, delay = { error("stale backoff") }).use {
            assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            current = true
            assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            assertEquals(1, reads)
        }
    }

    @Test
    fun replacementCleanupPreservesRevisionFailureAndBothCloseErrors() {
        val input = object : ByteArrayInputStream(byteArrayOf(42)) {
            override fun close() = throw java.io.IOException("input")
        }
        NetworkRecoveringInputStream(handle(byteArrayOf().inputStream(), 6), 0, revision, { true },
            reopen = { _, _, _ -> NetworkReadHandle(input, 5, revision) { throw java.io.IOException("handle") } },
            delay = {}).use {
            val failure = assertThrows(NetworkRemoteIoException::class.java) { it.read() }
            assertEquals(RemoteIoFailureKind.Protocol, failure.kind)
            assertEquals("input", failure.suppressed.single().message)
            assertEquals("handle", failure.suppressed.single().suppressed.single().message)
        }
    }

    @Test
    fun invalidatedReplacementIsNeverReadEvenIfConnectivityReturns() {
        var invalidate = false
        var reads = 0
        val stream = NetworkRecoveringInputStream(handle(ByteArrayInputStream(byteArrayOf()), 6), 0, revision,
            isCurrent = { (!invalidate).also { invalidate = false } },
            reopen = { _, _, _ ->
                invalidate = true
                handle(object : InputStream() {
                    override fun read(): Int { reads++; return 0 }
                }, 6)
            }, delay = {})
        stream.use { assertThrows(NetworkRemoteIoException::class.java) { it.read() } }
        assertEquals(0, reads)
    }

    @Test
    fun reconnectsAtConsumedOffsetWithoutDuplicatingBytes() {
        val data = byteArrayOf(1, 2, 3, 4, 5, 6)
        val first = object : InputStream() {
            private var sent = false
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) throw SocketException("reset")
                sent = true
                data.copyInto(b, off, 0, 3)
                return 3
            }
        }
        var reopenedAt = -1L
        val stream = NetworkRecoveringInputStream(handle(first, 6), 0, revision, { true },
            reopen = { offset, remaining, version ->
                reopenedAt = offset
                assertEquals(3L, remaining)
                assertEquals(revision, version)
                handle(ByteArrayInputStream(data.copyOfRange(offset.toInt(), data.size)), remaining)
            }, delay = {})
        stream.use { assertArrayEquals(data, it.readBytes()) }
        assertEquals(3L, reopenedAt)
    }

    @Test
    fun retryAfterIsParsedAndHonored() {
        assertEquals(2_000L, parseHttpRetryAfterMillis("2", 0))
        assertEquals(1_000L, parseHttpRetryAfterMillis("Thu, 01 Jan 1970 00:00:02 GMT", 1_000))
        assertEquals(null, parseHttpRetryAfterMillis("bad", 0))
        val first = object : InputStream() {
            override fun read(): Int = throw SocketException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        val waits = mutableListOf<Long>()
        var attempts = 0
        NetworkRecoveringInputStream(handle(first, 6), 0, revision, { true },
            reopen = { _, _, _ ->
                if (++attempts == 1) throw WebDavHttpException(503, "1")
                handle(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6)), 6)
            }, delay = { waits.add(it) }).use { assertEquals(1, it.read()) }
        assertEquals(2, attempts)
        assertEquals(true, waits.last() >= 1_000L)
    }

    @Test
    fun invalidOrLongServerDelayStopsRecovery() {
        listOf("invalid", "6", "999999999999999999999").forEach { header ->
            val first = object : InputStream() {
                override fun read(): Int = throw SocketException("reset")
                override fun read(b: ByteArray, off: Int, len: Int): Int = read()
            }
            var attempts = 0
            NetworkRecoveringInputStream(handle(first, 6), 0, revision, { true },
                reopen = { _, _, _ -> attempts++; throw WebDavHttpException(503, header) }, delay = {}).use {
                assertThrows(WebDavHttpException::class.java) { it.read() }
            }
            assertEquals(1, attempts)
        }
    }

    @Test
    fun closingInterruptsServerBackoff() {
        val first = object : InputStream() {
            override fun read(): Int = throw SocketException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        val reopening = java.util.concurrent.CountDownLatch(1)
        val ended = java.util.concurrent.CountDownLatch(1)
        val stream = NetworkRecoveringInputStream(handle(first, 6), 0, revision, { true },
            reopen = { _, _, _ -> reopening.countDown(); throw WebDavHttpException(503, "5") })
        val worker = Thread {
            try { stream.read() } catch (_: java.io.IOException) { } finally { ended.countDown() }
        }
        worker.start()
        assertEquals(true, reopening.await(2, java.util.concurrent.TimeUnit.SECONDS))
        stream.close()
        assertEquals(true, ended.await(2, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun failedReopensStopAtTheRetryBudget() {
        val first = object : InputStream() {
            override fun read(): Int = throw SocketException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        var attempts = 0
        NetworkRecoveringInputStream(handle(first, 6), 0, revision, { true },
            reopen = { _, _, _ -> attempts++; throw SocketException("offline") }, delay = {}).use {
            assertThrows(SocketException::class.java) { it.read() }
        }
        assertEquals(2, attempts)
    }

    @Test
    fun sourceChangeDuringRecoveryPreventsReopen() {
        var current = true
        var reopened = false
        val first = object : InputStream() {
            override fun read(): Int = throw SocketException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        NetworkRecoveringInputStream(handle(first, 6), 0, revision, { current },
            reopen = { _, _, _ -> reopened = true; error("unexpected") },
            delay = { current = false }).use {
            assertThrows(NetworkRemoteIoException::class.java) { it.read() }
        }
        assertEquals(false, reopened)
    }

    @Test
    fun rejectsChangedRevisionAndNeverRetriesAuthentication() {
        val first = object : InputStream() {
            override fun read(): Int = throw SocketException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw SocketException("reset")
        }
        val stream = NetworkRecoveringInputStream(handle(first, 6), 0, revision, { true },
            reopen = { _, _, _ -> handle(ByteArrayInputStream(byteArrayOf(1)), 6, NetworkWebDavRevision("\"v2\"", 6)) }, delay = {})
        stream.use { assertThrows(NetworkRemoteIoException::class.java) { it.read() } }
        var called = false
        val auth = object : InputStream() {
            override fun read(): Int = throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "denied")
            override fun read(b: ByteArray, off: Int, len: Int): Int = read()
        }
        NetworkRecoveringInputStream(handle(auth, 6), 0, revision, { true },
            reopen = { _, _, _ -> called = true; error("unexpected") }, delay = {}).use {
            assertThrows(NetworkRemoteIoException::class.java) { it.read() }
        }
        assertEquals(false, called)
    }
}
