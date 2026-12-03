package elovaire.music.droidbeauty.app.core.security

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private var inFlight: Deferred<IntegrityDecision>? = null
    private var cleanupRequired = false
    private val mutableDecision = MutableStateFlow<IntegrityDecision>(IntegrityDecision.Checking)
    val decision: StateFlow<IntegrityDecision> = mutableDecision.asStateFlow()

    fun allowsAccess(): Boolean = decision.value == IntegrityDecision.Allowed

    suspend fun ensureEvaluated(): IntegrityDecision {
        val current = decision.value
        return if (current == IntegrityDecision.Checking) evaluate() else current
    }

    suspend fun evaluate(): IntegrityDecision {
        val check = synchronized(lock) {
            val wasAllowed = mutableDecision.value == IntegrityDecision.Allowed
            inFlight?.takeUnless { it.isCompleted } ?: scope.async(start = CoroutineStart.LAZY) {
                var decision = try {
                    when (verify()) {
                        SigningIdentityPolicy.Result.Authorized -> when (detectToolSafely()) {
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
                mutableDecision.value = IntegrityDecision.Checking
                inFlight = it
            }
        }
        check.start()
        return check.await()
    }

    private fun detectToolSafely(): KnownToolDetection.Result = try {
        detectTool()
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: RuntimeException) {
        KnownToolDetection.Result.Inconclusive
    }
}
