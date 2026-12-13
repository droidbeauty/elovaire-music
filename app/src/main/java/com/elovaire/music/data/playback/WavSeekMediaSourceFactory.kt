package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.BundledExtractorsAdapter
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaExtractor
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput

@UnstableApi
internal class WavSeekMediaSourceFactory(
    private val fallback: MediaSource.Factory,
    private val dataSource: DataSource.Factory,
    private val extractors: ExtractorsFactory,
) : MediaSource.Factory by fallback {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val local = mediaItem.localConfiguration ?: return fallback.createMediaSource(mediaItem)
        val wav = local.mimeType == MimeTypes.AUDIO_WAV ||
            local.uri.lastPathSegment?.endsWith(".wav", ignoreCase = true) == true
        if (!wav || local.drmConfiguration != null || local.adsConfiguration != null ||
            local.subtitleConfigurations.isNotEmpty() || mediaItem.clippingConfiguration != MediaItem.ClippingConfiguration.UNSET
        ) return fallback.createMediaSource(mediaItem)

        // ProgressiveMediaSource creates its extractor synchronously on the playback
        // thread. Capture the start per period before a loader can read ahead.
        var startUs = 0L
        val factory = ProgressiveMediaExtractor.Factory {
            val adapter = BundledExtractorsAdapter(extractors)
            if (startUs > 0) WavSeekExtractor(adapter, startUs) else adapter
        }
        val source = ProgressiveMediaSource.Factory(dataSource, factory)
            .setLoadErrorHandlingPolicy(NetworkLoadErrorHandlingPolicy())
            .createMediaSource(mediaItem)
        return object : WrappingMediaSource(source) {
            override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
                startUs = startPositionUs
                return super.createPeriod(id, allocator, startPositionUs)
            }
        }
    }
}

@UnstableApi
private class WavSeekExtractor(
    private val delegate: ProgressiveMediaExtractor,
    private val startUs: Long,
) : ProgressiveMediaExtractor by delegate {
    override fun init(
        dataReader: DataReader,
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
        position: Long,
        length: Long,
        output: ExtractorOutput,
    ) {
        delegate.init(dataReader, uri, responseHeaders, position, length, object : ForwardingExtractorOutput(output) {
            override fun track(id: Int, type: Int): TrackOutput {
                val track = super.track(id, type)
                return if (type == C.TRACK_TYPE_AUDIO) WavSeekTrack(track, startUs) else track
            }
        })
    }
}

@UnstableApi
private class WavSeekTrack(track: TrackOutput, private val startUs: Long) : ForwardingTrackOutput(track) {
    private var frameBytes = 0
    private var rate = 0

    override fun format(format: Format) {
        frameBytes = if (format.containerMimeType == MimeTypes.AUDIO_WAV && format.sampleMimeType == MimeTypes.AUDIO_RAW) {
            Util.getPcmFrameSize(format.pcmEncoding, format.channelCount)
        } else 0
        rate = format.sampleRate
        super.format(format)
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        // Media3 1.11.1 skips the entire queued WAV sample containing an initial seek.
        // Split only its metadata so the queue can retain the suffix without copying PCM.
        if (timeUs < startUs && frameBytes > 0 && rate > 0 && cryptoData == null) {
            val frames = Util.scaleLargeTimestamp(startUs - timeUs, rate.toLong(), C.MICROS_PER_SECOND)
            if (frames in 1 until (size / frameBytes).toLong()) {
                val prefix = frames.toInt() * frameBytes
                val suffix = size - prefix
                super.sampleMetadata(timeUs, flags, prefix, offset + suffix, null)
                super.sampleMetadata(startUs, flags, suffix, offset, null)
                return
            }
        }
        super.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }
}
