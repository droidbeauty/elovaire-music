package elovaire.music.droidbeauty.app.data.playback

import android.net.TestUri
import elovaire.music.droidbeauty.app.testing.MainDispatcherRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import elovaire.music.droidbeauty.app.testing.testSong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackResumptionGatewayTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun headsetResumeRejectsMissingTracksAndKeepsRepeatedLocalPositions() {
        val session = PersistedPlaybackSession(
            listOf(2L, 1L, 2L), 2L, 2, 300L, PlaybackRepeatMode.Off, false, null, false, 1L,
        )
        val first = testSong(1L)
        val second = testSong(2L)
        assertNull(resolveMediaButtonResumption(session, listOf(second)))
        val latest = second.copy(title = "Updated")
        val restored = resolveMediaButtonResumption(session, listOf(first, second, testSong(3L), latest))
        assertEquals(listOf(latest, first, latest), restored?.queue?.queue)
        assertEquals(2, restored?.persisted?.currentIndex)
    }

    @Test
    fun resumptionRequiresAnUnambiguousTrackAndTheOriginalNetworkAccount() {
        val song = testSong(-7L).copy(uri = TestUri("elovaire-network://nas?path=a"))
        val scope = "a".repeat(64)
        val session = PersistedPlaybackSession(
            listOf(-7L, -7L), -7L, 1, 200L, PlaybackRepeatMode.Off, false, null, false, 1L,
            mapOf(-7L to scope),
        )
        val songs = listOf(song)
        assertNull(resolveMediaButtonResumption(session, songs))
        assertNull(resolveMediaButtonResumption(session, songs) { mapOf("nas" to "b".repeat(64)) })
        assertNull(resolveMediaButtonResumption(session.copy(networkSourceScopes = emptyMap()), songs) {
            mapOf("nas" to scope)
        })
        assertNull(resolveMediaButtonResumption(session, songs + song.copy(uri = TestUri("elovaire-network://nas?path=b"))) {
            mapOf("nas" to scope)
        })
        val restored = resolveMediaButtonResumption(session, songs) { mapOf("nas" to scope) }
        assertEquals(1, restored?.persisted?.currentIndex)
        assertEquals(listOf(song, song), restored?.queue?.queue)
    }

    @Test
    fun broadcastFinishesOnceEvenIfIoOutlivesTheDeadline() = runTest(mainDispatcherRule.scheduler) {
        var completions = 0
        launchMediaButtonBroadcast({ completions++ }) {
            withContext(NonCancellable) { delay(20_000L) }
        }
        advanceTimeBy(9_000L)
        assertEquals(1, completions)
        advanceTimeBy(12_000L)
        assertEquals(1, completions)
    }

    @Test
    fun completedAndAlreadyCancelledBroadcastsReleaseImmediately() = runTest(mainDispatcherRule.scheduler) {
        var completions = 0
        launchMediaButtonBroadcast({ completions++ }) {}
        val stopped = CoroutineScope(mainDispatcherRule.dispatcher + Job().apply { cancel() })
        stopped.launchMediaButtonBroadcast({ completions++ }) { error("Cancelled request started") }
        runCurrent()
        assertEquals(2, completions)
    }

    @Test
    fun deniedPermissionDoesNotReadPlaybackOrLibraryState() = runTest(mainDispatcherRule.scheduler) {
        var sessionReads = 0
        var libraryReads = 0
        val gateway = DefaultPlaybackResumptionGateway(
            hasAudioReadPermission = { false },
            persistedSessionReader = { sessionReads++; null },
            librarySongsReader = { libraryReads++; emptyList() },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        assertNull(gateway.resolve())
        assertEquals(0, sessionReads)
        assertEquals(0, libraryReads)
    }

    @Test
    fun unusableSessionsDoNotLoadTheLibrarySnapshot() = runTest(mainDispatcherRule.scheduler) {
        val valid = PersistedPlaybackSession(
            queueSongIds = listOf(1L), currentSongId = 1L, currentIndex = 0, positionMs = 0L,
            repeatMode = PlaybackRepeatMode.Off, shuffleEnabled = false, sourcePlaylistId = null,
            wasPlaying = false, savedAtWallTimeMs = 1L,
        )
        val sessions = listOf(null, valid.copy(queueSongIds = emptyList()),
            valid.copy(currentSongId = null), valid.copy(currentSongId = 2L))
        var libraryReads = 0
        sessions.forEach { session ->
            val gateway = DefaultPlaybackResumptionGateway(
                hasAudioReadPermission = { true },
                persistedSessionReader = { session },
                librarySongsReader = { libraryReads++; emptyList() },
                ioDispatcher = mainDispatcherRule.dispatcher,
            )
            assertNull(gateway.resolve())
        }
        assertEquals(0, libraryReads)
    }

    @Test
    fun resolutionUsesInjectedGatewayExecutionDispatcher() = runTest(mainDispatcherRule.scheduler) {
        val song = testSong()
        val session = PersistedPlaybackSession(
            queueSongIds = listOf(song.id),
            currentSongId = song.id,
            currentIndex = 0,
            positionMs = 10_000L,
            repeatMode = PlaybackRepeatMode.Off,
            shuffleEnabled = false,
            sourcePlaylistId = null,
            wasPlaying = false,
            savedAtWallTimeMs = 1L,
        )
        val gateway = DefaultPlaybackResumptionGateway(
            hasAudioReadPermission = { true },
            persistedSessionReader = { session },
            librarySongsReader = { listOf(song) },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        val resumption = gateway.resolve()

        assertTrue(resumption != null)
        assertEquals(listOf(song), resumption?.queue?.queue)
        assertEquals(song.id, resumption?.queue?.startSong?.id)
    }
}
