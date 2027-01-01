package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTrackStatusInstrumentedTest {
    @Test
    fun overlappingObserversVerifyEachGenerationOnce() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = context.cacheDir.resolve("offline-status-test-$id")
        val files = OfflineMediaFileStore(directory)
        val dao = db.offlineDownloadDao()
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        val uri = NetworkResourceUri.create(id, "song.flac")
        val request = UUID.randomUUID().toString()
        val debug = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        fun bytes() = if (!debug) 0L else java.io.File("/proc/self/io").readLines().first { it.startsWith("rchar:") }.substringAfter(": ").toLong()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val reader = OfflineTrackStatusReader(sources, credentials, dao, files)
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "explicit"), request)
            val stage = files.createStage()
            val size = 10L * 1024 * 1024
            assertEquals(1, dao.claim(key, request))
            assertEquals(1, dao.attachStage(key, request, stage, "revision", size))
            files.append(stage, 0, size, ByteArrayInputStream(ByteArray(size.toInt())))
            assertEquals(1, dao.checkpoint(key, request, stage, size))
            val stored = files.commit(stage, size)
            val hash = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertTrue(dao.publish(key, request, stage, "revision", stored.name, size, hash).published)
            repeat(13) { sample ->
                val before = bytes()
                val start = System.nanoTime()
                withTimeout(10_000) {
                    List(5) {
                        async { reader.observe(uri).first { it?.isAvailableOffline == true } }
                    }.awaitAll()
                }
                val elapsed = System.nanoTime() - start
                val read = bytes() - before
                android.util.Log.i("OfflineProjection", "observe 10 $sample $elapsed ${if (debug) read else -1}")
                if (debug) assertTrue("Unexpected verification bytes: $read", read in size until 2 * size)
            }
            java.io.RandomAccessFile(directory.resolve(stored.name), "rw").use { it.write(1) }
            withTimeout(10_000) {
                reader.observe(uri).first { it?.snapshot == OfflineSnapshotAvailability.MissingOrCorrupt }
            }
            Unit
        } finally {
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun observesProgressAndOnlyMarksAnAuthorizedVerifiedSnapshotAvailable(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val writer = ElovaireDatabase.create(context)
        val reader = ElovaireDatabase.create(context)
        val dao = writer.offlineDownloadDao()
        val directory = context.filesDir.resolve("offline-status-test-$id")
        val files = OfflineMediaFileStore(directory)
        val statuses = Channel<OfflineTrackStatus?>(Channel.UNLIMITED)
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        val request = UUID.randomUUID().toString()
        val uri = NetworkResourceUri.create(id, "song.flac")
        sources.upsert(source)
        credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
        val observer = launch { OfflineTrackStatusReader(sources, credentials, reader.offlineDownloadDao(), files)
            .observe(uri).collect { statuses.send(it) } }
        suspend fun awaitStatus(predicate: (OfflineTrackStatus) -> Boolean): OfflineTrackStatus = withTimeout(10_000) {
            while (true) {
                val value = statuses.receive()
                if (value != null && predicate(value)) return@withTimeout value
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }
        try {
            val initial = awaitStatus { it.snapshot == OfflineSnapshotAvailability.None }
            assertFalse(initial.isAvailableOffline)
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "explicit"), request)
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "album", "7"), UUID.randomUUID().toString())
            assertTrue(awaitStatus { it.explicitlyPinned }.pinCount > 0)
            val bytes = "original audio".toByteArray()
            val stage = files.createStage()
            assertEquals(1, dao.claim(key, request))
            assertEquals(1, dao.attachStage(key, request, stage, "revision", bytes.size.toLong()))
            files.append(stage, 0, bytes.size.toLong(), ByteArrayInputStream(bytes))
            assertEquals(1, dao.checkpoint(key, request, stage, bytes.size.toLong()))
            assertEquals(bytes.size.toLong(), awaitStatus { it.downloadedBytes == bytes.size.toLong() }.downloadedBytes)
            val stored = files.commit(stage, bytes.size.toLong())
            val hash = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertTrue(dao.publish(key, request, stage, "revision", stored.name, stored.sizeBytes, hash).published)
            assertTrue(awaitStatus { it.snapshot == OfflineSnapshotAvailability.Verified }.isAvailableOffline)
            sources.upsert(source.copy(enabled = false))
            val disabled = awaitStatus { !it.sourceEnabled }
            assertFalse(disabled.isAvailableOffline)
            assertEquals(OfflineSnapshotAvailability.AuthorizationUnavailable, disabled.snapshot)
            directory.resolve(stored.name).writeBytes(byteArrayOf(1))
            sources.upsert(source.copy(name = "Renamed"))
            val failed = awaitStatus { it.sourceEnabled && it.snapshot == OfflineSnapshotAvailability.MissingOrCorrupt &&
                it.downloadState == OfflineTrackTransferState.Failed && it.failureKind == "SnapshotUnavailable" }
            assertFalse(failed.isAvailableOffline)
            assertEquals(1, dao.queueCollectionRetries("album", "7", UUID.randomUUID().toString()))
            assertEquals("Queued", dao.download(key)?.state)
            credentials.remove(source.credentialKey)
            assertFalse(awaitStatus { it.snapshot == OfflineSnapshotAvailability.AuthorizationUnavailable }.isAvailableOffline)
        } finally {
            observer.cancel()
            dao.removePinWithResult(key, "track", "explicit")
            dao.removePinWithResult(key, "album", "7")
            dao.deleteUnpinned(key)
            sources.remove(id)
            credentials.remove(source.credentialKey)
            statuses.close()
            writer.close()
            reader.close()
            directory.deleteRecursively()
        }
    }
}
