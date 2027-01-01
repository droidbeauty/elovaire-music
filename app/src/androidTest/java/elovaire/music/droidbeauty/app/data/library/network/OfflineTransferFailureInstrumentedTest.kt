package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTransferFailureInstrumentedTest {
    @Test fun fullStorageIsRecoverableDuringFileAndDatabaseWrites() {
        val error = android.system.ErrnoException("write", android.system.OsConstants.ENOSPC)
        for (cause in listOf(error, IOException(error), android.database.sqlite.SQLiteFullException())) {
            assertEquals("WaitingForStorage", classifyOfflineTransferFailure(cause).state.name)
        }
    }

    @Test fun ordinaryFailureRemainsPrimaryWhenRecordingFails() {
        val original = IOException("transfer failed")
        val cleanup = IOException("recording failed")
        var classification: Pair<String, String>? = null
        val actual = assertThrows(IOException::class.java) {
            runBlocking { exerciseFailure(original, cleanup) { state, kind -> classification = state to kind } }
        }
        assertSame(original, actual)
        assertEquals(listOf(cleanup), actual.suppressed.toList())
        assertEquals("Failed" to "Unknown", classification)
    }

    @Test fun fatalFailureRemainsPrimaryWhenRecordingFails() {
        val original = AssertionError("fatal transfer failure")
        val cleanup = IOException("recording failed")
        var classification: Pair<String, String>? = null
        val actual = assertThrows(AssertionError::class.java) {
            runBlocking { exerciseFailure(original, cleanup) { state, kind -> classification = state to kind } }
        }
        assertSame(original, actual)
        assertEquals(listOf(cleanup), actual.suppressed.toList())
        assertEquals("Failed" to "Unknown", classification)
    }

    @Test fun cancellationRemainsPrimaryWhenDeferralFails() {
        val original = CancellationException("cancelled transfer")
        val cleanup = IOException("deferral failed")
        var classification: Pair<String, String>? = null
        val actual = assertThrows(CancellationException::class.java) {
            runBlocking { exerciseFailure(original, cleanup) { state, kind -> classification = state to kind } }
        }
        assertSame(original, actual)
        assertEquals(listOf(cleanup), actual.suppressed.toList())
        assertEquals("deferred" to "", classification)
    }

    @Test fun fatalRecordingFailureIsSuppressedOntoTheTransferFailure() {
        val original = IOException("transfer failed")
        val cleanup = AssertionError("fatal recording failure")
        val actual = assertThrows(IOException::class.java) {
            runBlocking { exerciseFailure(original, cleanup) { _, _ -> } }
        }
        assertSame(original, actual)
        assertEquals(listOf(cleanup), actual.suppressed.toList())
    }

    private suspend fun exerciseFailure(
        original: Throwable,
        cleanup: Throwable,
        record: (String, String) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val registry = NetworkFileSystemRegistry(NetworkLibrarySourceStore(context), NetworkCredentialStore(context), emptyMap())
        val dao = object : OfflineDownloadDao by database.offlineDownloadDao() {
            override suspend fun recoverAbandoned(itemKey: String, requestId: String): Int = 0
            override suspend fun claim(itemKey: String, requestId: String): Int = 1
            override suspend fun media(itemKey: String): OfflineMediaEntity? = throw original
            override suspend fun defer(itemKey: String, requestId: String): Int {
                record("deferred", "")
                throw cleanup
            }
            override suspend fun recordFailure(itemKey: String, requestId: String, state: String, failureKind: String): Int {
                record(state, failureKind)
                throw cleanup
            }
        }
        try {
            OfflineTransferEngine(dao, OfflineMediaFileStore(context.cacheDir.resolve("offline-failure-test")), registry, 0)
                .transfer("item", "request")
        } finally {
            registry.release()
            database.close()
        }
    }
}
