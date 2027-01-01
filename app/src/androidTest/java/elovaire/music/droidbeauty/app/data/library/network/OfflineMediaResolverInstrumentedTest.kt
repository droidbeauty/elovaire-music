package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class OfflineMediaResolverInstrumentedTest {
    private class NetworkTrafficCounter : TransferListener {
        var networkBytes = 0
            private set

        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork) networkBytes += bytesTransferred
        }
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }

    private suspend fun assertSourceChangeRejectsOpen(
        dao: OfflineDownloadDao,
        sources: NetworkLibrarySourceStore,
        credentials: NetworkCredentialStore,
        files: OfflineMediaFileStore,
        source: NetworkLibrarySource,
    ) {
        val changingDao = object : OfflineDownloadDao by dao {
            var reads = 0
            override suspend fun playableMedia(itemKey: String): OfflineMediaEntity? {
                val result = dao.playableMedia(itemKey)
                if (++reads == 2) sources.upsert(source.copy(name = "Changed during lookup"))
                return result
            }
        }
        val changingResolver = OfflineMediaResolver(sources, credentials, changingDao, files)
        assertTrue(runCatching { changingResolver.open(source.id, "song.flac", 0, -1)?.close() }
            .exceptionOrNull() is NetworkRemoteIoException)
    }

    @Test
    fun pinnedSnapshotReadsWithoutNetworkAndStopsAfterSourceChange(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val directory = context.filesDir.resolve("offline-resolver-test-$id")
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val files = OfflineMediaFileStore(directory)
        var unavailable = 0
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val data = "original offline audio bytes".toByteArray()
            val stage = files.createStage()
            files.append(stage, 0, data.size.toLong(), ByteArrayInputStream(data))
            val stored = files.commit(stage, data.size.toLong())
            val hash = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val key = OfflineMediaIdentity.itemKey(source, "song.flac")
            val dao = database.offlineDownloadDao()
            val media = OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123)
            val pin = OfflinePinEntity(key, "track", "explicit")
            dao.enqueue(media, pin, "request")
            assertEquals(1, dao.claim(key, "request"))
            assertEquals(1, dao.attachStage(key, "request", stage, "revision", stored.sizeBytes))
            assertEquals(1, dao.checkpoint(key, "request", stage, stored.sizeBytes))
            check(dao.publish(key, "request", stage, "revision", stored.name, stored.sizeBytes, hash).published)
            val resolver = OfflineMediaResolver(sources, credentials, dao, files, { unavailable++ })

            assertSourceChangeRejectsOpen(dao, sources, credentials, files, source)
            checkNotNull(files.deleteLease(stored.name)).close()
            sources.upsert(source)
            val blankRevision = object : OfflineDownloadDao by dao {
                override suspend fun playableMedia(itemKey: String) = dao.playableMedia(itemKey)?.copy(revisionKey = " ")
            }
            assertNull(OfflineMediaResolver(sources, credentials, blankRevision, files).open(id, "song.flac", 0, -1))

            var lookups = 0
            val revokingDao = object : OfflineDownloadDao by dao {
                override suspend fun playableMedia(itemKey: String): OfflineMediaEntity? {
                    if (++lookups == 2) dao.removePinWithResult(key, "track", "explicit")
                    return dao.playableMedia(itemKey)
                }
            }
            assertNull(OfflineMediaResolver(sources, credentials, revokingDao, files).open(id, "song.flac", 0, -1))
            dao.enqueue(media, pin, "request-repin")

            val traffic = NetworkTrafficCounter()
            val dataSource = NetworkDataSourceFactory(
                DefaultDataSource.Factory(context),
                offlineResolverProvider = { resolver },
                registryProvider = { error("Offline playback must not contact the server") },
            ).createDataSource()
            dataSource.addTransferListener(traffic)
            val uri = NetworkResourceUri.create(id, "song.flac")
            assertEquals(7L, dataSource.open(DataSpec.Builder().setUri(uri).setPosition(9).setLength(7).build()))
            val slice = ByteArray(7)
            assertEquals(7, dataSource.read(slice, 0, slice.size))
            assertArrayEquals(data.copyOfRange(9, 16), slice)
            dataSource.close()
            assertEquals(0, traffic.networkBytes)

            checkNotNull(resolver.open(id, "song.flac", 9, 7)).use { handle ->
                assertEquals(7L, handle.length)
                assertArrayEquals(data.copyOfRange(9, 16), handle.input.readBytes())
            }
            assertTrue(runCatching { resolver.open(id, "song.flac", data.size.toLong() + 1, -1) }.exceptionOrNull() is NetworkRangeException)
            val active = checkNotNull(resolver.open(id, "song.flac", 0, -1))
            assertEquals(data[0].toInt() and 0xff, active.input.read())
            sources.upsert(source.copy(name = "Renamed"))
            assertThrows(NetworkRemoteIoException::class.java) { active.input.read() }
            active.close()
            checkNotNull(resolver.open(id, "song.flac", 0, -1)).use { assertArrayEquals(data, it.input.readBytes()) }
            val credentialChange = checkNotNull(resolver.open(id, "song.flac", 0, -1))
            credentials.put(id, source.credentialKey, NetworkCredentials("other-user", "secret"))
            assertThrows(NetworkRemoteIoException::class.java) { credentialChange.input.read() }
            credentialChange.close()
            assertNull(resolver.open(id, "song.flac", 0, -1))
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            assertEquals("request-repin", dao.removePinWithResult(key, "track", "explicit").cleanupRequestId)
            assertNull(resolver.open(id, "song.flac", 0, -1))
            assertThrows(DataSourceException::class.java) { dataSource.open(DataSpec(uri)) }
            dataSource.close()
            dao.enqueue(media, pin, "request-2")
            checkNotNull(resolver.open(id, "song.flac", 0, -1)).use { assertArrayEquals(data, it.input.readBytes()) }
            assertNull(resolver.open(id, "song.flac", 0, -1, expectedRevisionKey = "another-revision"))

            database.openHelper.writableDatabase.execSQL("UPDATE offline_media SET sha256 = ? WHERE itemKey = ?", arrayOf("invalid", key))
            assertNull(resolver.open(id, "song.flac", 0, -1))
            assertEquals(1, unavailable)
            database.openHelper.writableDatabase.execSQL("UPDATE offline_media SET sha256 = ?, sizeBytes = ? WHERE itemKey = ?", arrayOf<Any>(hash, -1L, key))
            assertNull(resolver.open(id, "song.flac", 0, -1))
            assertEquals(2, unavailable)
            database.openHelper.writableDatabase.execSQL("UPDATE offline_media SET sizeBytes = ? WHERE itemKey = ?", arrayOf<Any>(data.size, key))

            File(directory, stored.name).writeBytes(byteArrayOf(1))
            assertNull(resolver.open(id, "song.flac", 0, -1))
            assertEquals(3, unavailable)
            val replacement = source.copy(username = "other", credentialKey = "other-$id")
            sources.upsert(replacement)
            credentials.put(id, replacement.credentialKey, NetworkCredentials("other", "secret"))
            assertNull(resolver.open(id, "song.flac", 0, -1))
            credentials.remove(replacement.credentialKey)
        } finally {
            NetworkLibrarySourceStore(context).remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            directory.deleteRecursively()
        }
    }
}
