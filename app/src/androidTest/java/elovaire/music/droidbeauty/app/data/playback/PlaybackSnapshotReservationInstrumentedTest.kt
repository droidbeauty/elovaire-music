package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadHandle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackSnapshotReservationInstrumentedTest {
    @Test
    fun snapshotRetryRequiresANewDataSourceAndIsClearedByQueueReplacement() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), snapshotCleanupScope = cleanupScope) {
                error("No network access expected")
            }
            val uri = Uri.parse("elovaire-network://fixture?path=song.wav")
            factory.createDataSource()
            val failure = NetworkSnapshotRequiredException(factory, uri) {}
            assertTrue(factory.requestSnapshotRetry(failure, uri))
            factory.createDataSource()
            val staleEpoch = checkNotNull(factory.consumeSnapshotRetry(uri, 2)).first
            factory.cancelPendingSnapshotWork()
            val staleLease = NetworkPlaybackCache.SnapshotLease("fixture",
                File(context.cacheDir, "unused-${UUID.randomUUID()}"), { true }) {}
            try {
                assertFalse(factory.registerSnapshot(staleEpoch, uri, staleLease, sequence = 2L))
            } finally { staleLease.close() }
            factory.createDataSource()
            assertTrue(factory.requestSnapshotRetry(failure, uri))
            assertNull(factory.consumeSnapshotRetry(uri, 3))
            factory.createDataSource()
            assertNotNull(factory.consumeSnapshotRetry(uri, 4))
            assertTrue(factory.requestSnapshotRetry(failure, uri))
            factory.retainSnapshots(emptySet())
            factory.createDataSource()
            assertNull(factory.consumeSnapshotRetry(uri, 5))
        } finally { cleanupScope.cancel() }
    }

    @Test
    fun cancellingAnActiveStageClosesItsTransport() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "snapshot-cancel-${UUID.randomUUID()}")
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, directory)
        try {
            val snapshot = requireNotNull(cache.reserveSnapshot("source", 100))
            val operation = snapshot.operation()
            val closed = AtomicBoolean(false)
            val handle = NetworkReadHandle(ByteArrayInputStream(byteArrayOf(1)), 1, closeHandle = { closed.set(true) })
            snapshot.trackTransport(handle)
            snapshot.close()
            assertTrue(closed.get())
            assertThrows(IOException::class.java) { snapshot.checkCurrent() }
            operation.close()
        } finally {
            cache.closeWhenIdle()
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }

    @Test
    fun snapshotCanCoexistWithAnActiveVersionedReader() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "snapshot-crossfade-${UUID.randomUUID()}")
        val cache = NetworkPlaybackCache(context, 8L * 1024 * 1024, 0, directory)
        try {
            val existing = requireNotNull(cache.acquire("old-source"))
            try {
                assertTrue(existing.canWriteCache())
                val snapshot = requireNotNull(cache.reserveSnapshot("next-source", 1_000_000))
                assertFalse(existing.canWriteCache())
                snapshot.close()
                assertTrue(existing.canWriteCache())
            } finally { existing.close() }
        } finally {
            cache.closeWhenIdle()
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }

    @Test
    fun reservationsRespectBudgetAndDisabledCache() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "snapshot-budget-${UUID.randomUUID()}")
        var enabled = true
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, directory, cacheEnabled = { enabled })
        try {
            assertNull(cache.reserveSnapshot("source", 2L * 1024 * 1024 + 1))
            val first = cache.reserveSnapshot("source", 1_500_000)
            assertNotNull(first)
            assertNull(cache.reserveSnapshot("source", 1_000_000))
            assertNull(cache.acquire("other"))
            enabled = false
            assertThrows(IOException::class.java) { first!!.checkCurrent() }
            assertNull(cache.reserveSnapshot("source", 1))
            first!!.close()
            enabled = true
            assertNotNull(cache.acquire("other")?.also { it.close() })
        } finally {
            cache.closeWhenIdle()
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }

    @Test
    fun sourceRemovalRevokesAndWaitsForActiveSnapshotOperation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "snapshot-removal-${UUID.randomUUID()}")
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, directory)
        try {
            val snapshot = requireNotNull(cache.reserveSnapshot("source", 100))
            val operation = snapshot.operation()
            val removal = async(start = CoroutineStart.UNDISPATCHED) { cache.removeSourceWhenIdle("source") }
            assertFalse(removal.isCompleted)
            assertThrows(IOException::class.java) { snapshot.checkCurrent() }
            operation.close()
            removal.await()
            assertTrue(removal.isCompleted)
            assertNotNull(cache.acquire("source")?.also { it.close() })
        } finally {
            cache.closeWhenIdle()
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }
}
