package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.playback.library.ResolvedPlayableQueue
import elovaire.music.droidbeauty.app.testing.testSong
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PendingMediaButtonResumptionStoreTest {
    private val song = testSong()
    private val value = MediaButtonPlaybackResumption(
        ResolvedPlayableQueue(song, listOf(song), "Test", null),
        PersistedPlaybackSession(
            queueSongIds = listOf(song.id), currentSongId = song.id, currentIndex = 0, positionMs = 0L,
            repeatMode = PlaybackRepeatMode.Off, shuffleEnabled = false, sourcePlaylistId = null,
            wasPlaying = false, savedAtWallTimeMs = 1L,
        ),
    )

    @Test fun anEarlierAuthorizationCannotReplayPendingPlayback() {
        val store = PendingMediaButtonResumptionStore()
        store.store(1, value)
        assertSame(value, store.take(1, consume = false))
        assertNull(store.take(2, consume = true))
        assertNull(store.take(1, consume = true))
    }

    @Test fun matchingAuthorizationConsumesOnceAndOlderCleanupPreservesNewerRequest() {
        val store = PendingMediaButtonResumptionStore()
        store.store(2, value)
        store.clear(1)
        assertNull(store.take(1, consume = true))
        assertSame(value, store.take(2, consume = true))
        assertNull(store.take(2, consume = true))
    }
}
