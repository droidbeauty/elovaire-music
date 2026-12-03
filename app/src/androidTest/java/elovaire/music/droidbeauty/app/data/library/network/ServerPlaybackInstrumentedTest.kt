package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class ServerPlaybackInstrumentedTest {
    @Test
    fun jellyfinRenewsAnExpiredSessionOnce(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var sessions = 0
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ ->
            val session = ++sessions
            object : RemoteMusicSource {
                override fun probe() = Unit
                override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
                override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead {
                    if (session == 1) throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "expired")
                    val body = "RIFF".toResponseBody("audio/wav".toMediaType())
                    val response = Response.Builder().request(Request.Builder().url("https://server.example").build())
                        .protocol(Protocol.HTTP_1_1).code(200).message("fixture").body(body).build()
                    return ServerOriginalRead(body.byteStream(), body.contentLength(), null, response)
                }
            }
        })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            registry.openServerItemBlocking(id, "track", 0, -1, NetworkReadPurpose.Playback).use {
                assertEquals("RIFF", it.input.readBytes().decodeToString())
            }
            assertEquals(2, sessions)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun serverDownloadWithoutValidatorRequiresTwoMatchingCompleteReads(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin, "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = context.filesDir.resolve("server-unverified-$id")
        var opens = 0
        val server = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead {
                assertEquals(NetworkReadPurpose.Download, purpose)
                opens++
                val body = ByteArray(4096) { it.toByte() }.toResponseBody("audio/wav".toMediaType())
                val response = Response.Builder().request(Request.Builder().url("https://server.example").build())
                    .protocol(Protocol.HTTP_1_1).code(200).message("fixture").body(body).build()
                return ServerOriginalRead(body.byteStream(), body.contentLength(), null, response)
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> server })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val resource = NetworkResourceReference.ServerItem("opaque")
            val key = OfflineMediaIdentity.itemKey(source, resource)
            val dao = database.offlineDownloadDao()
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "", 123, serverItemId = resource.itemId),
                OfflinePinEntity(key, "track", "explicit"), "request")
            assertTrue(OfflineTransferEngine(dao, OfflineMediaFileStore(directory), registry, 0).transfer(key, "request") is OfflineTransferResult.Published)
            assertEquals(2, opens)
            assertTrue(dao.playableMedia(key) != null)
        } finally {
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
        }
    }

    @Test
    fun serverItemDownloadsAndPlaysOfflineWithoutAPath(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = context.filesDir.resolve("server-offline-test-$id")
        val files = OfflineMediaFileStore(directory)
        val bytes = ByteArray(4096) { (it * 17).toByte() }
        var online = true
        val revision = ServerOriginalRevision("\"v1\"", bytes.size.toLong())
        val server = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead {
                if (!online) throw IOException("fixture offline")
                if (expected != null && expected != revision) throw IOException("revision changed")
                // This server supplies a strong ETag but does not support ranges.
                if (length > 0) throw IOException("ranges unsupported")
                val end = if (length < 0) bytes.size else minOf(bytes.size.toLong(), position + length).toInt()
                val body = bytes.copyOfRange(position.toInt(), end).toResponseBody("audio/wav".toMediaType())
                val response = Response.Builder().request(Request.Builder().url("https://server.example").build())
                    .protocol(Protocol.HTTP_1_1).code(200).message("fixture").body(body).build()
                return ServerOriginalRead(body.byteStream(), body.contentLength(), revision, response)
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> server })
        val dao = database.offlineDownloadDao()
        val resolver = OfflineMediaResolver(sources, credentials, dao, files)
        val dataSource = NetworkDataSourceFactory(DefaultDataSource.Factory(context),
            offlineResolverProvider = { resolver }, registryProvider = { registry }).createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val resource = NetworkResourceReference.ServerItem("../opaque/track")
            val key = OfflineMediaIdentity.itemKey(source, resource)
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "", 123,
                serverItemId = resource.itemId), OfflinePinEntity(key, "track", "explicit"), "request")
            val result = OfflineTransferEngine(dao, files, registry, 0).transfer(key, "request")
            assertTrue(result is OfflineTransferResult.Published)
            online = false
            val uri = NetworkResourceUri.createItem(id, resource.itemId)
            assertEquals(256L, dataSource.open(DataSpec.Builder().setUri(uri).setPosition(128).setLength(256).build()))
            val actual = ByteArray(256)
            assertEquals(actual.size, dataSource.read(actual, 0, actual.size))
            assertArrayEquals(bytes.copyOfRange(128, 384), actual)
        } finally {
            dataSource.close()
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
        }
    }

    @Test
    fun routesOpaqueItemAndRejectsChangedRevisionOnSeek(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val bytes = byteArrayOf(1, 2, 3, 4, 5, 6)
        val directory = context.cacheDir.resolve("server-cache-test-$id")
        val cache = NetworkPlaybackCache(context, 4L * 1024 * 1024, 0, directory)
        var revision = ServerOriginalRevision("\"v1\"", bytes.size.toLong())
        var requestedItem = ""
        val server = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?, purpose: NetworkReadPurpose): ServerOriginalRead {
                requestedItem = itemId
                val end = if (length < 0) bytes.size else minOf(bytes.size.toLong(), position + length).toInt()
                val body = bytes.copyOfRange(position.toInt(), end).toResponseBody("audio/wav".toMediaType())
                val response = Response.Builder().request(Request.Builder().url("https://server.example").build())
                    .protocol(Protocol.HTTP_1_1).code(200).message("fixture").body(body).build()
                return ServerOriginalRead(body.byteStream(), body.contentLength(), revision, response)
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> server })
        val dataSource = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache }) { registry }.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = NetworkResourceUri.createItem(id, "../opaque/track")
            assertEquals(6L, dataSource.open(DataSpec(uri)))
            val first = ByteArray(3)
            assertEquals(3, dataSource.read(first, 0, first.size))
            assertArrayEquals(byteArrayOf(1, 2, 3), first)
            assertEquals("../opaque/track", requestedItem)
            dataSource.close()
            val seek = DataSpec.Builder().setUri(uri).setPosition(3).build()
            assertEquals(3L, dataSource.open(seek))
            val second = ByteArray(3)
            assertEquals(3, dataSource.read(second, 0, second.size))
            assertArrayEquals(byteArrayOf(4, 5, 6), second)
            dataSource.close()
            revision = ServerOriginalRevision("\"v2\"", bytes.size.toLong())
            assertThrows(DataSourceException::class.java) { dataSource.open(seek) }
        } finally {
            dataSource.close()
            cache.closeWhenIdle()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
            context.cacheDir.resolve("${directory.name}-digests").deleteRecursively()
        }
    }
}
