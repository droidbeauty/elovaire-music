package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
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
