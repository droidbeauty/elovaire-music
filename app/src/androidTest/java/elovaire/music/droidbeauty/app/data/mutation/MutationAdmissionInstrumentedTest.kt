package elovaire.music.droidbeauty.app.data.mutation

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MutationAdmissionInstrumentedTest {
    @Test
    fun largeAlbumWithDuplicatesDoesNotExhaustTheCallStack(): Unit = runBlocking {
        val targets = List(8_192) { Uri.parse("content://fixture/track/$it") }
        MediaMutationRuntime().use { runtime ->
            var commits = 0
            runtime.withTargets(targets + targets.take(20)) {
                assertEquals(targets.size, runtime.activeTargetLockCount())
                commits++
            }
            assertEquals(1, commits)
            assertEquals(0, runtime.activeTargetLockCount())
        }
    }

    @Test
    fun shutdownKeepsAllLocksForAnAdmittedWaiter(): Unit = runBlocking {
        withTimeout(10_000) {
            val runtime = MediaMutationRuntime()
            val targets = listOf(Uri.parse("content://fixture/a"), Uri.parse("content://fixture/b"))
            val resume = CompletableDeferred<Unit>()
            val committed = mutableListOf<Int>()
            launch(start = CoroutineStart.UNDISPATCHED) {
                runtime.withTarget(targets.first()) {
                    resume.await()
                    committed += 1
                }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                runtime.withTargets(targets.reversed()) { committed += 2 }
            }
            val drain = runtime.closeAndDrain()
            assertFalse(drain.isCompleted)
            resume.complete(Unit)
            drain.await()
            assertEquals(listOf(1, 2), committed)
            assertEquals(0, runtime.activeTargetLockCount())
        }
    }

    @Test
    fun cancellationReleasesEarlierTargetsAndCloseRejectsFurtherEdits(): Unit = runBlocking {
        withTimeout(10_000) {
            val first = Uri.parse("content://fixture/a")
            val second = Uri.parse("content://fixture/b")
            val finish = CompletableDeferred<Unit>()
            val runtime = MediaMutationRuntime()
            val active = launch(start = CoroutineStart.UNDISPATCHED) {
                runtime.withTarget(second) { finish.await() }
            }
            val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
                runtime.withTargets(listOf(second, first)) { error("Cancelled edit ran") }
            }
            assertEquals(2, runtime.activeTargetLockCount())
            waiting.cancelAndJoin()
            assertEquals(1, runtime.activeTargetLockCount())
            var independent = false
            runtime.withTarget(first) { independent = true }
            assertTrue(independent)
            val drained = runtime.closeAndDrain()
            runtime.close()
            assertSame(drained, runtime.closeAndDrain())
            assertFalse(drained.isCompleted)
            assertFalse(active.isCompleted)
            val rejection = runCatching { runtime.withTarget(first) { Unit } }.exceptionOrNull()
            assertTrue(rejection is IllegalStateException)
            finish.complete(Unit)
            active.join()
            drained.await()
            assertEquals(0, runtime.activeTargetLockCount())
        }
    }
}
