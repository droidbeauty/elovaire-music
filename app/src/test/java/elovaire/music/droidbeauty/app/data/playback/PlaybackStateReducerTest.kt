package elovaire.music.droidbeauty.app.data.playback

import android.net.TestUri
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import elovaire.music.droidbeauty.app.domain.model.Song
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("UNCHECKED_CAST")
class PlaybackStateReducerTest {
    @Test
    fun unrelatedPlaybackUpdatesPreserveQueueAndRecentDomains() {
        val state = PlaybackUiState(queue = listOf(song, song), currentIndex = 0, recentSongIds = listOf(song.id))
        val volume = state.copy(volume = 0.3f, isPlaying = true)
        assertTrue(state.sameQueue(volume))
        assertTrue(state.sameRecents(volume))
        assertFalse(state.sameQueue(state.copy(currentIndex = 1)))
        assertFalse(state.sameQueue(state.copy(sourcePlaylistId = 32L)))
        assertFalse(state.sameQueue(state.copy(queue = listOf(song))))
        assertFalse(state.sameRecents(state.copy(recentSongIds = emptyList())))
        assertFalse(state.sameRecents(state.copy(recentAlbumIds = listOf(5L))))
        assertFalse(state.sameRecents(state.copy(lastPlayedCollectionId = 3L)))
    }

    @Test
    fun detectsOnlySelectedDolbyAtmosAudioTracks() {
        assertTrue(isDolbyAtmosAudioTrack(true, MimeTypes.AUDIO_E_AC3_JOC))
        assertFalse(isDolbyAtmosAudioTrack(false, MimeTypes.AUDIO_E_AC3_JOC))
        assertFalse(isDolbyAtmosAudioTrack(true, MimeTypes.AUDIO_E_AC3))
        assertFalse(isDolbyAtmosAudioTrack(true, MimeTypes.AUDIO_AAC))
        assertFalse(isDolbyAtmosAudioTrack(true, null))
        assertFalse(hasSelectedDolbyAtmosTrack(Tracks.EMPTY))
    }
    @Test
    fun reduceUsesCallerSnapshotForQueueIndexAndVolume() {
        val playerHandler = CountingPlayerHandler()
        val reducer = PlaybackStateReducer(
            playerProvider = { playerHandler.player },
            onRecentPlaybackChanged = { _, _, _, _ -> },
        )
        val existing = PlaybackUiState(queue = listOf(song), currentIndex = 0)
        val resolvedIndex = reducer.resolveCurrentQueueIndex(existing)

        val updated = reducer.reduce(
            existingState = existing,
            isPauseTransitioningToStopped = false,
            resolvedQueueIndex = resolvedIndex,
            displayedVolume = 0.37f,
        )

        assertEquals(1, playerHandler.currentMediaItemIndexReads)
        assertEquals(0.37f, updated.volume)
        assertEquals(0, updated.currentIndex)
    }

    @Test
    fun reduceUpdatesRecentCollectionWhenSameSongMovesToAnotherPlaylist() {
        val playerHandler = CountingPlayerHandler()
        val reducer = PlaybackStateReducer(
            playerProvider = { playerHandler.player },
            onRecentPlaybackChanged = { _, _, _, _ -> },
        )
        val existing = PlaybackUiState(
            queue = listOf(song),
            currentIndex = 0,
            sourcePlaylistId = 7L,
            recentSongIds = listOf(song.id),
            lastPlayedCollectionKind = PlaybackCollectionKind.Album,
            lastPlayedCollectionId = song.albumId,
        )
        val first = reducer.reduce(existing, false, 0, 1f)

        val updated = reducer.reduce(
            existingState = first.copy(sourcePlaylistId = 9L),
            isPauseTransitioningToStopped = false,
            resolvedQueueIndex = 0,
            displayedVolume = 1f,
        )

        assertEquals(PlaybackCollectionKind.Playlist, updated.lastPlayedCollectionKind)
        assertEquals(9L, updated.lastPlayedCollectionId)
        assertEquals(listOf(song.id), updated.recentSongIds)
    }

    private companion object {
        val song = Song(
            id = 1L,
            title = "Song",
            isExplicit = false,
            artist = "Artist",
            album = "Album",
            releaseYear = null,
            genre = "Genre",
            audioFormat = "MP3",
            audioQuality = null,
            fileName = "song.mp3",
            albumId = 1L,
            durationMs = 1_000L,
            trackNumber = 1,
            discNumber = 1,
            dateAddedSeconds = 0L,
            uri = TestUri("content://media/1"),
            artUri = null,
        )
    }
}

private class CountingPlayerHandler : InvocationHandler {
    var currentMediaItemIndexReads = 0
    val player: Player = Proxy.newProxyInstance(
        Player::class.java.classLoader,
        arrayOf(Player::class.java),
        this,
    ) as Player

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        return when (method.name) {
            "getCurrentMediaItemIndex" -> {
                currentMediaItemIndexReads += 1
                -1
            }
            "getCurrentMediaItem" -> null
            "getCurrentTracks" -> Tracks.EMPTY
            "getCurrentPosition" -> 100L
            "isPlaying", "getPlayWhenReady", "getShuffleModeEnabled" -> false
            "getRepeatMode", "getAudioSessionId" -> 0
            else -> method.returnType.defaultValue()
        }
    }

    private fun Class<*>.defaultValue(): Any? = when {
        this == Boolean::class.javaPrimitiveType -> false
        this == Byte::class.javaPrimitiveType -> 0.toByte()
        this == Short::class.javaPrimitiveType -> 0.toShort()
        this == Int::class.javaPrimitiveType -> 0
        this == Long::class.javaPrimitiveType -> 0L
        this == Float::class.javaPrimitiveType -> 0f
        this == Double::class.javaPrimitiveType -> 0.0
        this == Char::class.javaPrimitiveType -> '\u0000'
        else -> null
    }
}
