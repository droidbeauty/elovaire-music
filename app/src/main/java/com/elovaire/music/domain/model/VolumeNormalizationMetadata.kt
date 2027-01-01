package elovaire.music.droidbeauty.app.domain.model

import kotlin.math.abs
import kotlin.math.pow

data class VolumeNormalizationMetadata(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
) {
    val hasUsableGain: Boolean
        get() = VolumeNormalizationPolicy.validGain(trackGainDb) != null || VolumeNormalizationPolicy.validGain(albumGainDb) != null
}

internal object VolumeNormalizationPolicy {
    fun effectivePlayerGain(
        baseGain: Float,
        metadata: VolumeNormalizationMetadata?,
        enabled: Boolean,
        softwareGainAllowed: Boolean,
    ): Float {
        if (!softwareGainAllowed) return 1f
        val normalizedBaseGain = baseGain.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        val normalizationGain = if (enabled) multiplierFor(metadata) else 1f
        return (normalizedBaseGain * normalizationGain).coerceIn(0f, PLAYER_VOLUME_MAX)
    }

    fun isSignalAltering(
        metadata: VolumeNormalizationMetadata?,
        enabled: Boolean,
    ): Boolean {
        return enabled && abs(multiplierFor(metadata) - 1f) > NEUTRAL_GAIN_EPSILON
    }

    fun multiplierFor(metadata: VolumeNormalizationMetadata?): Float {
        val normalizedMetadata = metadata ?: return 1f
        val gainDb = validGain(normalizedMetadata.trackGainDb) ?: validGain(normalizedMetadata.albumGainDb) ?: return 1f
        val multiplier = 10f.pow(gainDb / 20f).coerceIn(MIN_MULTIPLIER, MAX_MULTIPLIER)
        val peak = validPeak(normalizedMetadata.trackPeak) ?: validPeak(normalizedMetadata.albumPeak)
        return if (peak == null) multiplier else minOf(multiplier, 1f / peak)
    }

    internal fun validGain(value: Float?): Float? = value?.takeIf { it in MIN_GAIN_DB..MAX_GAIN_DB }
    internal fun validPeak(value: Float?): Float? = value?.takeIf { it > 0f && it <= MAX_PEAK }

    fun parseGain(rawValue: String?, r128: Boolean = false): Float? {
        if (!r128) return validGain(parseFirstNumber(rawValue))
        // R128 is a signed fixed-point integer. A partial number must not override ReplayGain.
        if (rawValue == null || rawValue.length > MAX_NUMERIC_TAG_CHARS) return null
        var start = 0
        var end = rawValue.length
        while (start < end && rawValue[start].isWhitespace()) start++
        while (end > start && rawValue[end - 1].isWhitespace()) end--
        if (start == end) return null
        val negative = rawValue[start] == '-'
        if (negative || rawValue[start] == '+') start++
        if (start == end) return null
        var units = 0
        while (start < end) {
            val digit = rawValue[start++] - '0'
            if (digit !in 0..9) return null
            units = units * 10 + digit
            if (units > 32768) return null
        }
        return validGain((if (negative) -units else units) / R128_FIXED_POINT_SCALE)
    }

    fun parsePeak(rawValue: String?): Float? {
        val peak = parseFirstNumber(rawValue) ?: return null
        return validPeak(peak)
    }

    private fun Char.isNumericSign(): Boolean = this == '+' || this == '-' || this == '−'

    private fun parseFirstNumber(rawValue: String?): Float? {
        val value = rawValue ?: return null
        // Numeric tags are short. Never pass an entire damaged text frame to the float parser.
        if (value.length > MAX_NUMERIC_TAG_CHARS) return null
        var start = 0
        while (start < value.length) {
            var index = start
            if (value[index].isNumericSign()) index++
            val digits = index
            while (index < value.length && value[index] in '0'..'9') index++
            if (index + 1 < value.length && (value[index] == '.' || value[index] == ',') && value[index + 1] in '0'..'9') {
                index++
                while (index < value.length && value[index] in '0'..'9') index++
            }
            if (index == digits) {
                start++
                continue
            }
            if (index < value.length && (value[index] == 'e' || value[index] == 'E')) {
                index++
                if (index < value.length && value[index].isNumericSign()) index++
                val exponent = index
                while (index < value.length && value[index] in '0'..'9') index++
                if (index == exponent) return null
            }
            var token = value.substring(start, index)
            if ('−' in token) token = token.replace('−', '-')
            if (',' in token) token = token.replace(',', '.')
            return token.toFloat()
        }
        return null
    }

    private const val MAX_NUMERIC_TAG_CHARS = 4096
    private const val MIN_MULTIPLIER = 0.25f
    private const val MAX_MULTIPLIER = 1.5f
    private const val PLAYER_VOLUME_MAX = 1f
    private const val NEUTRAL_GAIN_EPSILON = 0.001f
    private const val MIN_GAIN_DB = -60f
    private const val MAX_GAIN_DB = 24f
    private const val MAX_PEAK = 8f
    private const val R128_FIXED_POINT_SCALE = 256f
}
