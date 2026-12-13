package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.GaplessInfoHolder
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp3.Mp3Extractor
import java.nio.ByteBuffer

@UnstableApi
internal class Mp3GaplessExtractorsFactory(private val delegate: ExtractorsFactory) : ExtractorsFactory by delegate {
    override fun createExtractors(): Array<Extractor> = wrap(delegate.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        wrap(delegate.createExtractors(uri, responseHeaders))

    private fun wrap(extractors: Array<Extractor>): Array<Extractor> {
        for (index in extractors.indices) {
            val extractor = extractors[index]
            if (extractor is Mp3Extractor) extractors[index] = GaplessMp3Extractor(extractor)
        }
        return extractors
    }
}

// Media3 1.11.1 adds the synthesis delay to LAME tags. Android MP3 decoders already
// compensate for it. Restore the original fields only when the exact adjustment is present.
@UnstableApi
private class GaplessMp3Extractor(delegate: Mp3Extractor) : ForwardingExtractor(delegate) {
    private var tag: Mp3Trim? = null

    override fun sniff(input: ExtractorInput): Boolean {
        if (!super.sniff(input)) return false
        input.resetPeekPosition()
        try {
            val header = MpegAudioUtil.Header()
            val data = ByteArray(180) // Largest Xing offset, header, optional fields and 24 tag bytes.
            input.peekFully(data, 0, 4)
            if (header.setForHeaderData(ByteBuffer.wrap(data).int) && header.mimeType == MimeTypes.AUDIO_MPEG) {
                val size = minOf(header.frameSize, data.size)
                input.peekFully(data, 4, size - 4)
                tag = readMp3Trim(ByteBuffer.wrap(data, 0, size), header.version == 3, header.channels == 1)
            }
        } finally {
            input.resetPeekPosition()
        }
        return true
    }

    override fun init(output: ExtractorOutput) {
        val trim = tag ?: return super.init(output)
        super.init(object : ForwardingExtractorOutput(output) {
            override fun track(id: Int, type: Int): TrackOutput = object : ForwardingTrackOutput(super.track(id, type)) {
                override fun format(format: Format) = super.format(trim.restore(format))
            }
        })
    }
}

internal data class Mp3Trim(val delay: Int, val padding: Int) {
    @UnstableApi
    fun restore(format: Format): Format {
        if (format.sampleMimeType != MimeTypes.AUDIO_MPEG ||
            format.encoderDelay != delay + 529 || format.encoderPadding != (padding - 529).coerceAtLeast(0) ||
            format.metadata?.let { GaplessInfoHolder().setFromMetadata(it) } == true
        ) return format
        return format.buildUpon().setEncoderDelay(delay).setEncoderPadding(padding).build()
    }
}

internal fun readMp3Trim(frame: ByteBuffer, mpeg1: Boolean, mono: Boolean): Mp3Trim? {
    val offset = when {
        mpeg1 && !mono -> 36
        !mpeg1 && mono -> 13
        else -> 21
    }
    if (frame.limit() < offset + 8) return null
    when (frame.getInt(offset)) {
        0x58696e67, 0x496e666f -> Unit // Xing or Info
        else -> return null
    }
    val flags = frame.getInt(offset + 4)
    val tag = offset + 8 + Integer.bitCount(flags and 0x0b) * 4 + if (flags and 4 != 0) 100 else 0
    if (frame.limit() < tag + 24) return null
    when (frame.getInt(tag)) {
        0x4c414d45, 0x4c617666, 0x4c617663 -> Unit // LAME, Lavf, Lavc
        else -> return null
    }
    val packed = frame.getInt(tag + 20) and 0xffffff
    return Mp3Trim(packed ushr 12, packed and 0xfff)
}
