package elovaire.music.droidbeauty.app.core.security

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface IntegrityDecision {
    data object Checking : IntegrityDecision
    data object Allowed : IntegrityDecision
    data object UnauthorizedSignature : IntegrityDecision
    data object DisallowedTool : IntegrityDecision
    data object VerificationUnavailable : IntegrityDecision
}

/** Shares an in-flight check between entry points and publishes a single decision. */
internal class IntegrityCoordinator(
    private val verify: () -> SigningIdentityPolicy.Result,
    private val detectTool: () -> KnownToolDetection.Result,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val revokeRuntime: suspend () -> Unit = {},
    private val checkTimeoutMillis: Long = 5_000L,
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    private val signatureCheckRunning = AtomicBoolean(false)
    private val toolCheckRunning = AtomicBoolean(false)
    private var inFlight: Deferred<IntegrityDecision>? = null
    private var generation = 0L
    private var cleanupRequired = false
    private val mutableDecision = MutableStateFlow<IntegrityDecision>(IntegrityDecision.Checking)
    val decision: StateFlow<IntegrityDecision> = mutableDecision.asStateFlow()

    fun allowsAccess(): Boolean = decision.value == IntegrityDecision.Allowed

    /** A token is valid only for the current uninterrupted allowed decision. */
    fun accessGeneration(): Long? = synchronized(lock) {
        generation.takeIf { mutableDecision.value == IntegrityDecision.Allowed }
    }

    /** Linearizes admission with the start of a new verification. */
    fun <T : Any> ifAllowed(expectedGeneration: Long? = null, block: () -> T): T? = synchronized(lock) {
        if (mutableDecision.value == IntegrityDecision.Allowed &&
            (expectedGeneration == null || generation == expectedGeneration)
        ) block() else null
    }

    suspend fun ensureEvaluated(): IntegrityDecision {
        val current = decision.value
        return if (current == IntegrityDecision.Checking) evaluate() else current
    }

    suspend fun evaluate(): IntegrityDecision {
        val check = synchronized(lock) {
            val wasAllowed = mutableDecision.value == IntegrityDecision.Allowed
            inFlight?.takeUnless { it.isCompleted } ?: scope.async(dispatcher, start = CoroutineStart.LAZY) {
                var decision = try {
                    when (boundedCheck(signatureCheckRunning, SigningIdentityPolicy.Result.Inconclusive, verify)) {
                        SigningIdentityPolicy.Result.Authorized -> when (
                            boundedCheck(toolCheckRunning, KnownToolDetection.Result.Inconclusive, ::detectToolSafely)
                        ) {
                            KnownToolDetection.Result.Detected -> IntegrityDecision.DisallowedTool
                            KnownToolDetection.Result.NotObserved,
                            KnownToolDetection.Result.Inconclusive -> IntegrityDecision.Allowed
                        }
                        SigningIdentityPolicy.Result.Unauthorized -> IntegrityDecision.UnauthorizedSignature
                        SigningIdentityPolicy.Result.Inconclusive -> IntegrityDecision.VerificationUnavailable
                    }
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: RuntimeException) {
                    IntegrityDecision.VerificationUnavailable
                }
                if (wasAllowed && decision != IntegrityDecision.Allowed) cleanupRequired = true
                if (cleanupRequired) {
                    // Deny and notify active consumers immediately; recovery is not admitted
                    // until this single-flight evaluation has finished releasing the runtime.
                    if (decision != IntegrityDecision.Allowed) mutableDecision.value = decision
                    try {
                        revokeRuntime()
                        cleanupRequired = false
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (_: Exception) {
                        decision = IntegrityDecision.VerificationUnavailable
                    }
                }
                mutableDecision.value = decision
                decision
            }.also {
                generation += 1
                mutableDecision.value = IntegrityDecision.Checking
                inFlight = it
            }
        }
        check.start()
        return check.await()
    }

    /** At most one potentially stuck platform call per check; late results are never published. */
    private suspend fun <T : Any> boundedCheck(
        running: AtomicBoolean,
        unavailable: T,
        check: () -> T,
    ): T {
        if (!running.compareAndSet(false, true)) return unavailable
        val result = scope.async(Dispatchers.IO) {
            try {
                check()
            } finally {
                running.set(false)
            }
        }
        return withTimeoutOrNull(checkTimeoutMillis) { result.await() } ?: unavailable
    }

    private fun detectToolSafely(): KnownToolDetection.Result = try {
        detectTool()
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: RuntimeException) {
        KnownToolDetection.Result.Inconclusive
    }
}
