package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.common.util.UnstableApi
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import java.io.Closeable
import kotlinx.coroutines.CancellationException

@UnstableApi
internal class PlaybackPlayerFactory(
    private val context: Context,
    private val dataSourceFactory: DataSource.Factory,
    private val extractorsFactory: DefaultExtractorsFactory,
    private val playbackAudioAttributes: AudioAttributes,
    private val audioProcessorsProvider: () -> Array<AudioProcessor>,
    private val preferredOutputDevice: () -> AudioDeviceInfo?,
    private val offloadPolicyProvider: () -> PlaybackOffloadPolicy = { PlaybackOffloadPolicy.Disabled },
    private val processingRequired: () -> Boolean = { true },
    private val encodedProcessingRequired: () -> Boolean = processingRequired,
    private val allowHighResolutionOutput: () -> Boolean = { true },
    private val repeatAwareStallDetection: Boolean = false,
) {
    // Preserve the fallback failure and attach the original configuration failure.
    @Suppress("TooGenericExceptionCaught")
    fun create(enableSignalProcessing: Boolean): ExoPlayer {
        return ElovaireTrace.section("playback_player_create") {
            try {
                createConfiguredPlayer(enableSignalProcessing)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!enableSignalProcessing) throw failure
                Log.w("PlaybackPlayerFactory", "Player configuration failed (${failure.javaClass.simpleName}); trying fallback")
                try {
                    createFallbackPlayer()
                } catch (fallbackFailure: Exception) {
                    if (fallbackFailure !== failure) fallbackFailure.addSuppressed(failure)
                    throw fallbackFailure
                }
            }
        }
    }

    private fun createConfiguredPlayer(enableSignalProcessing: Boolean): ExoPlayer {
        val offloadPreferences = resolveOffloadPreferences(enableSignalProcessing)
        val audioProcessors = if (enableSignalProcessing) audioProcessorsProvider() else emptyArray()
        val configuredPlayer = playerBuilder()
            .setTrackSelector(createTrackSelector())
            .setRenderersFactory(
                ElovaireRenderersFactory(
                    context,
                    audioProcessors,
                    processingRequired,
                    encodedProcessingRequired,
                )
                    .setEnableAudioFloatOutput(allowHighResolutionOutput())
                    .setEnableDecoderFallback(true)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER),
            )
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .setDataSourceFactory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(NetworkLoadErrorHandlingPolicy()),
            )
            .setAudioAttributes(playbackAudioAttributes, false)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setHandleAudioBecomingNoisy(false)
            .build()
        var handedOff = false
        return Closeable { if (!handedOff) configuredPlayer.release() }.use {
            configuredPlayer.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            configuredPlayer.applyAudioOffloadPreferences(offloadPreferences)
            applyPreferredOutputDevice(configuredPlayer)
            handedOff = true
            configuredPlayer
        }
    }

    private fun createFallbackPlayer(): ExoPlayer {
        val fallbackPlayer = playerBuilder()
            .setTrackSelector(createTrackSelector())
            .setRenderersFactory(
                ElovaireRenderersFactory(context, audioProcessorsProvider(), processingRequired, encodedProcessingRequired)
                    .setEnableAudioFloatOutput(allowHighResolutionOutput())
                    .setEnableDecoderFallback(true),
            )
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .setDataSourceFactory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(NetworkLoadErrorHandlingPolicy()),
            )
            .setAudioAttributes(playbackAudioAttributes, false)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setHandleAudioBecomingNoisy(false)
            .build()
        var handedOff = false
        return Closeable { if (!handedOff) fallbackPlayer.release() }.use {
            fallbackPlayer.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            applyPreferredOutputDevice(fallbackPlayer)
            handedOff = true
            fallbackPlayer
        }
    }

    private fun playerBuilder(): ExoPlayer.Builder = ExoPlayer.Builder(context).apply {
        // The manager installs a repeat-aware watchdog with the original timeout; retain Media3's
        // other stall detectors while preventing its position-only detector from stopping repeats.
        if (repeatAwareStallDetection) setStuckPlayingDetectionTimeoutMs(Int.MAX_VALUE)
    }

    private fun resolveOffloadPreferences(
        enableSignalProcessing: Boolean,
    ): TrackSelectionParameters.AudioOffloadPreferences {
        return runCatching {
            if (enableSignalProcessing) {
                offloadPolicyProvider().toAudioOffloadPreferences()
            } else {
                PlaybackOffloadPolicy.Disabled.toAudioOffloadPreferences()
            }
        }.onFailure { if (it is CancellationException || it !is Exception) throw it }
            .getOrDefault(PlaybackOffloadPolicy.Disabled.toAudioOffloadPreferences())
    }

    private fun createTrackSelector(): DefaultTrackSelector = DefaultTrackSelector(context).apply {
        setParameters(buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true))
    }

    private fun applyPreferredOutputDevice(player: ExoPlayer) {
        val preferredDevice = runCatching { preferredOutputDevice() }
            .onFailure { if (it is CancellationException || it !is Exception) throw it }.getOrNull()
        runCatching { preferredDevice?.let(player::setPreferredAudioDevice) }
            .onFailure { if (it is CancellationException || it !is Exception) throw it }
    }
}

@UnstableApi
internal fun ExoPlayer.applyAudioOffloadPreferences(
    offloadPreferences: TrackSelectionParameters.AudioOffloadPreferences,
) {
    val current = trackSelectionParameters
    if (current.audioOffloadPreferences != offloadPreferences) {
        setTrackSelectionParameters(current.withAudioOffloadPreferences(offloadPreferences))
    }
}

@UnstableApi
private fun TrackSelectionParameters.withAudioOffloadPreferences(
    audioOffloadPreferences: TrackSelectionParameters.AudioOffloadPreferences,
): TrackSelectionParameters {
    if (this.audioOffloadPreferences == audioOffloadPreferences) return this
    return buildUpon()
        .setAudioOffloadPreferences(audioOffloadPreferences)
        .build()
}
