package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.media.MediaCodecList
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class EncodedReselectionInstrumentedTest {
    @Test fun enablingProcessingReplacesEncodedBypassWithDecodedPcm() {
        verifyReselection(floatOutputEnabled = true)
    }

    @Test fun regularFallbackAlsoReselectsDecodedPcm() {
        verifyReselection(floatOutputEnabled = false)
    }

    private fun verifyReselection(floatOutputEnabled: Boolean) {
        val hasAc3Decoder = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals(MimeTypes.AUDIO_AC3, ignoreCase = true) }
        }
        assumeTrue("This scenario requires a device with an AC-3 decoder", hasAc3Decoder)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File.createTempFile("encoded-switch-", ".m4a", context.cacheDir)
        instrumentation.context.assets.open("media-metadata/ac3-6ch.m4a").use { input -> file.outputStream().use(input::copyTo) }
        val active = AtomicBoolean()
        val encodedBuffers = AtomicInteger()
        val playbackState = AtomicInteger(Player.STATE_IDLE)
        val audioTracks = AtomicReference("")
        val processed = CountDownLatch(1)
        val failure = AtomicReference<PlaybackException?>()
                var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val processor = object : BaseAudioProcessor() {
                    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat) = inputAudioFormat
                    override fun queueInput(inputBuffer: ByteBuffer) {
                        if (!inputBuffer.hasRemaining()) return
                        val data = ByteArray(inputBuffer.remaining())
                        inputBuffer.get(data)
                        val output = replaceOutputBuffer(data.size)
                        output.put(data).flip()
                        processed.countDown()
                    }
                }
                val renderers = object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParameters: Boolean): AudioSink {
                        val real = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(processor))
                            .setEnableFloatOutput(enableFloatOutput).build()
                        val fake = object : ForwardingAudioSink(real) {
                            var encoded = false
                            var position = AudioSink.CURRENT_POSITION_NOT_SET
                            var nextReadyNs = 0L
                            override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED
                            override fun getFormatSupport(format: Format): Int =
                                if (format.sampleMimeType == MimeTypes.AUDIO_AC3) AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                                else super.getFormatSupport(format)
                            override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
                                encoded = audioSinkConfig.format.sampleMimeType == MimeTypes.AUDIO_AC3
                                if (!encoded) super.configure(audioSinkConfig)
                            }
                            override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                                if (!encoded) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                                val now = SystemClock.elapsedRealtimeNanos()
                                if (now < nextReadyNs) return false
                                nextReadyNs = now + 32_000_000L
                                buffer.position(buffer.limit())
                                position = presentationTimeUs
                                if (encodedBuffers.incrementAndGet() == 3) active.set(true)
                                return true
                            }
                            override fun getCurrentPositionUs(sourceEnded: Boolean): Long = if (encoded) position else super.getCurrentPositionUs(sourceEnded)
                            override fun hasPendingData(): Boolean = if (encoded) false else super.hasPendingData()
                            override fun isEnded(): Boolean = if (encoded) true else super.isEnded()
                            override fun playToEndOfStream() { if (!encoded) super.playToEndOfStream() }
                        }
                        return PrecisionSwitchingAudioSink(fake, { active.get() }, { !active.get() }, floatOutputEnabled = floatOutputEnabled)
                    }
                }.setEnableAudioFloatOutput(floatOutputEnabled)
                val selector = DefaultTrackSelector(context)
                selector.setParameters(selector.buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true))
                player = ExoPlayer.Builder(context).setRenderersFactory(renderers).setTrackSelector(selector).build().apply {
                    volume = 0f
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) { playbackState.set(state) }
                        override fun onTracksChanged(tracks: Tracks) {
                            audioTracks.set(tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.joinToString { group ->
                                (0 until group.length).joinToString { index ->
                                    "${group.getTrackFormat(index).sampleMimeType}:supported=${group.isTrackSupported(index)}" +
                                        ":selected=${group.isTrackSelected(index)}"
                                }
                            })
                        }
                        override fun onPlayerError(error: PlaybackException) { failure.set(error); processed.countDown() }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
            }
            val decoded = processed.await(8, TimeUnit.SECONDS)
            assertTrue(
                "decoded processor never activated; encoded buffers=${encodedBuffers.get()}, processing requested=${active.get()}, " +
                    "playback state=${playbackState.get()}, audio tracks=${audioTracks.get()}, " +
                    "player error=${failure.get()?.errorCodeName}",
                decoded,
            )
            assertNull(failure.get())
            assertTrue("encoded bypass was not selected", encodedBuffers.get() >= 3)
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            file.delete()
        }
    }
}
