package elovaire.music.droidbeauty.app.core.security

import kotlinx.coroutines.Dispatchers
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
    @Test
    fun publishesEachDecisionAndAllowsRecovery() = runBlocking {
        var result = SigningIdentityPolicy.Result.Unauthorized
        val coordinator = IntegrityCoordinator({ result }, { KnownToolDetection.Result.NotObserved }, Dispatchers.Unconfined)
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
    fun recheckInvalidatesAnEarlierAccessGeneration() = runBlocking {
        val coordinator = IntegrityCoordinator(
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
    }

    @Test
    fun stalledSignatureCheckTimesOutWithoutApprovingLateResult() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val coordinator = IntegrityCoordinator(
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
        val coordinator = IntegrityCoordinator(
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
        val coordinator = IntegrityCoordinator({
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
        val coordinator = IntegrityCoordinator(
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
        val signatureFailure = IntegrityCoordinator(
            { throw IllegalStateException("unavailable") },
            { KnownToolDetection.Result.NotObserved },
            Dispatchers.Unconfined,
        )
        val toolFailure = IntegrityCoordinator(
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
        val coordinator = IntegrityCoordinator(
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
    fun revokedRuntimeIsReleasedBeforeBlockedDecisionAndBeforeRecovery() = runBlocking {
        var tool = KnownToolDetection.Result.NotObserved
        var cleanupCalls = 0
        var cleanupFails = true
        val coordinator = IntegrityCoordinator(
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
}
