package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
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
class BlockedOfflineWorkersDeviceTest {
    @Test fun fixtureBlocksDownloadAndCollectionWorkersWithoutCreatingRuntime() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.ensureEvaluated())
        val requests = listOf(
            OneTimeWorkRequestBuilder<OfflineDownloadWorker>().setInputData(
                workDataOf("offline_item" to "a".repeat(64), "offline_request" to "fixture-request"),
            ).build(),
            OneTimeWorkRequestBuilder<OfflineCollectionWorker>().setInputData(
                workDataOf("offline_owner_kind" to "album", "offline_owner_id" to "1"),
            ).build(),
        )
        val manager = WorkManager.getInstance(context)
        requests.forEach { request ->
            manager.enqueue(request).result.get(10, TimeUnit.SECONDS)
            val result = withTimeout(30_000) {
                manager.getWorkInfoByIdFlow(request.id).first { it != null && it.state.isFinished }
            }
            assertEquals(WorkInfo.State.SUCCEEDED, result?.state)
        }
        val delegate = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
        assertFalse((delegate.get(app) as Lazy<*>).isInitialized())
    }
}
