package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.os.Build
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

@UnstableApi
internal class ElovaireRenderersFactory(
    context: Context,
    private val audioProcessors: Array<AudioProcessor>,
    private val processingRequired: () -> Boolean = { true },
    private val encodedProcessingRequired: () -> Boolean = processingRequired,
) : DefaultRenderersFactory(context) {
    init {
        setMediaCodecSelector(flacSafeMediaCodecSelector())
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParameters: Boolean,
    ): AudioSink = createSink(DefaultAudioSink.Builder(context), enableFloatOutput, enableAudioOutputPlaybackParameters)

    internal fun createSink(
        builder: DefaultAudioSink.Builder,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParameters: Boolean,
    ): AudioSink {
        val chain = FloatCompatibleAudioProcessorChain(audioProcessors)
        val sink = builder
            .setAudioProcessorChain(chain)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(
                enableAudioOutputPlaybackParameters && audioProcessors.isNotEmpty(),
            )
            .build()
        return PrecisionSwitchingAudioSink(
            sink = sink,
            processorChain = chain,
            processingRequired = processingRequired,
            encodedProcessingRequired = encodedProcessingRequired,
            floatOutputEnabled = enableFloatOutput,
            processorsSettled = {
                audioProcessors.all {
                    when (it) {
                        is EqualizerAudioProcessor -> it.isSettledForBypass
                        is UpscalerAudioProcessor -> !it.enabled
                        else -> false
                    }
                }
            },
        )
    }
}

/** This device's vendor FLAC decoder reports float output while returning PCM16 samples. */
@UnstableApi
internal fun flacSafeMediaCodecSelector(): MediaCodecSelector = MediaCodecSelector { mime, secure, tunneling ->
    val decoders = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
    if (needsFlacDecoderWorkaround(Build.MODEL, Build.VERSION.SDK_INT, mime, secure, tunneling)) {
        safeFlacDecoders(decoders)
    } else decoders
}

@UnstableApi
internal fun safeFlacDecoders(decoders: List<MediaCodecInfo>): List<MediaCodecInfo> =
    decoders.filterNot { it.name == "c2.sec.flac.decoder" }
        .sortedBy { if (it.name == "c2.android.flac.decoder") 0 else 1 }

internal fun needsFlacDecoderWorkaround(model: String, sdk: Int, mime: String, secure: Boolean, tunneling: Boolean): Boolean =
    model.equals("SM-S938B", ignoreCase = true) && sdk == 37 && mime == MimeTypes.AUDIO_FLAC && !secure && !tunneling
