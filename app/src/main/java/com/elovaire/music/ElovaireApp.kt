package elovaire.music.droidbeauty.app

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import elovaire.music.droidbeauty.app.core.AppContainer
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticsRuntime
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.core.PlatformCompatibilityGuard
import elovaire.music.droidbeauty.app.core.memoryPressureForTrimLevel
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.core.security.InstalledSigningIdentity
import elovaire.music.droidbeauty.app.core.security.IntegrityCoordinator
import elovaire.music.droidbeauty.app.core.security.KnownToolDetection
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.widget.WidgetProviderRegistry
import elovaire.music.droidbeauty.app.data.playback.clearPendingMediaButtonResumption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest

class ElovaireApp : Application(), Configuration.Provider {
    @Volatile internal var diagnosticsRuntime = BackendDiagnosticsRuntime()
        private set
    internal val integrityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val integrityCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        IntegrityCoordinator(
            InstalledSigningIdentity(this)::evaluate,
            KnownToolDetection(packageManager)::evaluate,
            revokeRuntime = ::releaseContainerForIntegrity,
        )
    }
    private val containerLock = Any()
    private fun newContainerDelegate() = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ElovaireTrace.section("app_container_create") {
            AppContainer(this, diagnosticsRuntime)
        }
    }
    @Volatile private var containerDelegate = newContainerDelegate()
    val container: AppContainer get() = synchronized(containerLock) { containerDelegate.value }
    internal fun existingContainer(): AppContainer? = synchronized(containerLock) {
        containerDelegate.takeIf { it.isInitialized() }?.value
    }

    private suspend fun releaseContainerForIntegrity() {
        clearPendingMediaButtonResumption()
        val oldDelegate = synchronized(containerLock) { containerDelegate }
        if (!oldDelegate.isInitialized()) return
        val result = withContext(Dispatchers.Main.immediate) { oldDelegate.value.release().await() }
        check(result.failures.isEmpty()) { "Application shutdown could not complete" }
        synchronized(containerLock) {
            if (containerDelegate === oldDelegate) {
                diagnosticsRuntime = BackendDiagnosticsRuntime()
                containerDelegate = newContainerDelegate()
            }
        }
    }

    internal fun onWidgetProvidersChanged() {
        if (integrityCoordinator.allowsAccess()) existingContainer()?.onWidgetProvidersChanged()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.INFO else Log.ERROR)
            .build()

    override fun onCreate() {
        super.onCreate()
        PlatformCompatibilityGuard.install()
        integrityScope.launch { integrityCoordinator.ensureEvaluated() }
        integrityScope.launch {
            integrityCoordinator.decision.collectLatest { decision ->
                if (decision != IntegrityDecision.Checking && decision != IntegrityDecision.Allowed) {
                    WidgetProviderRegistry.productionProviders(this@ElovaireApp).forEach { provider ->
                        try {
                            provider.updateAll()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            diagnosticsRuntime.recordWorkerFailure("integrity-widget-clear", failure)
                        }
                    }
                }
            }
        }
    }

    override fun onTerminate() {
        integrityScope.cancel()
        existingContainer()?.let { runCatching { it.release() } }
        super.onTerminate()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        existingContainer()?.onMemoryPressure(memoryPressureForTrimLevel(level))
    }

    override fun onLowMemory() {
        super.onLowMemory()
        existingContainer()?.onMemoryPressure(MemoryPressure.Critical)
    }
}
