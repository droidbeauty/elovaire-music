package elovaire.music.droidbeauty.app.data.library.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Test

class NetworkBackendSafetyTest {
    @Test
    fun smbConcurrentRequestsReuseAnUnconnectedSession() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val clock = object : elovaire.music.droidbeauty.app.core.AppClock {
            override fun wallTimeMs() = 0L
            override fun elapsedTimeMs() = 0L
        }
        val fileSystem = SmbNetworkFileSystem(scope, clock)
        try {
            val sessionFor = SmbNetworkFileSystem::class.java.getDeclaredMethod(
                "sessionFor", NetworkLibrarySource::class.java, NetworkCredentials::class.java,
            ).apply { isAccessible = true }
            val source = networkSource(NetworkLibraryProtocol.Smb)
            val first = sessionFor.invoke(fileSystem, source, credentials())
            assertSame(first, sessionFor.invoke(fileSystem, source, credentials()))
            val changed = credentials().copy(password = "changed-作者")
            val replacement = sessionFor.invoke(fileSystem, source, changed)
            assertNotSame(first, replacement)
            assertSame(replacement, sessionFor.invoke(fileSystem, source, changed))
        } finally {
            fileSystem.release()
            scope.cancel()
        }
    }

    @Test
    fun boundedDirectoryConsumerStopsBeforeReadingAnotherEntry() {
        val iterator = (1..10).iterator()
        val consumed = mutableListOf<Int>()

        consumeWhile(iterator, { consumed.size < 3 }, consumed::add)

        assertEquals(listOf(1, 2, 3), consumed)
        assertEquals(4, iterator.next())
    }

    @Test
    fun networkProbeConvertsOrdinaryFailureButPreservesCancellation() {
        assertEquals(
            "failed",
            networkOperationResult<String>(
                attempt = { throw IllegalStateException("offline") },
                onFailure = { "failed" },
            ),
        )
        assertThrows(CancellationException::class.java) {
            networkOperationResult<String>(
                attempt = { throw CancellationException("cancelled") },
                onFailure = { "failed" },
            )
        }
    }

    @Test
    fun discoveryStartupPreservesCancellation() {
        val cancelled = CancellationException("cancel discovery")
        var cleanups = 0
        val actualCancellation = assertThrows(CancellationException::class.java) {
            startNetworkDiscovery(start = { throw cancelled }, cleanup = { cleanups++ })
        }
        assertSame(cancelled, actualCancellation)
        assertEquals(1, cleanups)
    }

    @Test
    fun discoveryStartupPreservesPrimaryFailureWhenCleanupFails() {
        val primary = IllegalStateException("discovery failed")
        val cleanup = IllegalStateException("cleanup failed")
        val actualFailure = assertThrows(IOException::class.java) {
            startNetworkDiscovery(start = { throw primary }, cleanup = { throw cleanup })
        }
        assertSame(primary, actualFailure.cause)
        assertEquals(listOf(cleanup), actualFailure.suppressed.toList())
    }

    @Test
    fun discoveryStartupTransfersCleanupOnlyAfterSuccess() {
        var cleanups = 0
        startNetworkDiscovery(start = {}, cleanup = { cleanups++ })
        assertEquals(0, cleanups)

        val denied = SecurityException("permission denied")
        val permissionFailure = assertThrows(NetworkLocalNetworkPermissionException::class.java) {
            startNetworkDiscovery(start = { throw denied }, cleanup = { cleanups++ })
        }
        assertEquals(1, cleanups)
        assertEquals(listOf(denied), permissionFailure.suppressed.toList())

        val fatal = AssertionError("fatal failure")
        val actualFatal = assertThrows(AssertionError::class.java) {
            startNetworkDiscovery(start = { throw fatal }, cleanup = { cleanups++ })
        }
        assertSame(fatal, actualFatal)
        assertEquals(2, cleanups)
    }

    @Test
    fun discoveryResolutionPropagatesCancellationToTheFlow() {
        val cancelled = CancellationException("cancel resolution")
        val failures = mutableListOf<Throwable>()
        assertTrue(resolveNetworkDiscovery(start = { throw cancelled }, close = failures::add))
        assertSame(cancelled, failures.single())
    }

    @Test
    fun discoveryResolutionClassifiesExpectedFailuresAndPropagatesFatalErrors() {
        val failures = mutableListOf<Throwable>()
        assertTrue(resolveNetworkDiscovery(start = {}, close = failures::add))
        assertFalse(resolveNetworkDiscovery(start = { throw IllegalArgumentException("invalid") }, close = failures::add))
        assertTrue(failures.isEmpty())
        assertTrue(resolveNetworkDiscovery(start = { throw SecurityException("denied") }, close = failures::add))
        assertTrue(failures.single() is NetworkLocalNetworkPermissionException)
        failures.clear()
        val platformFailure = IllegalStateException("platform failure")
        assertTrue(resolveNetworkDiscovery(start = { throw platformFailure }, close = failures::add))
        assertSame(platformFailure, failures.single().cause)
        val fatal = AssertionError("fatal failure")
        assertSame(fatal, assertThrows(AssertionError::class.java) {
            resolveNetworkDiscovery(start = { throw fatal }, close = failures::add)
        })
    }

    @Test
    fun staleNetworkOpenClosesItsHandleBeforeReturningFailure() {
        var closeCount = 0
        var inputClosed = false
        val input = object : ByteArrayInputStream(byteArrayOf(1)) {
            override fun close() {
                inputClosed = true
                super.close()
            }
        }
        val handle = NetworkReadHandle(input, 1L) { closeCount += 1 }

        val failure = assertThrows(NetworkRemoteIoException::class.java) {
            requireCurrentNetworkHandle(handle) { false }
        }

        assertEquals(RemoteIoFailureKind.SourceRemoved, failure.kind)
        assertEquals(1, closeCount)
        assertTrue(inputClosed)
    }

    @Test
    fun staleNetworkOpenDoesNotMaskFatalHandleCloseFailure() {
        val fatalFailure = AssertionError("close failed")
        val handle = NetworkReadHandle(ByteArrayInputStream(byteArrayOf(1)), 1L) {
            throw fatalFailure
        }

        val thrown = assertThrows(AssertionError::class.java) {
            requireCurrentNetworkHandle(handle) { false }
        }

        assertEquals(fatalFailure, thrown)
    }

    @Test
    fun smbSessionDoesNotRetainCredentialObjects() {
        val sessionClass = Class.forName("${SmbNetworkFileSystem::class.java.name}\$SourceSession")

        assertTrue(sessionClass.declaredFields.none { it.type == NetworkCredentials::class.java })
    }

    @Test
    fun zeroLengthWebDavReadDoesNotOpenAConnection() {
        val source = networkSource(NetworkLibraryProtocol.WebDav)
        val fileSystem = WebDavNetworkFileSystem()

        fileSystem.openBlocking(source, credentials(), "track.mp3", 0L, 0L).use { handle ->
            assertEquals(0L, handle.length)
            assertEquals(-1, handle.input.read())
        }
    }

    @Test
    fun zeroLengthSmbReadDoesNotAcquireASession() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val fileSystem = SmbNetworkFileSystem(scope)
        try {
            fileSystem.openBlocking(networkSource(NetworkLibraryProtocol.Smb), credentials(), "track.mp3", 0L, 0L)
                .use { handle ->
                    assertEquals(0L, handle.length)
                    assertEquals(-1, handle.input.read())
                }
        } finally {
            fileSystem.release()
            scope.cancel()
        }
    }

    @Test
    fun smbReadRejectsPathsThatEscapeOrChangeSegmentsBeforeConnecting() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val fileSystem = SmbNetworkFileSystem(scope)
        try {
            listOf("../outside.mp3", "folder/../../outside.mp3", "folder\\outside.mp3", "track\u0000.mp3")
                .forEach { path ->
                    assertThrows(IOException::class.java) {
                        fileSystem.openBlocking(networkSource(NetworkLibraryProtocol.Smb), credentials(), path, 0L, -1L)
                    }
                }
        } finally {
            fileSystem.release()
            scope.cancel()
        }
    }

    private fun networkSource(protocol: NetworkLibraryProtocol) = NetworkLibrarySource(
        id = "source",
        name = "Source",
        protocol = protocol,
        server = "not-a-valid-server",
        shareOrPath = "share",
        username = "",
        credentialKey = "credential",
    )

    private fun credentials() = NetworkCredentials(username = "", password = "")
}
