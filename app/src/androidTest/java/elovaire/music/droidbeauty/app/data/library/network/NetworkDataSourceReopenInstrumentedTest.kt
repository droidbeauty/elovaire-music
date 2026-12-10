package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.VerifiedPlaybackSnapshotBuilder
import elovaire.music.droidbeauty.app.data.playback.NetworkSnapshotRequiredException
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NetworkDataSourceReopenInstrumentedTest {
    @Test
    fun validatorlessWebDavCanProduceAnIndependentlyVerifiedSnapshot(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val bytes = ByteArray(150_000) { (it % 239).toByte() }
        var requests = 0
        var activeConnections = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            requests++
            activeConnections++
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() { activeConnections-- }
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = bytes.size.toLong()
                override fun getInputStream() = ByteArrayInputStream(bytes)
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val directory = File(context.cacheDir, "snapshot-fixture-$id")
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val sourceGeneration = registry.sourceGeneration(id)
            val credentialGeneration = registry.credentialGeneration(source)
            val networkGeneration = registry.networkGeneration()
            val checkCurrent = {
                registry.requireListingAccess()
                if (!registry.isCurrent(source, sourceGeneration) ||
                    registry.credentialGeneration(source) != credentialGeneration ||
                    registry.networkGeneration() != networkGeneration
                ) throw networkSourceChangedFailure()
            }
            val open = {
                registry.openBlocking(id, "song.mp3", 0, -1, NetworkReadPurpose.Playback)
            }
            val files = OfflineMediaFileStore(directory)
            val snapshot = VerifiedPlaybackSnapshotBuilder(files, checkCurrent, open).build(open(), bytes.size.toLong())
            assertEquals(2, requests)
            assertEquals(0, activeConnections)
            files.openVerified(snapshot.name, snapshot.sizeBytes, snapshot.sha256, 100_000, 1_000, checkCurrent).use {
                assertArrayEquals(bytes.copyOfRange(100_000, 101_000), it.input.readBytes())
            }
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "changed"))
            assertThrows(NetworkRemoteIoException::class.java) {
                files.openVerified(snapshot.name, snapshot.sizeBytes, snapshot.sha256, 0, -1, checkCurrent)
            }
        } finally {
            directory.deleteRecursively()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun unverifiedMediaCannotBeReopenedAfterTheServerChangesIt(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var requests = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            requests++
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = 6L
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6))
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val dataSource = NetworkDataSourceFactory(DefaultDataSource.Factory(context)) { registry }.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec(uri))
            assertEquals(3, dataSource.read(ByteArray(3), 0, 3))
            dataSource.close()
            val failure = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(3).build())
            }
            assertEquals(RemoteIoFailureKind.Protocol, (failure.cause as NetworkRemoteIoException).kind)
            assertEquals(1, requests)
        } finally {
            dataSource.close()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun stableUnverifiedMediaSupportsSafeReopen(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val bytes = byteArrayOf(1, 2, 3, 4, 5, 6)
        var servedBytes = bytes
        var requests = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            requests++
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (getRequestProperty("Range") == null) HTTP_OK else HTTP_PARTIAL
                override fun getContentLengthLong() = if (getRequestProperty("Range") == null) 6L else 3L
                override fun getHeaderField(name: String?) = if (name == "Content-Range" && getRequestProperty("Range") != null) "bytes 3-5/6" else null
                override fun getInputStream() = ByteArrayInputStream(if (getRequestProperty("Range") == null) servedBytes else servedBytes.copyOfRange(3, 6))
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val cacheDirectory = File(context.cacheDir, "snapshot-reopen-$id")
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, cacheDirectory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var dataSource = factory.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec(uri))
            dataSource.close()
            val required = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(3).build())
            }.cause as NetworkSnapshotRequiredException
            assertTrue(factory.requestSnapshotRetry(required, uri))
            dataSource = factory.createDataSource()
            dataSource.open(DataSpec(uri))
            assertEquals(3, dataSource.read(ByteArray(3), 0, 3))
            dataSource.close()
            servedBytes = byteArrayOf(9, 9, 9, 9, 9, 9)
            dataSource.open(DataSpec.Builder().setUri(uri).setPosition(3).build())
            val tail = ByteArray(3)
            assertEquals(3, dataSource.read(tail, 0, 3))
            assertArrayEquals(bytes.copyOfRange(3, 6), tail)
            assertEquals(3, requests)
            dataSource.close()
            assertEquals(0L, dataSource.open(DataSpec.Builder().setUri(uri).setPosition(6).build()))
            assertEquals(0, dataSource.read(ByteArray(1), 0, 0))
            assertEquals(-1, dataSource.read(ByteArray(1), 0, 1))
            dataSource.close()
            val beyond = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(7).build())
            }
            assertEquals(androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, beyond.reason)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "changed"))
            assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(0).build())
            }
        } finally {
            dataSource.close()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            cacheDirectory.deleteRecursively()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun unverifiedMediaChangedDuringSnapshotNeverReachesTheReader(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var requests = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            val content = if (++requests <= 2) byteArrayOf(1, 2, 3, 4) else byteArrayOf(1, 2, 9, 4)
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = 4L
                override fun getInputStream() = ByteArrayInputStream(content)
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val cacheDirectory = File(context.cacheDir, "snapshot-mutation-$id")
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, cacheDirectory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var dataSource = factory.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec(uri))
            assertEquals(2, dataSource.read(ByteArray(2), 0, 2))
            dataSource.close()
            val required = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(2).build())
            }.cause as NetworkSnapshotRequiredException
            assertTrue(factory.requestSnapshotRetry(required, uri))
            dataSource = factory.createDataSource()
            val failure = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec(uri))
            }
            assertEquals(RemoteIoFailureKind.Protocol, (failure.cause as NetworkRemoteIoException).kind)
            assertEquals(3, requests)
        } finally {
            dataSource.close()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            cacheDirectory.deleteRecursively()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun snapshotRetryCannotCrossAnAccountChange(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var requests = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            requests++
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
        val cacheDirectory = File(context.cacheDir, "snapshot-account-$id")
        val cache = NetworkPlaybackCache(context, 2L * 1024 * 1024, 0, cacheDirectory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var dataSource = factory.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "old"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec(uri))
            assertEquals(2, dataSource.read(ByteArray(2), 0, 2))
            dataSource.close()
            val required = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(2).build())
            }.cause as NetworkSnapshotRequiredException
            assertTrue(factory.requestSnapshotRetry(required, uri))
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "new"))
            dataSource = factory.createDataSource()
            val failure = assertThrows(DataSourceException::class.java) { dataSource.open(DataSpec(uri)) }
            assertEquals(RemoteIoFailureKind.SourceRemoved, (failure.cause as NetworkRemoteIoException).kind)
            assertEquals("A changed account must not receive another request", 1, requests)
        } finally {
            dataSource.close()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            cacheDirectory.deleteRecursively()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun snapshotRetryFailsSafelyWhenDisposableCacheIsDisabled(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var requests = 0
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            requests++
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
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { null },
            snapshotCleanupScope = cleanupScope) { registry }
        var dataSource = factory.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "fixture"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec(uri))
            assertEquals(2, dataSource.read(ByteArray(2), 0, 2))
            dataSource.close()
            val required = assertThrows(DataSourceException::class.java) {
                dataSource.open(DataSpec.Builder().setUri(uri).setPosition(2).build())
            }.cause as NetworkSnapshotRequiredException
            assertTrue(factory.requestSnapshotRetry(required, uri))
            dataSource = factory.createDataSource()
            val failure = assertThrows(DataSourceException::class.java) { dataSource.open(DataSpec(uri)) }
            assertEquals(RemoteIoFailureKind.Protocol, (failure.cause as NetworkRemoteIoException).kind)
            assertEquals(2, requests)
        } finally {
            dataSource.close()
            factory.retainSnapshots(emptySet())
            cleanupScope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun cacheAcquisitionFailureClosesTheNetworkHandle(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var disconnected = false
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() { disconnected = true }
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = 6L
                override fun getHeaderField(name: String?) = if (name == "ETag") "\"v1\"" else null
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6))
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val expected = IllegalStateException("cache unavailable")
        val dataSource = NetworkDataSourceFactory(DefaultDataSource.Factory(context),
            cacheProvider = { throw expected }, registryProvider = { registry }).createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val failure = assertThrows(IllegalStateException::class.java) {
                dataSource.open(DataSpec(NetworkResourceUri.create(id, "song.mp3")))
            }
            assertSame(expected, failure)
            assertTrue(disconnected)
        } finally {
            dataSource.close()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun reopeningTheSameMediaRequiresTheOriginalRevision(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var responseTag = "\"v1\""
        var connection: HttpURLConnection? = null
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (getRequestProperty("Range") == null) HTTP_OK else HTTP_PARTIAL
                override fun getContentLengthLong() = if (getRequestProperty("Range") == null) 6L else 3L
                override fun getHeaderField(name: String?) = when (name) {
                    "ETag" -> responseTag
                    "Content-Range" -> if (getRequestProperty("Range") == null) null else "bytes 3-5/6"
                    else -> null
                }
                override fun getInputStream() = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6))
            }.also { connection = it }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val dataSource = NetworkDataSourceFactory(DefaultDataSource.Factory(context)) { registry }.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec.Builder().setUri(uri).build())
            assertEquals(listOf("\"v1\""), dataSource.responseHeaders["ETag"])
            assertEquals(3, dataSource.read(ByteArray(3), 0, 3))
            val observer = checkNotNull(NetworkFileSystemRegistry::class.java.getDeclaredField("connectivityObserver")
                .apply { isAccessible = true }.get(registry))
            val callback = checkNotNull(NetworkConnectivityObserver::class.java.getDeclaredField("onStateChanged")
                .apply { isAccessible = true }.get(observer)) as (NetworkConnectivityState) -> Unit
            callback(NetworkConnectivityState(networkAvailable = true, generation = 1))
            val failure = assertThrows(DataSourceException::class.java) { dataSource.read(ByteArray(1), 0, 1) }
            assertEquals(RemoteIoFailureKind.ConnectionReset, (failure.cause as NetworkRemoteIoException).kind)
            dataSource.close()
            val seek = DataSpec.Builder().setUri(uri).setPosition(3).build()
            dataSource.open(seek)
            assertEquals("\"v1\"", connection?.getRequestProperty("If-Match"))
            dataSource.close()
            responseTag = "\"v2\""
            assertThrows(DataSourceException::class.java) { dataSource.open(seek) }
        } finally {
            dataSource.close()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }
    @Test
    fun networkReopenDoesNotSwitchToDifferentOfflineRevision(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = context.filesDir.resolve("offline-reopen-test-$id")
        val files = OfflineMediaFileStore(directory)
        val network = byteArrayOf(1, 2, 3, 4, 5, 6)
        var ifMatch: String? = null
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (getRequestProperty("Range") == null) HTTP_OK else HTTP_PARTIAL
                override fun getContentLengthLong() = if (getRequestProperty("Range") == null) 6L else 3L
                override fun getHeaderField(name: String?) = when (name) {
                    "ETag" -> "\"v1\""
                    "Content-Range" -> if (getRequestProperty("Range") == null) null else "bytes 3-5/6"
                    else -> null
                }
                override fun getInputStream(): ByteArrayInputStream {
                    ifMatch = getRequestProperty("If-Match")
                    return ByteArrayInputStream(if (getRequestProperty("Range") == null) network else network.copyOfRange(3, 6))
                }
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs),
            applicationContext = context)
        val dao = database.offlineDownloadDao()
        val resolver = OfflineMediaResolver(sources, credentials, dao, files)
        val dataSource = NetworkDataSourceFactory(DefaultDataSource.Factory(context),
            offlineResolverProvider = { resolver }, registryProvider = { registry }).createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = NetworkResourceUri.create(id, "song.mp3")
            dataSource.open(DataSpec(uri))
            assertEquals(3, dataSource.read(ByteArray(3), 0, 3))
            dataSource.close()

            val other = byteArrayOf(7, 7)
            val stage = files.createStage()
            files.append(stage, 0, other.size.toLong(), ByteArrayInputStream(other))
            val stored = files.commit(stage, other.size.toLong())
            val hash = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val key = OfflineMediaIdentity.itemKey(source, "song.mp3")
            val media = OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.mp3", 123)
            dao.enqueue(media, OfflinePinEntity(key, "track", "explicit"), "request")
            assertEquals(1, dao.claim(key, "request"))
            assertEquals(1, dao.attachStage(key, "request", stage, "different-revision", stored.sizeBytes))
            assertEquals(1, dao.checkpoint(key, "request", stage, stored.sizeBytes))
            check(dao.publish(key, "request", stage, "different-revision", stored.name, stored.sizeBytes, hash).published)

            dataSource.open(DataSpec.Builder().setUri(uri).setPosition(3).build())
            val actual = ByteArray(3)
            assertEquals(3, dataSource.read(actual, 0, actual.size))
            assertArrayEquals(network.copyOfRange(3, 6), actual)
            assertEquals("\"v1\"", ifMatch)
        } finally {
            dataSource.close()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            directory.deleteRecursively()
        }
    }

}
