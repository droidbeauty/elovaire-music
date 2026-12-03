package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.core.ServerSettingsActions
import elovaire.music.droidbeauty.app.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerSettingsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun clearingKeepsItsStateUntilFinishedAndRefreshesUsage() = runTest(mainDispatcherRule.scheduler) {
        val actions = FakeActions()
        val model = ServerSettingsViewModel(actions)
        runCurrent()
        assertEquals(42L, model.cacheState.value.usageBytes)
        model.clear()
        runCurrent()
        assertTrue(model.cacheState.value.clearing)
        model.refresh()
        model.clear()
        assertEquals(1, actions.clearCalls)
        actions.clearFinished.complete(Unit)
        runCurrent()
        assertFalse(model.cacheState.value.clearing)
        assertEquals(0L, model.cacheState.value.usageBytes)
    }

    @Test
    fun failureCanBeRetried() = runTest(mainDispatcherRule.scheduler) {
        val actions = FakeActions().apply { failUsage = true }
        val model = ServerSettingsViewModel(actions)
        runCurrent()
        assertTrue(model.cacheState.value.failed)
        actions.failUsage = false
        model.refresh()
        runCurrent()
        assertEquals(42L, model.cacheState.value.usageBytes)
        assertFalse(model.cacheState.value.failed)
    }

    private class FakeActions : ServerSettingsActions {
        override val cacheEnabled = MutableStateFlow(true)
        override val cacheSizeMiB = MutableStateFlow(512)
        val clearFinished = CompletableDeferred<Unit>()
        var clearCalls = 0
        var failUsage = false
        override fun setCacheEnabled(enabled: Boolean) { cacheEnabled.value = enabled }
        override fun setCacheSizeMiB(sizeMiB: Int) { cacheSizeMiB.value = sizeMiB }
        override suspend fun cacheUsageBytes(): Long {
            if (failUsage) throw java.io.IOException("test failure")
            return if (clearFinished.isCompleted) 0 else 42
        }
        override suspend fun clearCache() { clearCalls++; clearFinished.await() }
    }
}
