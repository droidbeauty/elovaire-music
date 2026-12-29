package elovaire.music.droidbeauty.app

import android.content.Intent
import android.content.pm.ShortcutManager
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import elovaire.music.droidbeauty.app.core.AppContainer
import elovaire.music.droidbeauty.app.core.AppShortcutCommand
import elovaire.music.droidbeauty.app.core.performance.ElovaireJankMonitor
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.data.settings.appLanguageForDeviceLocale
import elovaire.music.droidbeauty.app.data.settings.startupLanguage
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.screens.IntegrityStartupSurface
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var intentHandler: MainIntentHandler? = null
    private var jankMonitor: ElovaireJankMonitor? = null
    // The store is cleared on access revocation; don't reuse its cancelled scope after recovery.
    private val pendingIntents: PendingLaunchIntents
        get() = ViewModelProvider(this)[PendingLaunchIntents::class.java]
    private var allowedRuntime by mutableStateOf<AllowedRuntime?>(null)
    private var startupLanguage by mutableStateOf<AppLanguage?>(null)
    private var stoppedSinceResume = false

    @Suppress("TooGenericExceptionCaught")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ElovaireApp
        pendingIntents.addInitial(intent)
        // Begin this activity's check before window setup, even when the process is warm.
        lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = app.integrityCoordinator.evaluate()
            if (result == IntegrityDecision.Allowed) {
                if (allowedRuntime == null) attachAllowedRuntime(app)
            } else if (app.integrityCoordinator.decision.value == result) {
                discardBlockedIntents()
            }
        }
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) {
            jankMonitor = try {
                ElovaireJankMonitor.start(window)
            } catch (failure: RuntimeException) {
                (application as ElovaireApp).diagnosticsRuntime.recordWorkerFailure(
                    "jank-monitor-start",
                    failure,
                )
                null
            }
            getSystemService(ShortcutManager::class.java)?.removeDynamicShortcuts(
                listOf(LEAK_CANARY_SHORTCUT_ID),
            )
        }

        setContent {
            val decision by app.integrityCoordinator.decision.collectAsStateWithLifecycle()
            val runtime = allowedRuntime
            val language = startupLanguage ?: appLanguageForDeviceLocale(resources.configuration.locales[0])
            IntegrityStartupSurface(
                decision = if (decision == IntegrityDecision.Allowed && runtime == null) IntegrityDecision.Checking else decision,
                language = language,
            ) {
                if (runtime != null) {
                    val keepScreenAwake by runtime.container.rootSettingsReader.keepScreenAwake.collectAsStateWithLifecycle()
                    val transport by runtime.container.playbackManager.transportState.collectAsStateWithLifecycle()
                    KeepScreenAwake(window, keepScreenAwake, transport.isPlaying)
                    ElovaireAppShell(
                        container = runtime.container,
                        shouldShowColdStartSplash = runtime.splashPending,
                        resetHomeScrollOnColdStart = runtime.resetHomeScroll,
                    )
                    SideEffect { runtime.splashPending = false }
                }
            }
        }
        lifecycleScope.launch { startupLanguage = startupLanguage(app) }
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        val runtime = allowedRuntime
        if (runtime != null && keyCode == KeyEvent.KEYCODE_F && event.hasModifiers(KeyEvent.META_CTRL_ON) &&
            event.action == KeyEvent.ACTION_DOWN && hasWindowFocus()
        ) {
            if (event.repeatCount == 0) runtime.container.requestAppShortcut(AppShortcutCommand.Find)
            return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    // Focused editors and controls get first refusal. Use the same dismissal order
    // and unsaved-change guards as system Back, without closing the root activity.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SPACE && event.hasNoModifiers() &&
            currentFocus?.onCheckIsTextEditor() != true && hasWindowFocus()
        ) {
            val playback = allowedRuntime?.container?.playbackManager
            val queue = playback?.queueState?.value
            if (queue != null && queue.currentIndex in queue.queue.indices) {
                if (event.repeatCount == 0) playback.togglePlayback()
                return true
            }
        }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && event.hasNoModifiers() &&
            onBackPressedDispatcher.hasEnabledCallbacks()
        ) {
            if (event.repeatCount == 0) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val handler = intentHandler
        if (handler?.handle(intent) == true) return
        if ((application as ElovaireApp).integrityCoordinator.decision.value in
            setOf(IntegrityDecision.Checking, IntegrityDecision.Allowed)
        ) {
            pendingIntents.add(intent)
        } else {
            discardBlockedIntents()
        }
    }

    override fun onResume() {
        super.onResume()
        volumeControlStream = AudioManager.STREAM_MUSIC
        jankMonitor?.setTrackingEnabled(true)
        val app = application as ElovaireApp
        val decision = app.integrityCoordinator.decision.value
        val shouldRecheck = stoppedSinceResume || when (decision) {
            IntegrityDecision.DisallowedTool,
            IntegrityDecision.UnauthorizedSignature,
            IntegrityDecision.VerificationUnavailable -> true
            IntegrityDecision.Checking, IntegrityDecision.Allowed -> false
        }
        stoppedSinceResume = false
        // The check may have finished while the main thread was creating the window.
        if (!shouldRecheck && decision == IntegrityDecision.Allowed && allowedRuntime == null) {
            attachAllowedRuntime(app)
        }
        if (shouldRecheck) lifecycleScope.launch {
            val result = app.integrityCoordinator.evaluate()
            if (result == IntegrityDecision.Allowed) {
                attachAllowedRuntime(app)
            } else if (app.integrityCoordinator.decision.value == result) {
                intentHandler = null
                if (allowedRuntime != null) viewModelStore.clear()
                allowedRuntime = null
                discardBlockedIntents()
            }
        }
    }

    override fun onStop() {
        stoppedSinceResume = true
        super.onStop()
    }

    private fun discardBlockedIntents() {
        pendingIntents.clear()
        setIntent(Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
    }

    private fun attachAllowedRuntime(app: ElovaireApp) {
        if (!app.integrityCoordinator.allowsAccess()) return
        intentHandler?.let {
            pendingIntents.drain(it::handle)
            return
        }
        val container = app.integrityCoordinator.ifAllowed { app.container } ?: return
        val handler = MainIntentHandler(this, container, pendingIntents)
        intentHandler = handler
        pendingIntents.drain(handler::handle)
        allowedRuntime = AllowedRuntime(container, container.consumeColdStartHomeReset())
    }

    override fun onPause() {
        jankMonitor?.setTrackingEnabled(false)
        super.onPause()
    }

    override fun onDestroy() {
        intentHandler = null
        jankMonitor?.release()
        jankMonitor = null
        super.onDestroy()
    }

    private companion object {
        const val LEAK_CANARY_SHORTCUT_ID = "com.squareup.leakcanary.dynamic_shortcut"
    }
}

private class AllowedRuntime(val container: AppContainer, val resetHomeScroll: Boolean) {
    var splashPending = resetHomeScroll
}

internal class PendingLaunchIntents : ViewModel() {
    private val intents = ArrayDeque<Intent>()
    private var initialAdded = false
    private var audioRequest: Job? = null

    // Keep an admitted request through Activity replacement, but never past final
    // destruction, revocation or a newer request. The block must not capture an Activity.
    fun launchAudio(load: suspend () -> Unit) {
        audioRequest?.cancel()
        audioRequest = viewModelScope.launch { load() }
    }

    fun addInitial(intent: Intent) {
        if (!initialAdded) {
            initialAdded = true
            intents.addLast(intent)
        }
    }

    fun add(intent: Intent) { intents.addLast(intent) }
    fun drain(handle: (Intent) -> Boolean) {
        while (intents.isNotEmpty()) {
            if (!handle(intents.first())) return
            intents.removeFirst()
        }
    }
    fun clear() {
        audioRequest?.cancel()
        audioRequest = null
        intents.clear()
    }
}
