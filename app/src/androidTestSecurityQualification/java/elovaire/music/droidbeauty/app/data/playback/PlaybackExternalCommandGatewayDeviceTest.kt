package elovaire.music.droidbeauty.app.data.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackExternalCommandGatewayDeviceTest {
    @Test fun blocksForwardedQueueAndTransportMutationsUntilAllowed() {
        var allowed = false
        val forwarded = mutableListOf<String>()
        val commands = mutableListOf<PlaybackCommand>()
        val delegate = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            forwarded += method.name
            null
        } as Player
        val player = PlaybackExternalCommandGateway(
            delegate, { command, _ -> commands += command }, {}, {}, {}, { allowed },
        )

        player.setMediaItems(emptyList())
        player.prepare()
        player.seekTo(0, 100L)
        player.seekForward()
        player.setRepeatMode(Player.REPEAT_MODE_ONE)
        player.play()
        player.pause()
        assertEquals(emptyList<String>(), forwarded)
        assertEquals(listOf(PlaybackCommand.Pause), commands)

        delegate.setMediaItems(emptyList())
        delegate.prepare()
        delegate.seekTo(0, 100L)
        delegate.seekForward()
        delegate.repeatMode = Player.REPEAT_MODE_ONE
        val expectedMethods = forwarded.toList()
        forwarded.clear()

        allowed = true
        player.setMediaItems(emptyList())
        player.prepare()
        player.seekTo(0, 100L)
        player.seekForward()
        player.setRepeatMode(Player.REPEAT_MODE_ONE)
        player.play()
        assertEquals(expectedMethods, forwarded)
        assertEquals(listOf(PlaybackCommand.Pause, PlaybackCommand.Play), commands)
    }
}
