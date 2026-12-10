package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.NetworkSnapshotRequiredException
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class SnapshotRetryCancellationInstrumentedTest {
    @Test
    fun cancellationAfterRetryIsConsumedPreventsSnapshotPublication() = verifyCancelledRetry(removeFromQueue = false)

    @Test
    fun removedAndReaddedItemCannotPublishAnOldRetry() = verifyCancelledRetry(removeFromQueue = true)

    private fun verifyCancelledRetry(removeFromQueue: Boolean) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = 4L
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val directory = File(context.cacheDir, "snapshot-retry-cancel-$id")
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, directory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val uri = NetworkResourceUri.create(id, "song.mp3")
        val dataSource = factory.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val required = NetworkSnapshotRequiredException(factory, uri) {
                entered.countDown()
                check(proceed.await(10, TimeUnit.SECONDS))
            }
            assertTrue(factory.requestSnapshotRetry(required, uri))
            // The retry must use a later data source than the one that requested it.
            val retry = factory.createDataSource()
            val openJob = async(Dispatchers.IO) { runCatching { retry.open(DataSpec(uri)) } }
            try {
                assertTrue(withContext(Dispatchers.IO) { entered.await(10, TimeUnit.SECONDS) })
                val cancelled = if (removeFromQueue) {
                    val other = NetworkResourceUri.create(id, "other.mp3")
                    factory.retainSnapshots(setOf(other))
                    factory.retainSnapshots(setOf(other, uri))
                    true
                } else factory.cancelPendingSnapshotWork()
                proceed.countDown()
                assertTrue("A cancelled retry must not publish a snapshot", openJob.await().isFailure)
                assertTrue("Consumed retry must still count as pending work", cancelled)
            } finally {
                proceed.countDown()
                openJob.await()
                retry.close()
            }
        } finally {
            proceed.countDown()
            dataSource.close()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }
}
