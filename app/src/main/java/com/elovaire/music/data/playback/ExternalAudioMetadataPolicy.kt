package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.audio.AudioFormatPolicy
import elovaire.music.droidbeauty.app.data.audio.AudioFormatCapability
import java.util.Locale

internal object ExternalAudioMetadataPolicy {
    fun acceptsUri(scheme: String?, uriLength: Int): Boolean {
        return scheme?.lowercase(Locale.ROOT) in SUPPORTED_URI_SCHEMES && uriLength in 1..MAX_URI_LENGTH
    }

    fun acceptsDeclaredMimeType(mimeType: String?): Boolean {
        val normalized = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf(String::isNotBlank)
            ?: return true
        if (normalized.startsWith("audio/") || normalized == GENERIC_BINARY_MIME_TYPE) return true
        return AudioFormatPolicy.capabilityForMimeType(normalized) != null
    }

    fun sanitizeDisplayName(rawValue: String?): String {
        val value = rawValue ?: return DEFAULT_DISPLAY_NAME
        val suffix = if (value.length > MAX_DISPLAY_NAME_LENGTH) {
            val tail = value.takeLast(13).substringAfterLast('.', "")
            if (tail.length in 1..12 && AudioFormatPolicy.capabilityForExtension(tail) != null) ".$tail" else ""
        } else ""
        return buildString(minOf(value.length, MAX_DISPLAY_NAME_LENGTH)) {
            val limit = MAX_DISPLAY_NAME_LENGTH - suffix.length
            var index = 0
            while (index < value.length && length < limit) {
                val point = value.codePointAt(index)
                index += Character.charCount(point)
                if (point in 0xD800..0xDFFF || Character.isISOControl(point)) continue
                if (length + Character.charCount(point) > limit) break
                appendCodePoint(if (point == '/'.code || point == '\\'.code) ' '.code else point)
            }
            if (index < value.length && !endsWith(suffix)) append(suffix)
        }.trim().ifBlank { DEFAULT_DISPLAY_NAME }
    }

    fun titleFromDisplayName(displayName: String): String {
        return displayName.substringBeforeLast('.', displayName)
            .trim()
            .ifBlank { displayName }
    }

    fun boundedDurationMs(rawValue: String?): Long {
        val durationMs = rawValue
            ?.trim()
            ?.toLongOrNull()
            ?: return 0L
        return durationMs.takeIf(::validDuration) ?: 0L
    }

    fun resolveCapability(
        displayName: String,
        pathSegment: String?,
        mimeType: String?,
    ): AudioFormatCapability? {
        return AudioFormatPolicy.capabilityForFileName(displayName)
            ?: pathSegment?.let(AudioFormatPolicy::capabilityForFileName)
            ?: AudioFormatPolicy.capabilityForMimeType(mimeType?.substringBefore(';')?.trim())
    }

    fun validDuration(value: Long): Boolean = value in 1L..MAX_EXTERNAL_DURATION_MS

    private const val DEFAULT_DISPLAY_NAME = "External audio"
    private const val MAX_URI_LENGTH = 4_096
    private const val MAX_DISPLAY_NAME_LENGTH = 160
    private const val MAX_EXTERNAL_DURATION_MS = 7L * 24L * 60L * 60L * 1_000L
    private const val GENERIC_BINARY_MIME_TYPE = "application/octet-stream"
    private val SUPPORTED_URI_SCHEMES = setOf("content", "file")
}
