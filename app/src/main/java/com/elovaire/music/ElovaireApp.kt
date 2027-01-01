package elovaire.music.droidbeauty.app

import elovaire.music.droidbeauty.app.core.runBestEffort
import android.app.Application
import android.util.Log
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import androidx.work.Configuration
import elovaire.music.droidbeauty.app.core.AppContainer
import elovaire.music.droidbeauty.app.core.AppRuntimeScope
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
import elovaire.music.droidbeauty.app.widget.updateWidgetProviders
import elovaire.music.droidbeauty.app.data.playback.clearPendingMediaButtonResumption
import elovaire.music.droidbeauty.app.data.playback.PlaybackSessionOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest

class ElovaireApp : Application(), Configuration.Provider {
    @Volatile internal var diagnosticsRuntime = BackendDiagnosticsRuntime()
        private set
    private val integrityRuntimeScope = AppRuntimeScope(diagnosticsRuntime)
    internal val integrityScope = integrityRuntimeScope.scope
    internal val integrityCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        IntegrityCoordinator(
            InstalledSigningIdentity(this)::evaluate,
            KnownToolDetection(packageManager)::evaluate,
            revokeRuntime = ::releaseContainerForIntegrity,
            scope = integrityScope,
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

    private var pendingPlaybackSession: Pair<PlaybackSessionOwner, Player>? = null

    @OptIn(UnstableApi::class)
    internal fun inertPlaybackSession(): PlaybackSessionOwner {
        check(Looper.myLooper() == Looper.getMainLooper())
        pendingPlaybackSession?.let { return it.first }
        val player = object : SimpleBasePlayer(Looper.getMainLooper()) {
            override fun getState(): State = State.Builder().build()
        }
        val owner = PlaybackSessionOwner(this, player, diagnosticsRuntime.resources, ::awaitPlaybackAdmission)
        pendingPlaybackSession = owner to player
        return owner
    }

    internal fun claimPendingPlaybackSession(player: Player): PlaybackSessionOwner? {
        check(Looper.myLooper() == Looper.getMainLooper())
        val (owner, inertPlayer) = pendingPlaybackSession ?: return null
        owner.setPlayer(player)
        pendingPlaybackSession = null
        inertPlayer.release()
        return owner
    }

    internal fun discardPendingPlaybackSession() {
        check(Looper.myLooper() == Looper.getMainLooper())
        val (owner, player) = pendingPlaybackSession ?: return
        pendingPlaybackSession = null
        try { owner.release() } finally { player.release() }
    }

    internal fun awaitPlaybackAdmission(): ListenableFuture<Boolean> {
        val result = SettableFuture.create<Boolean>()
        val job = integrityScope.launch(Dispatchers.Main.immediate) {
            try {
                val allowed = integrityCoordinator.ensureEvaluated() == IntegrityDecision.Allowed &&
                    integrityCoordinator.ifAllowed { container.also { it.startPlayback() } } != null
                result.set(allowed)
            } catch (cancelled: CancellationException) {
                result.cancel(false)
                throw cancelled
            } catch (_: RuntimeException) {
                result.set(false)
            }
        }
        result.addListener({ if (result.isCancelled) job.cancel() }, MoreExecutors.directExecutor())
        return result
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
                    withContext(Dispatchers.Main.immediate) { discardPendingPlaybackSession() }
                    updateWidgetProviders(
                        WidgetProviderRegistry.productionProviders(this@ElovaireApp),
                        diagnosticsRuntime,
                        "integrity-widget-clear",
                    )
                }
            }
        }
    }

    override fun onTerminate() {
        integrityRuntimeScope.close()
        discardPendingPlaybackSession()
        existingContainer()?.let { runBestEffort { it.release() } }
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
