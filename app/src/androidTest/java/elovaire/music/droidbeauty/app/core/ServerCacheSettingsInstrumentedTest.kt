package elovaire.music.droidbeauty.app.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerCacheSettingsInstrumentedTest {
    @Test
    fun settingsReachTheRealCacheAndClearKeepsOfflineFiles(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        val actions = withContext(Dispatchers.Main) { context.container.settingsActionDependencies.serverSettings }
        val originalEnabled = actions.cacheEnabled.value
        val originalSize = actions.cacheSizeMiB.value
        val offlineDirectory = File(context.filesDir, "remote-offline-v1").apply { mkdirs() }
        val sentinel = File(offlineDirectory, "test-${UUID.randomUUID()}.sentinel").apply { writeText("offline") }
        try {
            actions.setCacheEnabled(!originalEnabled)
            actions.setCacheSizeMiB(256)
            assertEquals(!originalEnabled, actions.cacheEnabled.value)
            assertEquals(256, actions.cacheSizeMiB.value)
            assertTrue(actions.cacheUsageBytes() >= 0L)
            actions.clearCache()
            assertEquals("offline", sentinel.readText())
        } finally {
            actions.setCacheEnabled(originalEnabled)
            actions.setCacheSizeMiB(originalSize)
            sentinel.delete()
        }
    }
}
