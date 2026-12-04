package elovaire.music.droidbeauty.app.data.library.network

import androidx.work.ListenableWorker
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class OfflineWorkerFailurePolicyTest {
    @Test
    fun confirmedRevocationCancelsAnActiveTransferAndWaitsForCleanup() = runBlocking {
        val decisions = MutableStateFlow<IntegrityDecision>(IntegrityDecision.Allowed)
        val started = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val result = async {
            runOfflineWorkUntilRevoked(decisions) {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    cleaned.complete(Unit)
                }
            }
        }
        started.await()
        decisions.value = IntegrityDecision.DisallowedTool
        assertEquals(ListenableWorker.Result.success(), result.await())
        assertEquals(true, cleaned.isCompleted)
    }

    @Test
    fun aTransientCheckDoesNotCancelAnActiveTransfer() = runBlocking {
        val decisions = MutableStateFlow<IntegrityDecision>(IntegrityDecision.Allowed)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val expected = ListenableWorker.Result.retry()
        val result = async {
            runOfflineWorkUntilRevoked(decisions) {
                started.complete(Unit)
                finish.await()
                expected
            }
        }
        started.await()
        decisions.value = IntegrityDecision.Checking
        finish.complete(Unit)
        assertSame(expected, result.await())
    }

    @Test
    fun externalCancellationStillWaitsForTransferCleanup() = runBlocking {
        val decisions = MutableStateFlow<IntegrityDecision>(IntegrityDecision.Allowed)
        val started = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val result = async {
            runOfflineWorkUntilRevoked(decisions) {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    cleaned.complete(Unit)
                }
            }
        }
        started.await()
        result.cancelAndJoin()
        assertEquals(true, cleaned.isCompleted)
        assertEquals(true, result.isCancelled)
    }

    @Test
    fun transientAdmissionRaceRetriesButConfirmedBlockDoesNotReschedule() {
        assertEquals(ListenableWorker.Result.retry(), offlineWorkWhenNotAdmitted(IntegrityDecision.Checking))
        assertEquals(ListenableWorker.Result.retry(), offlineWorkWhenNotAdmitted(IntegrityDecision.Allowed))
        assertEquals(ListenableWorker.Result.success(), offlineWorkWhenNotAdmitted(IntegrityDecision.DisallowedTool))
        assertEquals(ListenableWorker.Result.success(), offlineWorkWhenNotAdmitted(IntegrityDecision.UnauthorizedSignature))
        assertEquals(ListenableWorker.Result.success(), offlineWorkWhenNotAdmitted(IntegrityDecision.VerificationUnavailable))
    }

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
