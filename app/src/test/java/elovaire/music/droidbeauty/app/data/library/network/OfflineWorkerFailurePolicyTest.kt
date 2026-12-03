package elovaire.music.droidbeauty.app.data.library.network

import androidx.work.ListenableWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class OfflineWorkerFailurePolicyTest {
    @Test
    fun successReturnsUnchangedAndStillCleansUp() = runBlocking {
        val events = mutableListOf<String>()
        val expected = ListenableWorker.Result.success()
        val result = runOfflineWorker(
            onFailure = { events += "failure"; ListenableWorker.Result.retry() },
            cleanup = { events += "cleanup" },
        ) { expected }
        assertSame(expected, result)
        assertEquals(listOf("cleanup"), events)
    }

    @Test
    fun reportsFailureBeforeCleanupAndReturnsTheChosenResult() = runBlocking {
        val events = mutableListOf<String>()
        val failure = IllegalStateException("failure")
        val result = runOfflineWorker(
            onFailure = { assertSame(failure, it); events += "failure"; ListenableWorker.Result.retry() },
            cleanup = { events += "cleanup" },
        ) { throw failure }
        assertEquals(ListenableWorker.Result.retry(), result)
        assertEquals(listOf("failure", "cleanup"), events)
    }

    @Test
    fun cancellationPropagatesWithoutBeingReportedAndStillCleansUp() {
        val events = mutableListOf<String>()
        val cancelled = CancellationException("cancelled")
        val thrown = assertThrows(CancellationException::class.java) {
            runBlocking {
                runOfflineWorker(
                    onFailure = { events += "failure"; ListenableWorker.Result.retry() },
                    cleanup = { events += "cleanup" },
                ) { throw cancelled }
            }
        }
        assertSame(cancelled, thrown)
        assertEquals(listOf("cleanup"), events)
    }

    @Test
    fun cleanupFailurePropagatesAfterAWorkerFailureIsReported() {
        val cleanupFailure = IllegalStateException("cleanup")
        val events = mutableListOf<String>()
        val thrown = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                runOfflineWorker(
                    onFailure = { events += "failure"; ListenableWorker.Result.retry() },
                    cleanup = { events += "cleanup"; throw cleanupFailure },
                ) { throw IllegalArgumentException("work") }
            }
        }
        assertSame(cleanupFailure, thrown)
        assertEquals(listOf("failure", "cleanup"), events)
    }
}
