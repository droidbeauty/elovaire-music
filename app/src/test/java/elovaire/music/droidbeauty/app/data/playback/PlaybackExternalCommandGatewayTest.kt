package elovaire.music.droidbeauty.app.data.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

@OptIn(UnstableApi::class)
class PlaybackExternalCommandGatewayTest {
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

        assertSame(delegate, player.wrappedPlayer)
        player.setMediaItems(emptyList())
        player.prepare()
        player.seekTo(0, 100L)
        player.seekForward()
        player.setRepeatMode(Player.REPEAT_MODE_ONE)
        player.play()
        player.pause()
        assertEquals(emptyList<String>(), forwarded)
        assertEquals(listOf(PlaybackCommand.Pause), commands)

        allowed = true
        player.setMediaItems(emptyList())
        player.prepare()
        player.seekTo(0, 100L)
        player.seekForward()
        player.setRepeatMode(Player.REPEAT_MODE_ONE)
        player.play()
        assertEquals(listOf("setMediaItems", "prepare", "seekTo", "seekForward", "setRepeatMode"), forwarded)
        assertEquals(listOf(PlaybackCommand.Pause, PlaybackCommand.Play), commands)
    }
}
