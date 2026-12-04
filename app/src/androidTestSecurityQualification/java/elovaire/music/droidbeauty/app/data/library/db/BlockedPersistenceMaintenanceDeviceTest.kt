package elovaire.music.droidbeauty.app.data.library.db

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockedPersistenceMaintenanceDeviceTest {
    @Test fun blockedWorkerFinishesCriticalRecoveryWithoutRunningOptionalHealthCheck() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.UnauthorizedSignature, app.integrityCoordinator.ensureEvaluated())
        val preferences = context.getSharedPreferences("persistence-maintenance", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val work = OneTimeWorkRequestBuilder<PersistenceMaintenanceWorker>().build()
        val manager = WorkManager.getInstance(context)
        manager.enqueue(work).result.get(10, TimeUnit.SECONDS)
        val result = withTimeout(30_000) {
            manager.getWorkInfoByIdFlow(work.id).first { it != null && it.state.isFinished }
        }
        assertEquals(WorkInfo.State.SUCCEEDED, result?.state)
        assertFalse(preferences.contains("last-successful-health-check-ms"))
    }
}
