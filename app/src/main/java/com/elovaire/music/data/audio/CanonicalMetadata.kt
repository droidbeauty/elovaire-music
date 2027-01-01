package elovaire.music.droidbeauty.app.data.audio

import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationPolicy
import java.text.Normalizer

/** Metadata from one source, kept separate until the canonical precedence pass. */
internal data class MetadataSourceValues(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val description: String? = null,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val trackNumber: String? = null,
    val discNumber: String? = null,
    val volumeNormalization: VolumeNormalizationMetadata? = null,
)

internal data class CanonicalMetadataValues(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val description: String? = null,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val volumeNormalization: VolumeNormalizationMetadata? = null,
)

internal object CanonicalMetadataResolver {
    fun resolve(
        embedded: MetadataSourceValues? = null,
        platform: MetadataSourceValues? = null,
        indexed: MetadataSourceValues? = null,
    ): CanonicalMetadataValues {
        var rawArtist: String? = null
        val artist = firstValue(embedded, platform, indexed) { source ->
            source.artist.canonicalText()?.also { rawArtist = source.artist }
        }
        return CanonicalMetadataValues(
            title = firstText(embedded, platform, indexed) { it.title },
            artist = artist,
            albumArtist = firstValue(embedded, platform, indexed) { source ->
                if (source.albumArtist == rawArtist) artist else source.albumArtist.canonicalText()
            },
            album = firstText(embedded, platform, indexed) { it.album },
            description = firstValue(embedded, platform, indexed) {
                it.description.canonicalText(EmbeddedDescriptionMetadata.MAX_CHARACTERS)
            },
            releaseYear = firstValue(embedded, platform, indexed) { it.releaseYear?.takeIf(::isValidYear) },
            genre = firstText(embedded, platform, indexed) { it.genre },
            trackNumber = firstValue(embedded, platform, indexed) { it.trackNumber?.parsePositiveTagNumber() },
            discNumber = firstValue(embedded, platform, indexed) { it.discNumber?.parsePositiveTagNumber() },
            volumeNormalization = firstValue(embedded, platform, indexed) {
                it.volumeNormalization?.sanitizeVolumeNormalization()
            },
        )
    }

    private inline fun firstText(
        embedded: MetadataSourceValues?,
        platform: MetadataSourceValues?,
        indexed: MetadataSourceValues?,
        selector: (MetadataSourceValues) -> String?,
    ): String? {
        return firstValue(embedded, platform, indexed) { selector(it).canonicalText() }
    }

    private inline fun <T> firstValue(
        embedded: MetadataSourceValues?,
        platform: MetadataSourceValues?,
        indexed: MetadataSourceValues?,
        selector: (MetadataSourceValues) -> T?,
    ): T? {
        return embedded?.let(selector)
            ?: platform?.let(selector)
            ?: indexed?.let(selector)
    }

    private fun String?.canonicalText(limit: Int = MAX_CANONICAL_METADATA_TEXT_CHARS): String? {
        if (this == null || length > limit) return null
        if (all { it in ' '..'~' }) return trim().takeIf { it.isNotEmpty() }

        var visible = false
        var clean: StringBuilder? = null
        var start = 0
        var index = 0
        while (index < length) {
            val point = codePointAt(index)
            val next = index + Character.charCount(point)
            when (point) {
                in 0xD800..0xDFFF -> return null
                in 0..31, in 127..159, 0x200B, 0xFEFF, 0x061C, 0x200E, 0x200F,
                in 0x202A..0x202E, in 0x2066..0x2069 -> {
                    val output = clean ?: StringBuilder(length).also { clean = it }
                    output.append(this, start, index)
                    if (point == 9 || point == 10 || point == 13) output.append(' ')
                    start = next
                }
                in 33..126 -> visible = true
                else -> if (!visible) {
                    val type = Character.getType(point)
                    visible = type != Character.FORMAT.toInt() && type !in combiningMarkTypes &&
                        !Character.isWhitespace(point) && !Character.isSpaceChar(point)
                }
            }
            index = next
        }
        if (!visible) return null
        // Removing a formatting mark can reconnect a base letter and its accent.
        val text = clean?.append(this, start, length)?.toString() ?: this
        return Normalizer.normalize(text.trim(), Normalizer.Form.NFC).takeIf { it.length <= limit }
    }

    private fun String.parsePositiveTagNumber(): Int? =
        canonicalText()?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    private fun VolumeNormalizationMetadata.sanitizeVolumeNormalization(): VolumeNormalizationMetadata? {
        val sanitized = copy(
            trackGainDb = VolumeNormalizationPolicy.validGain(trackGainDb),
            albumGainDb = VolumeNormalizationPolicy.validGain(albumGainDb),
            trackPeak = VolumeNormalizationPolicy.validPeak(trackPeak),
            albumPeak = VolumeNormalizationPolicy.validPeak(albumPeak),
        )
        return sanitized.takeIf {
            it.trackGainDb != null || it.albumGainDb != null ||
                it.trackPeak != null || it.albumPeak != null
        }
    }

    private fun isValidYear(year: Int): Boolean = year in 1..9_999

    private val combiningMarkTypes = setOf<Int>(
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt(),
    )
    private const val MAX_CANONICAL_METADATA_TEXT_CHARS = 4_096
}

internal fun EmbeddedTagMetadata.toMetadataSourceValues(): MetadataSourceValues {
    return MetadataSourceValues(
        title = title,
        artist = artist,
        albumArtist = albumArtist,
        album = album,
        description = description,
        releaseYear = releaseYear,
        genre = genre,
        trackNumber = trackNumber?.toString(),
        discNumber = discNumber?.toString(),
        volumeNormalization = volumeNormalization,
    )
}
