package elovaire.music.droidbeauty.app.core.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class IntegrityCoordinatorTest {
    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun closeScope() { testScope.cancel() }

    private fun coordinator(
        verify: () -> SigningIdentityPolicy.Result,
        detectTool: () -> KnownToolDetection.Result,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        revokeRuntime: suspend () -> Unit = {},
        checkTimeoutMillis: Long = 5_000L,
    ) = IntegrityCoordinator(verify, detectTool, dispatcher, revokeRuntime, checkTimeoutMillis, testScope)

    @Test
    fun publishesEachDecisionAndAllowsRecovery() = runBlocking {
        var result = SigningIdentityPolicy.Result.Unauthorized
        val coordinator = coordinator({ result }, { KnownToolDetection.Result.NotObserved }, Dispatchers.Unconfined)
        assertEquals(IntegrityDecision.Checking, coordinator.decision.value)
        assertFalse(coordinator.allowsAccess())
        assertEquals(IntegrityDecision.UnauthorizedSignature, coordinator.evaluate())
        assertFalse(coordinator.allowsAccess())
        result = SigningIdentityPolicy.Result.Inconclusive
        assertEquals(IntegrityDecision.VerificationUnavailable, coordinator.evaluate())
        result = SigningIdentityPolicy.Result.Authorized
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
        assertEquals(IntegrityDecision.Allowed, coordinator.decision.value)
        assertTrue(coordinator.allowsAccess())
    }

    @Test
    fun verificationCannotInvalidateAccessDuringProtectedAdmission() = runBlocking {
        val inAdmission = CountDownLatch(1)
        val releaseAdmission = CountDownLatch(1)
        val verificationAttempted = CountDownLatch(1)
        val secondVerificationStarted = CountDownLatch(1)
        val calls = AtomicInteger()
        val coordinator = coordinator(
            verify = {
                if (calls.incrementAndGet() > 1) secondVerificationStarted.countDown()
                SigningIdentityPolicy.Result.Authorized
            },
            detectTool = { KnownToolDetection.Result.NotObserved },
        )
        coordinator.evaluate()
        val admitted = async(Dispatchers.IO) {
            coordinator.ifAllowed {
                inAdmission.countDown()
                check(releaseAdmission.await(5, TimeUnit.SECONDS))
                "admitted"
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { inAdmission.await(5, TimeUnit.SECONDS) })
            val recheck = async(Dispatchers.IO) {
                verificationAttempted.countDown()
                coordinator.evaluate()
            }
            assertTrue(withContext(Dispatchers.IO) { verificationAttempted.await(5, TimeUnit.SECONDS) })
            assertFalse(withContext(Dispatchers.IO) { secondVerificationStarted.await(200, TimeUnit.MILLISECONDS) })
            releaseAdmission.countDown()
            assertEquals("admitted", admitted.await())
            assertEquals(IntegrityDecision.Allowed, recheck.await())
            assertTrue(secondVerificationStarted.await(5, TimeUnit.SECONDS))
        } finally {
            releaseAdmission.countDown()
        }
    }

    @Test
    fun protectedAdmissionRunsOnlyForAnAllowedDecision() = runBlocking {
        var signature = SigningIdentityPolicy.Result.Authorized
        var admissions = 0
        val coordinator = coordinator(
            { signature }, { KnownToolDetection.Result.NotObserved }, Dispatchers.Unconfined,
        )
        assertEquals(null, coordinator.ifAllowed { ++admissions })
        coordinator.evaluate()
        assertEquals(1, coordinator.ifAllowed { ++admissions })
        signature = SigningIdentityPolicy.Result.Unauthorized
        coordinator.evaluate()
        assertEquals(null, coordinator.ifAllowed { ++admissions })
        assertEquals(1, admissions)
    }

    @Test
    fun recheckInvalidatesAnEarlierAccessGeneration() = runBlocking {
        val coordinator = coordinator(
            { SigningIdentityPolicy.Result.Authorized },
            { KnownToolDetection.Result.NotObserved },
            Dispatchers.Unconfined,
        )
        assertEquals(null, coordinator.accessGeneration())
        coordinator.evaluate()
        val before = coordinator.accessGeneration()
        assertTrue(before != null)
        coordinator.evaluate()
        assertTrue(coordinator.accessGeneration() != before)
        var staleActionRan = false
        assertEquals(null, coordinator.ifAllowed(requireNotNull(before)) { staleActionRan = true; true })
        assertFalse(staleActionRan)
    }

    @Test
    fun stalledSignatureCheckTimesOutWithoutApprovingLateResult() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val coordinator = coordinator(
            verify = {
                calls.incrementAndGet()
                entered.countDown()
                release.await()
                SigningIdentityPolicy.Result.Authorized
            },
            detectTool = { KnownToolDetection.Result.NotObserved },
            checkTimeoutMillis = 50,
        )
        try {
            assertEquals(IntegrityDecision.VerificationUnavailable, coordinator.evaluate())
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            assertEquals(IntegrityDecision.VerificationUnavailable, coordinator.evaluate())
            assertEquals(1, calls.get())
        } finally {
            release.countDown()
        }
        assertFalse(coordinator.allowsAccess())
    }

    @Test
    fun stalledOptionalToolCheckDoesNotAccuseOrLockOutAnAuthorizedInstallation() = runBlocking {
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val coordinator = coordinator(
            verify = { SigningIdentityPolicy.Result.Authorized },
            detectTool = {
                calls.incrementAndGet()
                release.await()
                KnownToolDetection.Result.Detected
            },
            checkTimeoutMillis = 50,
        )
        try {
            assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
            assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
            assertEquals(1, calls.get())
        } finally {
            release.countDown()
        }
        assertTrue(coordinator.allowsAccess())
    }

    @Test
    fun concurrentCallersShareTheSameCheck() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val coordinator = coordinator({
            calls.incrementAndGet()
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            SigningIdentityPolicy.Result.Authorized
        }, { KnownToolDetection.Result.NotObserved })
        val first = async { coordinator.evaluate() }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
            val second = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { coordinator.evaluate() }
            release.countDown()
            assertEquals(IntegrityDecision.Allowed, first.await())
            assertEquals(IntegrityDecision.Allowed, second.await())
            assertEquals(1, calls.get())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun onlyAConfirmedToolBlocksAnAuthorizedInstallation() = runBlocking {
        var tool = KnownToolDetection.Result.Detected
        val coordinator = coordinator(
            { SigningIdentityPolicy.Result.Authorized },
            { tool },
            Dispatchers.Unconfined,
        )
        assertEquals(IntegrityDecision.DisallowedTool, coordinator.evaluate())
        tool = KnownToolDetection.Result.Inconclusive
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
        tool = KnownToolDetection.Result.NotObserved
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
    }

    @Test
    fun exceptionsInMandatoryAndOptionalChecksHaveDifferentOutcomes() = runBlocking {
        val signatureFailure = coordinator(
            { throw IllegalStateException("unavailable") },
            { KnownToolDetection.Result.NotObserved },
            Dispatchers.Unconfined,
        )
        val toolFailure = coordinator(
            { SigningIdentityPolicy.Result.Authorized },
            { throw IllegalStateException("unavailable") },
            Dispatchers.Unconfined,
        )
        assertEquals(IntegrityDecision.VerificationUnavailable, signatureFailure.evaluate())
        assertEquals(IntegrityDecision.Allowed, toolFailure.evaluate())
    }

    @Test
    fun repeatedAdmissionReusesTheDecisionUntilExplicitRecheck() = runBlocking {
        var calls = 0
        val coordinator = coordinator(
            { calls++; SigningIdentityPolicy.Result.Authorized },
            { KnownToolDetection.Result.NotObserved },
            Dispatchers.Unconfined,
        )
        assertEquals(IntegrityDecision.Allowed, coordinator.ensureEvaluated())
        assertEquals(IntegrityDecision.Allowed, coordinator.ensureEvaluated())
        assertEquals(1, calls)
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
        assertEquals(2, calls)
    }

    @Test
    fun failedRuntimeCleanupPreventsRecoveryUntilItSucceeds() = runBlocking {
        var tool = KnownToolDetection.Result.NotObserved
        var cleanupCalls = 0
        var cleanupFails = true
        val coordinator = coordinator(
            { SigningIdentityPolicy.Result.Authorized },
            { tool },
            Dispatchers.Unconfined,
            revokeRuntime = {
                cleanupCalls++
                if (cleanupFails) error("shutdown incomplete")
            },
        )
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
        tool = KnownToolDetection.Result.Detected
        assertEquals(IntegrityDecision.VerificationUnavailable, coordinator.evaluate())
        assertFalse(coordinator.allowsAccess())
        tool = KnownToolDetection.Result.NotObserved
        cleanupFails = false
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
        assertEquals(2, cleanupCalls)
    }

    @Test
    fun confirmedBlockIsPublishedBeforeCleanupFinishesAndRecoveryWaits() = runBlocking {
        val cleanupStarted = CompletableDeferred<Unit>()
        val finishCleanup = CompletableDeferred<Unit>()
        val toolDetected = java.util.concurrent.atomic.AtomicBoolean(false)
        val coordinator = coordinator(
            { SigningIdentityPolicy.Result.Authorized },
            { if (toolDetected.get()) KnownToolDetection.Result.Detected else KnownToolDetection.Result.NotObserved },
            revokeRuntime = {
                cleanupStarted.complete(Unit)
                finishCleanup.await()
            },
        )
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
        toolDetected.set(true)
        val blocking = async { coordinator.evaluate() }
        cleanupStarted.await()
        assertEquals(IntegrityDecision.DisallowedTool, coordinator.decision.value)
        assertFalse(coordinator.allowsAccess())
        toolDetected.set(false)
        val recovery = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { coordinator.evaluate() }
        finishCleanup.complete(Unit)
        assertEquals(IntegrityDecision.DisallowedTool, blocking.await())
        assertEquals(IntegrityDecision.DisallowedTool, recovery.await())
        assertEquals(IntegrityDecision.Allowed, coordinator.evaluate())
    }
}
