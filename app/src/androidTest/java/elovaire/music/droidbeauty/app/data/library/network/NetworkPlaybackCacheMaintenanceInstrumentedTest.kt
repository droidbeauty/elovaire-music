package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.NetworkCacheCleanupJournal
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCacheRuntime
import elovaire.music.droidbeauty.app.data.playback.networkCacheSourcePrefix
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NetworkPlaybackCacheMaintenanceInstrumentedTest {
    @Test
    fun failedRepeatedInvalidationRetainsTheDurableMarker(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.cacheDir.resolve("network-journal-test-$id")
        val preferenceName = "network-journal-test-$id"
        val backing = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        var failCommit = false
        val preferences = object : SharedPreferences by backing {
            override fun edit(): SharedPreferences.Editor {
                val editor = backing.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                        editor.putString(key, value)
                        return this
                    }
                    override fun commit(): Boolean = if (failCommit) false else editor.commit()
                }
            }
        }
        val journal = NetworkCacheCleanupJournal(preferences)
        val owner = NetworkPlaybackCache(context, 4L * 1024 * 1024, 0, directory, journal)
        try {
            owner.markSourceForRemoval("source")
            val original = journal.read()["source"]
            failCommit = true
            assertThrows(IllegalStateException::class.java) { owner.markSourceForRemoval("source") }
            assertEquals(original, journal.read()["source"])
            assertNull(owner.acquire("source"))
            failCommit = false
            owner.recoverPendingRemovals()
            assertTrue(journal.read().isEmpty())
            checkNotNull(owner.acquire("source")).close()
        } finally {
            owner.closeWhenIdle()
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
            backing.edit().clear().commit()
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun runtimeReportsCleanupFailureAndRetriesTheDurableMarker(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.cacheDir.resolve("network-runtime-failure-$id")
        val preferenceName = "network-runtime-failure-$id"
        val backing = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val failCommit = AtomicBoolean(false)
        val preferences = object : SharedPreferences by backing {
            override fun edit(): SharedPreferences.Editor {
                val editor = backing.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                        editor.putString(key, value)
                        return this
                    }
                    override fun commit(): Boolean = if (failCommit.get()) false else editor.commit()
                }
            }
        }
        val journal = NetworkCacheCleanupJournal(preferences)
        val owner = NetworkPlaybackCache(context, 4L * 1024 * 1024, 0, directory, journal)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val failures = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val runtime = NetworkPlaybackCacheRuntime(owner, scope, Dispatchers.IO) { failures.add(it) }
        try {
            owner.markSourceForRemoval("source")
            failCommit.set(true)
            runtime.requestCleanup()
            runtime.awaitCleanup()
            assertEquals(1, failures.size)
            assertTrue(failures.single() is IllegalStateException)
            assertTrue(journal.read().containsKey("source"))

            failCommit.set(false)
            runtime.requestCleanup()
            runtime.awaitCleanup()
            assertEquals(1, failures.size)
            assertTrue(journal.read().isEmpty())
        } finally {
            failCommit.set(false)
            runtime.closeWhenIdle()
            scope.cancel()
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
            backing.edit().clear().commit()
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun failedCacheOpenCanRetryAfterTheDirectoryIsReleased(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("network-open-test-${UUID.randomUUID()}")
        val first = NetworkPlaybackCache(context, 4L * 1024 * 1024, 0, directory)
        val second = NetworkPlaybackCache(context, 4L * 1024 * 1024, 0, directory)
        try {
            checkNotNull(first.acquire("source")).close()
            assertNull(second.acquire("source"))
            first.closeWhenIdle()
            checkNotNull(second.acquire("source")).close()
        } finally {
            first.closeWhenIdle()
            second.closeWhenIdle()
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
        }
    }

    @Test
    fun resizingWaitsForReadersAndEvictsToTheNewLimit(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("network-resize-test-${UUID.randomUUID()}")
        val owner = NetworkPlaybackCache(context, 4L * 1024 * 1024, 0, directory)
        val lease = checkNotNull(owner.acquire("source"))
        try {
            repeat(3) { index ->
                val key = networkCacheSourcePrefix("source") + index
                val size = 1024 * 1024
                val hole = lease.cache.startReadWrite(key, 0, size.toLong())
                try {
                    val file = lease.cache.startFile(key, 0, size.toLong())
                    java.io.RandomAccessFile(file, "rw").use { it.setLength(size.toLong()) }
                    lease.cache.commitFile(file, size.toLong())
                } finally { lease.cache.releaseHoleSpan(hole) }
            }
            assertEquals(3L * 1024 * 1024, lease.cache.cacheSpace)
            val resize = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                owner.resizeWhenIdle(2L * 1024 * 1024)
            }
            assertFalse(resize.isCompleted)
            assertNull(owner.acquire("source"))
            lease.close()
            resize.await()
            val after = checkNotNull(owner.acquire("source"))
            try { assertTrue(after.cache.cacheSpace <= 2L * 1024 * 1024) } finally { after.close() }
        } finally {
            lease.close()
            owner.closeWhenIdle()
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
        }
    }

    @Test
    fun runtimeSchedulesCleanupAndPreservesPendingWorkOnShutdown(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.cacheDir.resolve("network-runtime-test-$id")
        val preferenceName = "network-runtime-test-$id"
        val preferences = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val journal = NetworkCacheCleanupJournal(preferences)
        val owner = NetworkPlaybackCache(context, 8L * 1024 * 1024, 0, directory, journal)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val failures = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val runtime = NetworkPlaybackCacheRuntime(owner, scope, Dispatchers.IO) { failures.add(it) }
        var first: NetworkPlaybackCache.Lease? = null
        var second: NetworkPlaybackCache.Lease? = null
        try {
            first = checkNotNull(owner.acquire("first"))
            val mutation = runtime.beginSourceMutation("first")
            runtime.requestCleanup()
            mutation.close()
            val cleanup = async(start = CoroutineStart.UNDISPATCHED) { runtime.awaitCleanup() }
            assertFalse(cleanup.isCompleted)
            first.close()
            first = null
            cleanup.await()
            assertTrue(journal.read().isEmpty())

            second = checkNotNull(owner.acquire("second"))
            runtime.beginSourceMutation("second").close()
            val shutdown = async(start = CoroutineStart.UNDISPATCHED) { runtime.closeWhenIdle() }
            assertFalse(shutdown.isCompleted)
            // Keep the reader open until cancellation has stopped the cleanup job.
            // Otherwise a completed cleanup can legitimately remove the marker.
            runtime.awaitCleanup()
            assertTrue(journal.read().containsKey("second"))
            second.close()
            second = null
            shutdown.await()
            assertTrue(journal.read().containsKey("second"))
            assertTrue(failures.isEmpty())
        } finally {
            first?.close()
            second?.close()
            runtime.closeWhenIdle()
            scope.cancel()
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
            preferences.edit().clear().commit()
            context.deleteSharedPreferences(preferenceName)
        }
    }

    @Test
    fun pendingSourceCleanupSurvivesRestartAndRepeatedInvalidation(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.cacheDir.resolve("network-recovery-test-$id")
        val preferences = context.getSharedPreferences("network-recovery-test-$id", Context.MODE_PRIVATE)
        val journal = NetworkCacheCleanupJournal(preferences)
        var owner = NetworkPlaybackCache(context, 8L * 1024 * 1024, 0, directory, journal)
        try {
            val lease = checkNotNull(owner.acquire("first"))
            val key = networkCacheSourcePrefix("first") + "item"
            val hole = lease.cache.startReadWrite(key, 0, 3)
            try {
                val file = lease.cache.startFile(key, 0, 3)
                file.writeBytes(byteArrayOf(1, 2, 3))
                lease.cache.commitFile(file, 3)
            } finally { lease.cache.releaseHoleSpan(hole) }
            owner.markSourceForRemoval("first")
            assertNull(owner.acquire("first"))
            val purge = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { owner.recoverPendingRemovals() }
            assertFalse(purge.isCompleted)
            owner.markSourceForRemoval("first")
            purge.cancel()
            purge.join()
            lease.close()
            owner.closeWhenIdle()

            owner = NetworkPlaybackCache(context, 8L * 1024 * 1024, 0, directory, journal)
            assertNull(owner.acquire("first"))
            owner.recoverPendingRemovals()
            assertTrue(journal.read().isEmpty())
            val after = checkNotNull(owner.acquire("first"))
            try { assertFalse(after.cache.keys.contains(key)) } finally { after.close() }

            val mutation = owner.beginSourceMutation("first")
            val duringMutation = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                owner.recoverPendingRemovals()
            }
            assertFalse(duringMutation.isCompleted)
            assertNull(owner.acquire("first"))
            mutation.close()
            duringMutation.await()
            assertTrue(journal.read().isEmpty())
            checkNotNull(owner.acquire("first")).close()
        } finally {
            owner.closeWhenIdle()
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
            preferences.edit().clear().commit()
            context.deleteSharedPreferences("network-recovery-test-$id")
        }
    }

    @Test
    fun sourcePurgeAndClearWaitForReadersAndPreserveOtherSources(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("network-maintenance-test-${UUID.randomUUID()}")
        val digestDirectory = context.cacheDir.resolve("${directory.name}-digests")
        val owner = NetworkPlaybackCache(context, 8L * 1024 * 1024, 0, directory)
        val first = checkNotNull(owner.acquire("first"))
        val second = checkNotNull(owner.acquire("second"))
        fun addSpan(key: String): java.io.File {
            val cache = first.cache
            val hole = cache.startReadWrite(key, 0, 3)
            try {
                val file = cache.startFile(key, 0, 3)
                file.writeBytes(byteArrayOf(1, 2, 3))
                cache.commitFile(file, 3)
                return checkNotNull(cache.getCachedSpans(key).first().file)
            } finally { cache.releaseHoleSpan(hole) }
        }
        val firstKey = networkCacheSourcePrefix("first") + "first"
        val secondKey = networkCacheSourcePrefix("second") + "second"
        val firstFile = addSpan(firstKey)
        val secondFile = addSpan(secondKey)
        try {
            assertTrue(owner.usageBytes() >= 6)
            val purge = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { owner.removeSourceWhenIdle("first") }
            assertFalse(purge.isCompleted)
            assertNull(owner.acquire("first"))
            val extra = owner.acquire("second")
            assertNotNull(extra)
            extra?.close()
            first.close()
            purge.await()
            assertFalse(firstFile.exists())
            assertTrue(secondFile.exists())
            assertEquals(setOf(secondKey), second.cache.keys)
            val clear = async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { owner.clearWhenIdle() }
            assertFalse(clear.isCompleted)
            assertNull(owner.acquire("second"))
            second.close()
            clear.await()
            assertEquals(0L, owner.usageBytes())
            assertFalse(directory.exists())
        } finally {
            first.close()
            second.close()
            owner.closeWhenIdle()
            directory.deleteRecursively()
            digestDirectory.deleteRecursively()
        }
    }
}
