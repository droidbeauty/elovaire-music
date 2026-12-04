package elovaire.music.droidbeauty.app.data.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.playback.library.MediaLibraryCallbackRouter
import java.util.concurrent.atomic.AtomicBoolean
import com.google.common.util.concurrent.ListenableFuture

@OptIn(UnstableApi::class)
internal class PlaybackSessionOwner(
    context: Context,
    initialPlayer: Player,
    private val resourceTracker: BackendResourceTracker = BackendResourceRegistry,
    awaitAdmission: (() -> ListenableFuture<Boolean>)? = null,
) {
    private val callbackRouter = MediaLibraryCallbackRouter(
        accessGeneration = {
            (context.applicationContext as? elovaire.music.droidbeauty.app.ElovaireApp)
                ?.integrityCoordinator?.accessGeneration()
        },
        awaitAdmission = awaitAdmission,
    )
    private val session = MediaLibrarySession.Builder(context, initialPlayer, callbackRouter)
        .setId("elovaire_playback")
        .setSessionActivity(
            PendingIntent.getActivity(
                context,
                3101,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_PLAYER_FROM_NOTIFICATION, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()
    private val sessionResource = resourceTracker.acquire(BackendResourceKind.ActiveMediaSession)
    private val released = AtomicBoolean(false)

    val mediaLibrarySession: MediaLibrarySession
        get() = session

    val mediaSessionToken
        get() = session.token

    val platformMediaSessionToken
        get() = session.platformToken

    fun setMediaLibrarySessionCallback(callback: MediaLibrarySession.Callback) {
        callbackRouter.setDelegate(callback)
    }

    fun setPlayer(player: Player) {
        session.setPlayer(player)
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        try {
            session.release()
        } finally {
            sessionResource.close()
        }
    }
}
