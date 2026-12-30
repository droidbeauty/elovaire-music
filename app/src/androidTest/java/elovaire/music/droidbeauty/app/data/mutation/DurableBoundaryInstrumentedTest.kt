package elovaire.music.droidbeauty.app.data.mutation

import android.net.Uri
import android.os.Process
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.settings.PreferenceStore
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The external runner kills the target at the marker and launches the verify phase separately. */
class DurableBoundaryInstrumentedTest {
    @Test
    fun recoverAfterTermination(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val mode = args.getString("durabilityPhase")
        assumeTrue(mode == "prepare" || mode == "verify")
        val barrier = MediaMutationTransactionPhase.valueOf(checkNotNull(args.getString("durabilityBarrier")))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = context.filesDir.resolve("durability-fixture")
        val databaseName = "durability-fixture.db"
        val marker = directory.resolve("barrier")
        val target = directory.resolve("original.mp3")
        val original = instrumentation.context.assets.open("media-metadata/write-fixture.mp3").use { it.readBytes() }
        val suffix = byteArrayOf(1, 2, 3)
        if (mode == "prepare") {
            check(directory.mkdir())
            check(!context.getDatabasePath(databaseName).exists())
            target.writeBytes(original)
        } else {
            val (phase, pid) = marker.readText().split(' ')
            assertEquals(barrier.name, phase)
            assertNotEquals(Process.myPid(), pid.toInt())
        }
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
            directory.resolve("fixture.preferences_pb")
        }
        val db = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
        val downloads = db.offlineDownloadDao()
        val faults = MediaMutationFaultInjector { phase ->
            if (mode == "prepare" && phase == barrier) {
                val temp = directory.resolve("pending")
                temp.writeText("$phase ${Process.myPid()}")
                check(temp.renameTo(marker))
                CountDownLatch(1).await(60, TimeUnit.SECONDS)
                error("External process termination did not occur")
            }
        }
        val runner = MediaFileMutationRunner(context, directory.name, faults)
        val journal = MediaMutationJournal(
            db.mediaMutationDao(), backendEventSink = NoOpBackendEventSink, recoveryRunner = runner,
        )
        try {
            if (mode == "prepare") {
                val settings = PreferenceStore(context, settingsDataStore = store)
                settings.setPlaybackVolume(0.375f)
                withTimeout(10_000) { store.data.first { it[floatPreferencesKey("playback_volume")] == 0.375f } }
                downloads.enqueue(
                    OfflineMediaEntity("item", "source", "scope", "fixture.mp3", 1),
                    OfflinePinEntity("item", "song", "1"), "request",
                )
                val song = Song(
                    id = 1, title = "Fixture", isExplicit = false, artist = "Test", album = "Test",
                    releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = target.name,
                    albumId = 1, durationMs = 500, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                    uri = Uri.fromFile(target), artUri = null,
                )
                val result = VerifiedMediaFileMutationTransaction(runner, journal, faults).execute(
                    song, MediaMutationOperation(type = MediaMutationType.TagEdit, songId = song.id, uri = song.uri),
                    mutateWorkingCopy = { it.appendBytes(suffix) },
                    verifyWorkingCopy = { assertArrayEquals(original + suffix, it.readBytes()) },
                )
                error("Unexpected transaction completion: $result")
            }
            assertEquals(0.375f, store.data.first()[floatPreferencesKey("playback_volume")])
            assertEquals("request", downloads.pendingDownloads("").single().requestId)
            assertEquals(1, downloads.pinCount("item"))
            assertTrue(journal.recoverIncomplete() is MediaMutationRecoveryResult.Success)
            val committed = barrier == MediaMutationTransactionPhase.CleanupStarted
            assertArrayEquals(if (committed) original + suffix else original, target.readBytes())
            assertEquals(0, db.mediaMutationDao().recoverableLocalMutationCount())
            assertEquals(0, (journal.recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
        } finally {
            journal.close()
            db.close()
            job.cancelAndJoin()
        }
        check(context.deleteDatabase(databaseName))
        check(directory.deleteRecursively())
    }
}
