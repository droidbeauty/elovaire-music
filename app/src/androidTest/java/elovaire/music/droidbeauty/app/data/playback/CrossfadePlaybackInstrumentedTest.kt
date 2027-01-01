package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationPolicy
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrossfadePlaybackInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val fixtureFiles = mutableListOf<File>()
    private val mutedPcmBytes = AtomicLong()
    private lateinit var firstUri: Uri
    private lateinit var secondUri: Uri
    private lateinit var scope: CoroutineScope
    private lateinit var playbackManager: PlaybackManager
    private var alarmAudioTrack: AudioTrack? = null
    private var alarmFocusRequest: AudioFocusRequest? = null

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        firstUri = insertFixture()
        secondUri = insertFixture()
    }

    @After
    fun tearDown() {
        val failures = mutableListOf<Throwable>()
        fun attempt(action: () -> Unit) {
            try {
                action()
            } catch (failure: IllegalStateException) {
                failures += failure
            } catch (failure: SecurityException) {
                failures += failure
            } catch (failure: IllegalArgumentException) {
                failures += failure
            } catch (failure: UnsupportedOperationException) {
                failures += failure
            }
        }
        try {
            instrumentation.runOnMainSync {
                alarmAudioTrack?.let { track ->
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) attempt(track::stop)
                    attempt(track::release)
                }
                alarmAudioTrack = null
                alarmFocusRequest?.let { request ->
                    attempt {
                        context.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(request)
                    }
                }
                alarmFocusRequest = null
                if (::playbackManager.isInitialized) attempt(playbackManager::release)
            }
        } catch (failure: IllegalStateException) {
            failures += failure
        } catch (failure: SecurityException) {
            failures += failure
        } catch (failure: IllegalArgumentException) {
            failures += failure
        } catch (failure: UnsupportedOperationException) {
            failures += failure
        }
        attempt(scope::cancel)
        fixtureFiles.forEach { file ->
            if (file.exists() && !file.delete()) failures += IllegalStateException("Failed to delete synthetic audio")
        }
        fixtureFiles.clear()
        if (failures.isNotEmpty()) {
            throw AssertionError("Crossfade playback fixture cleanup failed.").apply {
                failures.forEach(::addSuppressed)
            }
        }
    }

    @Test
    fun promotesPreparedIncomingPlayerAfterCueDrivenEqualPowerFade() {
        val outgoing = fixtureSong(1L, firstUri, 20_000L)
        val incoming = fixtureSong(2L, secondUri, 20_000L).copy(
            volumeNormalization = VolumeNormalizationMetadata(trackGainDb = -6f),
        )
        val third = fixtureSong(3L, firstUri, 20_000L)
        val album = Album(
            id = 9_002L,
            title = "Generated Crossfade",
            artist = "Elovaire Test",
            artUri = null,
            songCount = 3,
            durationMs = outgoing.durationMs + incoming.durationMs + third.durationMs,
            songs = listOf(outgoing, incoming, third),
        )

        instrumentation.runOnMainSync {
            playbackManager = PlaybackManager(context, scope, playbackDataSourceFactory = silentWaveFactory())
            playbackManager.setProgressConsumerActive(PlaybackProgressConsumer.NowPlaying, true)
            playbackManager.setCrossfadeDurationMs(5_000L)
            playbackManager.setCrossfadeSilenceThresholdDb(-90f)
            playbackManager.setCrossfadeEnabled(true)
            playbackManager.playAlbum(album)
        }
        val initialPlayerVersion = playbackManager.playerInstanceVersion.value
        runBlocking {
            withTimeout(25_000L) {
                withContext(Dispatchers.Main) {
                    val primary = playbackManager.playerInstance
                    while (primary.currentPosition < 2_000L || primary.volume !in 0.3f..0.7f) delay(16)
                    val fadingGain = primary.volume
                    // Only the incoming track has gain metadata. The outgoing
                    // envelope must not jump to full volume on a settings update.
                    playbackManager.setVolumeNormalizationEnabled(true)
                    assertEquals(fadingGain, primary.volume, 0.0001f)
                }
                playbackManager.state.first { state -> state.currentSong?.id == incoming.id }
            }
        }

        assertEquals(incoming.id, playbackManager.state.value.currentSong?.id)
        assertTrue(playbackManager.playerInstanceVersion.value > initialPlayerVersion)
        instrumentation.runOnMainSync {
            val expected = VolumeNormalizationPolicy.multiplierFor(incoming.volumeNormalization)
            assertEquals(expected, playbackManager.playerInstance.volume, 0.0001f)
        }
        val positionAfterPromotion = runBlocking {
            withTimeout(3_000L) {
                playbackManager.progressState.first { progress ->
                    progress.currentMediaId == incoming.id && progress.isPlaying
                }.positionMs
            }
        }
        val advancedPosition = runBlocking {
            withTimeout(5_000L) {
                playbackManager.progressState.first { progress ->
                    progress.currentMediaId == incoming.id && progress.positionMs >= positionAfterPromotion + 2_500L
                }.positionMs
            }
        }
        assertTrue(advancedPosition >= positionAfterPromotion + 2_500L)
        assertEquals(incoming.id, playbackManager.state.value.currentSong?.id)
        assertTrue("Playback source did not supply muted PCM", mutedPcmBytes.get() > 0)
        val promotedVersion = playbackManager.playerInstanceVersion.value
        runBlocking {
            withTimeout(15_000L) {
                playbackManager.state.first { it.currentSong?.id == third.id }
            }
        }
        assertTrue("Second transition skipped the fade", playbackManager.playerInstanceVersion.value > promotedVersion)
    }

    @Test
    fun endOfSongTimerDuringOverlapRestoresPrimaryAndStopsAtItsEnd() {
        val songs = listOf(fixtureSong(1L, firstUri, 20_000L), fixtureSong(2L, secondUri, 20_000L))
        val album = Album(
            id = 9_002L, title = "Generated Crossfade", artist = "Elovaire Test", artUri = null,
            songCount = songs.size, durationMs = songs.sumOf { it.durationMs }, songs = songs,
        )
        instrumentation.runOnMainSync {
            playbackManager = PlaybackManager(context, scope, playbackDataSourceFactory = silentWaveFactory())
            playbackManager.setCrossfadeDurationMs(5_000L)
            playbackManager.setCrossfadeEnabled(true)
            playbackManager.playAlbum(album)
        }
        runBlocking {
            withTimeout(26_000L) {
                withContext(Dispatchers.Main) {
                    val primary = playbackManager.playerInstance
                    while (primary.currentPosition < 2_000L || primary.volume !in 0.3f..0.7f) delay(16)
                    playbackManager.setSleepTimer(SleepTimerOption.EndOfSong)
                    assertEquals(1f, primary.volume, 0.0001f)
                }
                playbackManager.state.first {
                    check(it.currentSong?.id != songs.last().id) { "Timer allowed incoming song to take over" }
                    it.queue.isEmpty()
                }
            }
        }
    }

    @Test
    fun clearingEndTimerOnTrackWithoutSilentTailKeepsIncomingProgress() {
        firstUri = insertFixture(audibleUntilSecond = 20)
        val songs = listOf(fixtureSong(1L, firstUri, 20_000L), fixtureSong(2L, secondUri, 20_000L))
        val album = Album(
            id = 9_002L, title = "Generated Crossfade", artist = "Elovaire Test", artUri = null,
            songCount = songs.size, durationMs = songs.sumOf { it.durationMs }, songs = songs,
        )
        instrumentation.runOnMainSync {
            playbackManager = PlaybackManager(context, scope, playbackDataSourceFactory = silentWaveFactory())
            playbackManager.setCrossfadeDurationMs(3_000L)
            playbackManager.setCrossfadeEnabled(true)
            playbackManager.playAlbum(album)
        }
        runBlocking {
            withTimeout(26_000L) {
                playbackManager.state.first { it.isPlaying }
                withContext(Dispatchers.Main) {
                    playbackManager.setSleepTimer(SleepTimerOption.EndOfSong)
                    playbackManager.setSleepTimer(SleepTimerOption.Off)
                }
                playbackManager.state.first { it.currentSong?.id == songs.last().id }
                withContext(Dispatchers.Main) {
                    assertTrue("Incoming playback restarted at the boundary", playbackManager.playerInstance.currentPosition >= 2_500L)
                }
            }
        }
    }

    @Test
    fun enqueuingAfterPlaybackStartsArmsFadeWithoutRestartingPlayback() {
        val first = fixtureSong(1L, firstUri, 20_000L)
        val next = fixtureSong(2L, secondUri, 20_000L)
        val album = Album(
            id = 9_002L, title = "Generated Crossfade", artist = "Elovaire Test", artUri = null,
            songCount = 1, durationMs = first.durationMs, songs = listOf(first),
        )
        instrumentation.runOnMainSync {
            playbackManager = PlaybackManager(context, scope, playbackDataSourceFactory = silentWaveFactory())
            playbackManager.setCrossfadeEnabled(true)
            playbackManager.playAlbum(album)
        }
        runBlocking {
            withTimeout(24_000L) {
                playbackManager.state.first { it.isPlaying }
                val version = playbackManager.playerInstanceVersion.value
                withContext(Dispatchers.Main) {
                    playbackManager.enqueueSong(next)
                    playbackManager.cycleRepeatMode()
                    playbackManager.cycleRepeatMode()
                    playbackManager.cycleRepeatMode()
                    assertEquals(version, playbackManager.playerInstanceVersion.value)
                }
                playbackManager.state.first { it.currentSong?.id == next.id }
                assertTrue(playbackManager.playerInstanceVersion.value > version)
            }
        }
    }

    @Test
    fun transientAlarmInterruptionWaitsForFocusGainBeforeResumingMusic() {
        verifyAlarmInterruption(reacquireFocus = false)
    }

    @Test
    fun secondInterruptionCancelsPendingFocusGain() {
        verifyAlarmInterruption(reacquireFocus = true)
    }

    private fun verifyAlarmInterruption(reacquireFocus: Boolean) {
        val outgoing = fixtureSong(1L, firstUri, 20_000L)
        val album = Album(
            id = 9_002L,
            title = "Generated Interruption",
            artist = "Elovaire Test",
            artUri = null,
            songCount = 1,
            durationMs = outgoing.durationMs,
            songs = listOf(outgoing),
        )
        val audioManager = context.getSystemService(AudioManager::class.java)
            ?: error("AudioManager is unavailable")
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(alarmAttributes)
            .setOnAudioFocusChangeListener { }
            .build()
        val sampleRate = 8_000
        val alarmBuffer = ByteArray(sampleRate * Short.SIZE_BYTES)
        val alarmTrack = AudioTrack.Builder()
            .setAudioAttributes(alarmAttributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(alarmBuffer.size)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        alarmAudioTrack = alarmTrack
        alarmFocusRequest = focusRequest

        instrumentation.runOnMainSync {
            playbackManager = PlaybackManager(context, scope, playbackDataSourceFactory = silentWaveFactory())
            playbackManager.setProgressConsumerActive(PlaybackProgressConsumer.NowPlaying, true)
            playbackManager.playAlbum(album)
        }
        runBlocking {
            checkNotNull(withTimeoutOrNull(5_000L) {
                playbackManager.state.first { state -> state.currentSong?.id == outgoing.id && state.isPlaying }
            }) { "Music did not start before the interruption" }
        }
        instrumentation.runOnMainSync {
            check(audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            check(alarmTrack.write(alarmBuffer, 0, alarmBuffer.size, AudioTrack.WRITE_BLOCKING) == alarmBuffer.size)
            alarmTrack.setLoopPoints(0, sampleRate, -1)
            alarmTrack.setVolume(0f)
            alarmTrack.play()
        }

        runBlocking {
            checkNotNull(withTimeoutOrNull(5_000L) {
                playbackManager.state.first { state -> state.currentSong?.id == outgoing.id && !state.isPlaying }
            }) { "Music did not pause after transient focus loss" }
            kotlinx.coroutines.delay(2_600L)
        }
        assertFalse(playbackManager.state.value.isPlaying)

        instrumentation.runOnMainSync {
            alarmTrack.stop()
            audioManager.abandonAudioFocusRequest(focusRequest)
            alarmTrack.release()
            alarmAudioTrack = null
        }
        if (reacquireFocus) {
            // Return focus briefly, then interrupt again within the gain settling window.
            runBlocking { delay(55L) }
            instrumentation.runOnMainSync {
                check(audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            }
            runBlocking {
                val resumed = withTimeoutOrNull(1_000L) { playbackManager.state.first { it.isPlaying } }
                check(resumed == null) { "A stale focus gain restarted music during the second interruption" }
            }
            instrumentation.runOnMainSync { audioManager.abandonAudioFocusRequest(focusRequest) }
        }
        alarmFocusRequest = null
        runBlocking {
            checkNotNull(withTimeoutOrNull(5_000L) {
                playbackManager.state.first { state -> state.isPlaying }
            }) { "Music did not resume after focus was abandoned" }
        }
        assertTrue("Playback source did not supply muted PCM", mutedPcmBytes.get() > 0)
    }

    private fun insertFixture(audibleUntilSecond: Int = 15): Uri {
        val file = File.createTempFile("crossfade-", ".wav", context.cacheDir)
        fixtureFiles += file
        file.writeBytes(createWaveFixture(audibleUntilSecond))
        return Uri.fromFile(file)
    }

    // Cue analysis reads the real fixture; playback receives silence without changing system volume.
    private fun silentWaveFactory(): DataSource.Factory = DataSource.Factory {
        val upstream = DefaultDataSource.Factory(context).createDataSource()
        object : DataSource by upstream {
            private var position = 0L
            override fun open(dataSpec: DataSpec): Long {
                check(dataSpec.uri == firstUri || dataSpec.uri == secondUri)
                position = dataSpec.position
                return upstream.open(dataSpec)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = upstream.read(buffer, offset, length)
                if (count > 0) {
                    val headerBytes = (44L - position).coerceIn(0L, count.toLong()).toInt()
                    java.util.Arrays.fill(buffer, offset + headerBytes, offset + count, 0.toByte())
                    mutedPcmBytes.addAndGet((count - headerBytes).toLong())
                    position += count
                }
                return count
            }
        }
    }

    private fun fixtureSong(id: Long, uri: Uri, durationMs: Long) = Song(
        id = id,
        title = "Generated Crossfade $id",
        isExplicit = false,
        artist = "Elovaire Test",
        album = "Generated Crossfade",
        releaseYear = null,
        genre = "",
        audioFormat = "WAV",
        audioQuality = null,
        fileName = uri.lastPathSegment.orEmpty(),
        albumId = 9_002L,
        durationMs = durationMs,
        trackNumber = id.toInt(),
        discNumber = 1,
        dateAddedSeconds = 0L,
        uri = uri,
        artUri = null,
    )

    private fun createWaveFixture(audibleUntilSecond: Int): ByteArray {
        val sampleRate = 44_100
        val durationSeconds = 20
        val sampleCount = sampleRate * durationSeconds
        val pcmBytes = sampleCount * 2
        val wave = ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        wave.put("RIFF".toByteArray())
        wave.putInt(36 + pcmBytes)
        wave.put("WAVE".toByteArray())
        wave.put("fmt ".toByteArray())
        wave.putInt(16)
        wave.putShort(1)
        wave.putShort(1)
        wave.putInt(sampleRate)
        wave.putInt(sampleRate * 2)
        wave.putShort(2)
        wave.putShort(16)
        wave.put("data".toByteArray())
        wave.putInt(pcmBytes)
        repeat(sampleCount) { index ->
            val second = index / sampleRate
            val sample = if (second in 1 until audibleUntilSecond) {
                (sin(index * 440.0 * 2.0 * PI / sampleRate) * 8_000.0).toInt().toShort()
            } else {
                0.toShort()
            }
            wave.putShort(sample)
        }
        return wave.array()
    }
}
