package elovaire.music.droidbeauty.app.data.playback

import android.media.MediaCodecList
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UnsupportedAudioTrackInstrumentedTest {
    @Test
    fun unsupportedAudioRequiresAnAudioTrackAndNoPlayableOrSelectedAlternative() {
        fun group(mime: String, support: Int, selected: Boolean): Tracks.Group = Tracks.Group(
            TrackGroup(Format.Builder().setSampleMimeType(mime).build()), false,
            intArrayOf(support), booleanArrayOf(selected),
        )
        val unsupported = group(MimeTypes.AUDIO_AC3, C.FORMAT_UNSUPPORTED_SUBTYPE, false)
        val playable = group(MimeTypes.AUDIO_AAC, C.FORMAT_HANDLED, true)
        val playableUnselected = group(MimeTypes.AUDIO_AAC, C.FORMAT_HANDLED, false)
        val exceedsButSelected = group(MimeTypes.AUDIO_AAC, C.FORMAT_EXCEEDS_CAPABILITIES, true)
        val video = group(MimeTypes.VIDEO_H264, C.FORMAT_HANDLED, true)
        assertFalse(hasUnplayableAudioTracks(Tracks.EMPTY))
        assertFalse(hasUnplayableAudioTracks(Tracks(listOf(video))))
        assertTrue(hasUnplayableAudioTracks(Tracks(listOf(unsupported))))
        assertTrue(hasUnplayableAudioTracks(Tracks(listOf(unsupported, video))))
        assertFalse(hasUnplayableAudioTracks(Tracks(listOf(unsupported, playable))))
        assertFalse(hasUnplayableAudioTracks(Tracks(listOf(playableUnselected))))
        assertFalse(hasUnplayableAudioTracks(Tracks(listOf(exceedsButSelected))))
    }

    @Test
    fun unsupportedAudioProducesAVisiblePlaybackFailure() {
        verifyUnsupportedAudio(followedBySilence = false)
    }

    @Test
    fun unsupportedAudioBeforeAnotherItemProducesAVisiblePlaybackFailure() {
        verifyUnsupportedAudio(followedBySilence = true)
    }

    @Test
    fun unsupportedAudioAfterAnotherItemProducesAVisiblePlaybackFailure() {
        verifyUnsupportedAudio(followedBySilence = true, silenceFirst = true)
    }

    @Test
    fun unsupportedAudioDoesNotLoopIndefinitelyOnRepeatOne() {
        verifyUnsupportedAudio(followedBySilence = false, repeatOne = true)
    }

    @Test
    fun repeatedUnsupportedQueueEntriesDoNotBlockTheNextItem() {
        verifyUnsupportedAudio(followedBySilence = true, duplicateUnsupported = true)
    }

    private fun verifyUnsupportedAudio(
        followedBySilence: Boolean,
        silenceFirst: Boolean = false,
        repeatOne: Boolean = false,
        duplicateUnsupported: Boolean = false,
    ) {
        val hasAc3Decoder = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals(MimeTypes.AUDIO_AC3, ignoreCase = true) }
        }
        assumeTrue("This scenario requires a device without an AC3 decoder", !hasAc3Decoder)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.Allowed, runBlocking { app.integrityCoordinator.ensureEvaluated() })
        val file = File.createTempFile("unsupported-ac3-", ".m4a", app.cacheDir)
        instrumentation.context.assets.open("media-metadata/ac3-6ch.m4a").use { input ->
            file.outputStream().use(input::copyTo)
        }
        val song = Song(
            id = 102L, title = "Unsupported fixture", isExplicit = false, artist = "Test", album = "Test",
            releaseYear = null, genre = "", audioFormat = "AC3", audioQuality = null,
            fileName = file.name, albumId = 103L, durationMs = 10_000L, trackNumber = 1,
            discNumber = 1, dateAddedSeconds = 0L, uri = Uri.fromFile(file), artUri = null,
        )
        val nextFile = if (followedBySilence) File.createTempFile("supported-silence-", ".wav", app.cacheDir).apply {
            val samples = 48_000 * 5
            val wave = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            wave.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray())
            wave.putInt(16).putShort(1).putShort(1).putInt(48_000).putInt(96_000).putShort(2).putShort(16)
            wave.put("data".toByteArray()).putInt(samples * 2)
            writeBytes(wave.array())
        } else null
        val silentSong = nextFile?.let {
            song.copy(id = 104L, title = "Silent fixture", audioFormat = "WAV", fileName = it.name,
                durationMs = 5_000L, uri = Uri.fromFile(it))
        }
        val queue = when {
            silenceFirst -> listOfNotNull(silentSong, song)
            duplicateUnsupported -> listOfNotNull(song, song, silentSong)
            else -> listOfNotNull(song, silentSong)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var manager: PlaybackManager? = null
        var scenario: ActivityScenario<PlaylistTestActivity>? = null
        try {
            scenario = ActivityScenario.launch(PlaylistTestActivity::class.java)
            instrumentation.runOnMainSync {
                manager = PlaybackManager(app, scope).also {
                    if (repeatOne) it.cycleRepeatMode()
                    it.playSong(queue.first(), queue, null, false, null)
                }
            }
            val failure = runBlocking { withTimeout(10_000L) { checkNotNull(manager).playbackFormatFailure.first { it != null } } }
            assertEquals(song.id, failure?.songId)
            if (followedBySilence && !silenceFirst) {
                runBlocking {
                    withTimeout(5_000L) {
                        checkNotNull(manager).state.first { it.currentSong?.id == 104L && it.isPlaying }
                    }
                }
            }
            if (repeatOne) {
                runBlocking { withTimeout(5_000L) { checkNotNull(manager).state.first { it.queue.isEmpty() } } }
            }
        } finally {
            instrumentation.runOnMainSync { manager?.release() }
            scope.cancel()
            scenario?.close()
            file.delete()
            nextFile?.delete()
        }
    }
}
