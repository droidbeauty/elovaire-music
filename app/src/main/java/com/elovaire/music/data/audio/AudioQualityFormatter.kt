package elovaire.music.droidbeauty.app.data.audio

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

internal object AudioQualityFormatter {
    fun format(
        container: AudioContainerFormat,
        bitDepth: Int?,
        sampleRate: Int?,
        bitrate: Int?,
        codecMimeType: String? = null,
    ): String? {
        val sampleRateText = sampleRate?.takeIf { it > 0 }?.let(::formatSampleRate)
        val lossless = AudioFormatPolicy.isLossless(container, codecMimeType)
        return when {
            lossless && bitDepth != null && bitDepth in 8..64 && sampleRateText != null -> "$bitDepth/$sampleRateText"
            !lossless && bitrate != null && bitrate in 8_000..10_000_000 && sampleRateText != null ->
                "${formatBitrate(bitrate)}/$sampleRateText"
            sampleRateText != null -> sampleRateText
            !lossless && bitrate != null && bitrate in 8_000..10_000_000 -> "${formatBitrate(bitrate)}kbps"
            else -> null
        }
    }

    private fun formatSampleRate(sampleRate: Int): String {
        if (sampleRate == 44_100) return "44.1kHz"
        val whole = sampleRate / 1000
        val remainder = sampleRate % 1000
        if (remainder == 0) return "${whole}kHz"
        val fraction = remainder.toString().padStart(3, '0').trimEnd('0')
        return "$whole.${fraction}kHz"
    }

    private fun formatBitrate(bitrate: Int): String {
        val kbps = bitrate / 1000f
        val whole = round(kbps)
        if (abs(kbps - whole) < 0.05f) return whole.toInt().toString()
        // At exact half-tenths, preserve platform rounding of the original Float.
        if (bitrate % 100 == 50) return String.format(Locale.ROOT, "%.1f", kbps)
        val tenths = (bitrate + 50) / 100
        return "${tenths / 10}.${tenths % 10}"
    }
}
