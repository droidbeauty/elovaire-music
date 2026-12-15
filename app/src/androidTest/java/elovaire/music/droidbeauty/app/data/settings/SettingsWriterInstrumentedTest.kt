package elovaire.music.droidbeauty.app.data.settings

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsWriterInstrumentedTest {
    @Test
    fun cancelledStoreOperationDoesNotStrandIndependentAcceptedWrites(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val failure = CancellationException("Test store cancelled its update")
        val sequencer = SettingsWriteSequencer(this, Dispatchers.IO, { _, write -> write() })
        var written = false
        withTimeout(10_000) {
            sequencer.enqueue("first") {
                entered.complete(Unit)
                resume.await()
                throw failure
            }
            entered.await()
            assertEquals(SettingsWriteAdmission.Accepted, sequencer.enqueue("second") { written = true })
            val drain = sequencer.close()
            resume.complete(Unit)
            val result = drain.await()
            assertTrue("Independent write was lost after $result", written)
            assertSame(failure, (result as SettingsDrainResult.Failed).cause)
        }
    }
}
