package elovaire.music.droidbeauty.app

import android.content.Intent
import androidx.activity.ComponentActivity
import elovaire.music.droidbeauty.app.core.AppContainer
import elovaire.music.droidbeauty.app.core.AppShortcutCommand
import elovaire.music.droidbeauty.app.data.playback.EXTRA_OPEN_PLAYER_FROM_NOTIFICATION
import elovaire.music.droidbeauty.app.data.playback.ExternalAudioIntentHandler

internal class MainIntentHandler(
    private val activity: ComponentActivity,
    private val container: AppContainer,
    private val pending: PendingLaunchIntents,
) {

    fun handle(intent: Intent?): Boolean {
        val integrity = (activity.application as ElovaireApp).integrityCoordinator
        val generation = integrity.accessGeneration() ?: return false
        return integrity.ifAllowed(generation) {
            handleAppShortcut(intent)
            handleNotificationIntent(intent)
            handleExternalAudioIntent(intent, generation)
            true
        } ?: false
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER_FROM_NOTIFICATION, false) == true) {
            container.requestOpenNowPlaying()
            intent.removeExtra(EXTRA_OPEN_PLAYER_FROM_NOTIFICATION)
        }
    }

    private fun handleAppShortcut(intent: Intent?) {
        val command = when (intent?.action) {
            ACTION_LAST_PLAYED -> AppShortcutCommand.LastPlayed
            ACTION_ALBUMS -> AppShortcutCommand.Albums
            ACTION_PLAYLISTS -> AppShortcutCommand.Playlists
            ACTION_SEARCH -> AppShortcutCommand.Search
            else -> return
        }
        container.requestAppShortcut(command)
        intent.action = Intent.ACTION_MAIN
    }

    private fun handleExternalAudioIntent(intent: Intent?, generation: Long) {
        if (!ExternalAudioIntentHandler.canHandle(intent)) return
        val uri = intent?.data ?: return
        val request = Intent(Intent.ACTION_VIEW).setDataAndType(uri, intent.type)
        val app = activity.application as ElovaireApp
        val runtime = container
        activity.setIntent(Intent(activity, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
        pending.launchAudio {
            val song = ExternalAudioIntentHandler.buildSong(
                context = app,
                intent = request,
                ioDispatcher = runtime.dispatchers.io,
                resourceTracker = runtime.backendDiagnosticsRuntime.resources,
            ) ?: return@launchAudio
            app.integrityCoordinator.ifAllowed(generation) {
                runtime.startPlayback()
                runtime.externalIntentPlayback(song)
                runtime.requestOpenNowPlaying()
            }
        }
    }

    private companion object {
        const val ACTION_LAST_PLAYED = "elovaire.music.droidbeauty.app.action.LAST_PLAYED"
        const val ACTION_ALBUMS = "elovaire.music.droidbeauty.app.action.ALBUMS"
        const val ACTION_PLAYLISTS = "elovaire.music.droidbeauty.app.action.PLAYLISTS"
        const val ACTION_SEARCH = "elovaire.music.droidbeauty.app.action.SEARCH"
    }
}
