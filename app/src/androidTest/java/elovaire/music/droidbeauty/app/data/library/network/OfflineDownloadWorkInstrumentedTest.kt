package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.util.UUID
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadWorkInstrumentedTest {
    @Test
    fun scheduledMissingSourceRecordsFailure(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://missing.invalid", "", "user", "test-$id")
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        val request = UUID.randomUUID().toString()
        val database = ElovaireDatabase.create(context)
        val dao = database.offlineDownloadDao()
        val workManager = WorkManager.getInstance(context)
        val uniqueName = OfflineDownloadWork.uniqueName(key, request)
        try {
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "test"), request)
            OfflineDownloadWork.enqueue(context, key, request).result.get()
            val work = withTimeout(60_000) {
                while (true) {
                    val infos = workManager.getWorkInfosForUniqueWork(uniqueName).get()
                    if (infos.isNotEmpty() && infos.all { it.state.isFinished }) return@withTimeout infos
                    delay(100)
                }
                @Suppress("UNREACHABLE_CODE") emptyList<WorkInfo>()
            }
            assertEquals(1, work.size)
            assertEquals(WorkInfo.State.FAILED, work.single().state)
            assertEquals("Failed", dao.download(key)?.state)
            assertEquals("SourceRemoved", dao.download(key)?.failureKind)
            assertEquals(request, dao.removePinWithResult(key, "track", "test").cleanupRequestId)
            assertEquals(1, dao.deleteUnpinned(key))
        } finally {
            workManager.cancelUniqueWork(uniqueName).result.get()
            database.close()
        }
    }
    @Test
    fun appStartupSchedulesPersistedQueuedTransfer(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://missing.invalid", "", "user", "test-$id")
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        val request = UUID.randomUUID().toString()
        val database = ElovaireDatabase.create(context)
        val dao = database.offlineDownloadDao()
        val workManager = WorkManager.getInstance(context)
        val uniqueName = OfflineDownloadWork.uniqueName(key, request)
        val removalKey = OfflineMediaIdentity.itemKey(source, "remove.flac")
        val removalRequest = UUID.randomUUID().toString()
        val files = OfflineMediaFileStore(context.filesDir.resolve("remote-offline-v1"))
        var snapshotName: String? = null
        try {
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "test"), request)
            dao.enqueue(OfflineMediaEntity(removalKey, id, OfflineMediaIdentity.sourceScope(source), "remove.flac", 124),
                OfflinePinEntity(removalKey, "track", "test"), removalRequest)
            val stage = files.createStage()
            val bytes = byteArrayOf(1, 2, 3)
            files.append(stage, 0, 3, ByteArrayInputStream(bytes))
            val stored = files.commit(stage, 3)
            snapshotName = stored.name
            val digest = stored.sha256.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertEquals(1, dao.claim(removalKey, removalRequest))
            assertEquals(1, dao.attachStage(removalKey, removalRequest, stage, "revision", 3))
            assertEquals(1, dao.checkpoint(removalKey, removalRequest, stage, 3))
            assertTrue(dao.publish(removalKey, removalRequest, stage, "revision", stored.name, 3, digest).published)
            assertEquals(removalRequest, dao.removePinWithResult(removalKey, "track", "test").cleanupRequestId)
            val orphanName = files.createStage()
            withContext(Dispatchers.Main) { (context as ElovaireApp).container.start() }
            withTimeout(60_000) {
                while (dao.download(key)?.state != "Failed" || dao.media(removalKey) != null ||
                    context.filesDir.resolve("remote-offline-v1").resolve(orphanName).exists()) delay(100)
            }
            assertTrue(!context.filesDir.resolve("remote-offline-v1").resolve(stored.name).exists())
            assertEquals("SourceRemoved", dao.download(key)?.failureKind)
            assertEquals(request, dao.removePinWithResult(key, "track", "test").cleanupRequestId)
            assertEquals(1, dao.deleteUnpinned(key))
        } finally {
            workManager.cancelUniqueWork(uniqueName).result.get()
            workManager.cancelUniqueWork("offline-removal-$removalKey-$removalRequest").result.get()
            snapshotName?.let { name -> files.deleteLease(name)?.use { files.discardMedia(name) } }
            database.close()
        }
    }

}
