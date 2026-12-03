package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineFileReconcilerInstrumentedTest {
    @Test
    fun waitsForStageCreationAndRegistration(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = File(context.cacheDir, "reconcile-${UUID.randomUUID()}")
        val files = OfflineMediaFileStore(directory)
        try {
            val dao = database.offlineDownloadDao()
            dao.enqueue(OfflineMediaEntity("item", "source", "scope", "song", 1),
                OfflinePinEntity("item", "track", "explicit"), "request")
            assertTrue(dao.claim("item", "request") == 1)
            val created = CompletableDeferred<String>()
            val finishRegistration = CompletableDeferred<Unit>()
            val transfer = launch {
                OfflineItemCoordination.withStorage {
                    val stage = files.createStage()
                    created.complete(stage)
                    finishRegistration.await()
                    assertTrue(dao.attachStage("item", "request", stage, "revision", 1) == 1)
                }
            }
            val stage = created.await()
            val sweep = async(start = CoroutineStart.UNDISPATCHED) { OfflineFileReconciler(dao, directory, files).reconcile() }
            assertFalse(sweep.isCompleted)
            finishRegistration.complete(Unit)
            transfer.join()
            assertTrue(sweep.await())
            assertTrue(File(directory, stage).exists())
        } finally {
            database.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun keepsReferencedAndOpenFilesAndRemovesOrphans(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = File(context.cacheDir, "reconcile-${UUID.randomUUID()}")
        val files = OfflineMediaFileStore(directory)
        try {
            val dao = database.offlineDownloadDao()
            dao.enqueue(OfflineMediaEntity("item", "source", "scope", "song", 1),
                OfflinePinEntity("item", "track", "explicit"), "request")
            assertTrue(dao.claim("item", "request") == 1)
            val protectedStage = files.createStage()
            files.append(protectedStage, 0, 1, ByteArrayInputStream(byteArrayOf(1)))
            assertTrue(dao.attachStage("item", "request", protectedStage, "revision", 1) == 1)
            val protectedMedia = files.commit(protectedStage, 1).name
            val orphanStages = List(65) { files.createStage() }
            val oldStage = files.createStage()
            files.append(oldStage, 0, 1, ByteArrayInputStream(byteArrayOf(2)))
            val oldMedia = files.commit(oldStage, 1).name
            val unrelated = File(directory, "unrelated.txt").apply { writeText("keep") }
            val lease = checkNotNull(files.readLease(oldMedia))
            val reconciler = OfflineFileReconciler(dao, directory, files)
            assertFalse(reconciler.reconcile())
            assertTrue(File(directory, protectedMedia).exists())
            assertTrue(orphanStages.none { File(directory, it).exists() })
            assertTrue(File(directory, oldMedia).exists())
            assertTrue(unrelated.exists())
            lease.close()
            assertTrue(reconciler.reconcile())
            assertFalse(File(directory, oldMedia).exists())
            assertTrue(File(directory, protectedMedia).exists())
        } finally {
            database.close()
            directory.deleteRecursively()
        }
    }
}
