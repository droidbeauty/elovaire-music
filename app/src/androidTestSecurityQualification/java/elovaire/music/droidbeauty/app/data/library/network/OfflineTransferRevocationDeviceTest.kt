package elovaire.music.droidbeauty.app.data.library.network

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTransferRevocationDeviceTest {
    @Test fun fixtureRevocationCancelsActiveWorkAndAllowsRecovery() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.Allowed, app.integrityCoordinator.ensureEvaluated())
        val started = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val transfer = async {
            runOfflineWorkUntilRevoked(app.integrityCoordinator.decision) {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    cleaned.complete(Unit)
                }
            }
        }
        var fixtureInstalled = false
        try {
            withTimeout(10_000) { started.await() }
            assertTrue(shell("pm install --user 0 /data/local/tmp/elovaire-security-fixture.apk").contains("Success"))
            fixtureInstalled = true
            assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.evaluate())
            assertEquals(ListenableWorker.Result.success(), withTimeout(10_000) { transfer.await() })
            assertTrue(cleaned.isCompleted)
        } finally {
            transfer.cancel()
            if (fixtureInstalled) shell("pm uninstall --user 0 elovaire.music.securityfixture.tool")
        }
        assertEquals(IntegrityDecision.Allowed, app.integrityCoordinator.evaluate())
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }
}
