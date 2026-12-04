package elovaire.music.droidbeauty.app.data.playback

import android.os.Bundle
import android.os.Looper
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import elovaire.music.droidbeauty.app.data.playback.library.MediaLibraryCallbackRouter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class MediaConnectionAdmissionDeviceTest {
    @Test fun allowedDecisionWithoutDelegateWaitsForRuntimeAttachment() {
        onMain { context ->
            val generation: Long? = 1
            lateinit var router: MediaLibraryCallbackRouter
            router = MediaLibraryCallbackRouter(
                accessGeneration = { generation },
                awaitAdmission = {
                    router.setDelegate(acceptingDelegate())
                    Futures.immediateFuture(true)
                },
            )
            val player = inertPlayer()
            val session = MediaLibrarySession.Builder(context, player, router).build()
            try {
                assertTrue(router.onConnectAsync(session, trustedController()).get().isAccepted)
            } finally {
                session.release()
                player.release()
            }
        }
    }

    @Test fun aGenerationChangeRechecksBeforeCompletingConnection() {
        onMain { context ->
            var generation: Long? = 1
            val first = SettableFuture.create<MediaSession.ConnectionResult>()
            val admission = SettableFuture.create<Boolean>()
            val router = MediaLibraryCallbackRouter({ generation }, { admission })
            var calls = 0
            router.setDelegate(object : MediaLibrarySession.Callback {
                override fun onConnectAsync(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): ListenableFuture<MediaSession.ConnectionResult> {
                    calls++
                    return if (calls == 1) first else Futures.immediateFuture(accepted(session, controller))
                }
            })
            val player = inertPlayer()
            val session = MediaLibrarySession.Builder(context, player, router).build()
            try {
                val controller = trustedController()
                val result = router.onConnectAsync(session, controller)
                generation = null
                first.set(accepted(session, controller))
                assertFalse(result.isDone)
                generation = 2
                admission.set(true)
                assertTrue(result.get().isAccepted)
            } finally {
                session.release()
                player.release()
            }
        }
    }

    private fun onMain(block: (android.content.Context) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { block(instrumentation.targetContext) }
    }

    private fun inertPlayer() = object : SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState(): State = State.Builder().build()
    }

    private fun trustedController() = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        "elovaire.security.fixture", Process.myPid(), Process.myUid(), 1, 1, true, Bundle.EMPTY, true,
    )

    private fun acceptingDelegate() = object : MediaLibrarySession.Callback {
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> = Futures.immediateFuture(accepted(session, controller))
    }

    private fun accepted(session: MediaSession, controller: MediaSession.ControllerInfo) =
        MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).build()
}
