package elovaire.music.droidbeauty.app.data.library.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineItemCoordinationTest {
    @Test
    fun sourceSetsUseStableOrderAndDeduplicateCollidingStripes() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async {
            OfflineItemCoordination.withSources(listOf("Aa", "BB", "source")) {
                entered.complete(Unit)
                release.await()
            }
        }
        withTimeout(1_000) { entered.await() }
        var secondEntered = false
        val second = async {
            OfflineItemCoordination.withSources(listOf("source", "BB", "Aa")) { secondEntered = true }
        }
        runCurrent()
        assertFalse(secondEntered)
        release.complete(Unit)
        withTimeout(1_000) { first.await(); second.await() }
        assertTrue(secondEntered)
    }

    @Test
    fun ownershipSetsDoNotDeadlockOnDuplicateOrCollidingKeys() = runTest {
        var completed = false
        withTimeout(1_000) {
            OfflineItemCoordination.withOwnerships(listOf("Aa", "BB", "Aa")) { completed = true }
        }
        assertTrue(completed)
    }
}
