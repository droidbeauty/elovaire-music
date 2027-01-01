package elovaire.music.droidbeauty.app.data.audio

import elovaire.music.droidbeauty.app.platform.readWithProgress

import android.content.Context
import android.net.Uri
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagTextField
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationPolicy
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException

internal data class EmbeddedTagMetadata(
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

internal class EmbeddedTagMetadataReader(context: Context) {
    private val appContext = context.applicationContext

    fun read(filePath: String?): EmbeddedTagMetadata? {
        val file = filePath?.let(::File)?.takeIf { it.isFile && it.canRead() } ?: return null
        return readFile(file)
    }

    fun read(uri: Uri, filePath: String?, fileName: String): EmbeddedTagMetadata? {
        read(filePath)?.let { return it }
        val extension = fileName.substringAfterLast('.', "")
            .takeIf { it.length in 1..12 && it.all(Char::isLetterOrDigit) } ?: "tmp"
        return try {
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                readDescriptor(descriptor, extension)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun readDescriptor(
        descriptor: android.content.res.AssetFileDescriptor,
        extension: String,
    ): EmbeddedTagMetadata? {
        val length = descriptor.length
        if (length == 0L || length > MAX_EMBEDDED_TAG_COPY_BYTES) return null
        val temp = File.createTempFile("tag-read-", ".$extension", appContext.cacheDir)
        return try {
            descriptor.createInputStream().use { input ->
                if (!input.copyTagSource(temp, length)) return null
            }
            readFile(temp)
        } finally {
            temp.delete()
        }
    }

    private fun readFile(file: File): EmbeddedTagMetadata? {
        return readTagValue {
            val tag = AudioTagIO.read(file) ?: return@readTagValue null
            EmbeddedTagMetadata(
                title = tag.text(FieldKey.TITLE),
                artist = tag.text(FieldKey.ARTIST),
                albumArtist = tag.text(FieldKey.ALBUM_ARTIST),
                album = tag.text(FieldKey.ALBUM),
                description = EmbeddedDescriptionMetadata.read(tag),
                releaseYear = sequenceOf(FieldKey.YEAR, FieldKey.ORIGINAL_YEAR)
                    .mapNotNull { field -> tag.text(field) }
                    .mapNotNull(::parseMetadataYear)
                    .firstOrNull(),
                genre = tag.text(FieldKey.GENRE),
                trackNumber = tag.text(FieldKey.TRACK)?.parsePositiveNumber(),
                discNumber = tag.text(FieldKey.DISC_NO)?.parsePositiveNumber(),
                volumeNormalization = tag.volumeNormalizationMetadata(),
            )
        }
    }

    private fun org.jaudiotagger.tag.Tag.text(field: FieldKey): String? {
        return readTagValue { getFirst(field) }
            ?.trim()
            ?.takeIf(String::isNotBlank)
    }

    private fun org.jaudiotagger.tag.Tag.volumeNormalizationMetadata(): VolumeNormalizationMetadata? {
        // Prefer exact names in their original order. Some tag implementations
        // expose custom fields only through the iterator, so scan it at most once.
        val values = java.util.EnumMap<GainTag, String>(GainTag::class.java)
        for (tag in GainTag.entries) {
            val value = tag.aliases.firstNotNullOfOrNull { name ->
                readTagValue { getFirst(name) }?.trim()?.takeIf(String::isNotBlank)
            }
            if (value != null) values[tag] = value
        }
        if (values.size < GainTag.entries.size) {
            val fields = readTagValue { getFields() }
            while (fields != null && fields.hasNext()) {
                val field = fields.next()
                val name = field.id.trim().uppercase()
                if (!name.startsWith('R')) continue
                val tag = GAIN_INDEX[name] ?: GAIN_INDEX[TAG_SEPARATOR.replace(name, "_")] ?: continue
                if (tag in values) continue
                // Vorbis text fields expose the value alone, without a key separator.
                val content = (field as? TagTextField)?.content ?: run {
                    val text = field.toString()
                    val separator = text.indexOfAny(TAG_VALUE_SEPARATORS)
                    if (separator >= 0) text.substring(separator + 1) else null
                }
                if (content != null) values[tag] = content.trim()
            }
        }
        return VolumeNormalizationMetadata(
            trackGainDb = VolumeNormalizationPolicy.parseGain(values[GainTag.R128TrackGain], r128 = true)
                ?: VolumeNormalizationPolicy.parseGain(values[GainTag.ReplayTrackGain]),
            albumGainDb = VolumeNormalizationPolicy.parseGain(values[GainTag.R128AlbumGain], r128 = true)
                ?: VolumeNormalizationPolicy.parseGain(values[GainTag.ReplayAlbumGain]),
            trackPeak = VolumeNormalizationPolicy.parsePeak(values[GainTag.ReplayTrackPeak]),
            albumPeak = VolumeNormalizationPolicy.parsePeak(values[GainTag.ReplayAlbumPeak]),
        ).takeIf { it.hasUsableGain || it.trackPeak != null || it.albumPeak != null }
    }

    private fun String.parsePositiveNumber(): Int? {
        return substringBefore('/').trim().toIntOrNull()?.takeIf { it > 0 }
    }

    private companion object {
        val TAG_SEPARATOR = Regex("""[\s-]+""")
        val TAG_VALUE_SEPARATORS = charArrayOf('=', ':')
        val GAIN_INDEX = GainTag.entries.associateBy { it.aliases.first() }
    }

    private enum class GainTag(key: String) {
        ReplayTrackGain("REPLAYGAIN_TRACK_GAIN"),
        ReplayAlbumGain("REPLAYGAIN_ALBUM_GAIN"),
        ReplayTrackPeak("REPLAYGAIN_TRACK_PEAK"),
        ReplayAlbumPeak("REPLAYGAIN_ALBUM_PEAK"),
        R128TrackGain("R128_TRACK_GAIN"),
        R128AlbumGain("R128_ALBUM_GAIN");

        val aliases = key.replace('_', ' ').let { spaced ->
            listOf(key, spaced, key.lowercase(), spaced.lowercase())
        }
    }
}

private val fourDigitYear = Regex("""\b[0-9]{4}\b""")

internal fun parseMetadataYear(value: String): Int? {
    val text = value.trim()
    val year = when {
        text.length <= 4 -> text
        // Some platform providers use compact dates, optionally followed by an ISO time.
        (text.length == 8 || text.getOrNull(8) == 'T') && (0..7).all { text[it] in '0'..'9' } ->
            text.substring(0, 4)
        else -> fourDigitYear.find(text)?.value ?: return null
    }
    return year.toIntOrNull()?.takeIf { it in 1..9999 }
}

internal const val MAX_EMBEDDED_TAG_COPY_BYTES = 512L * 1024L * 1024L

private inline fun <T> readTagValue(read: () -> T): T? = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // Third-party tag readers throw format-specific checked and runtime exceptions.
    null
}

private const val COPY_BUFFER_BYTES = 64 * 1024

internal fun InputStream.copyTagSource(temp: File, expectedLength: Long): Boolean {
    if (expectedLength == 0L || expectedLength > MAX_EMBEDDED_TAG_COPY_BYTES) return false
    val limit = if (expectedLength < 0L) MAX_EMBEDDED_TAG_COPY_BYTES else expectedLength
    temp.outputStream().use { output ->
        val buffer = ByteArray(minOf(COPY_BUFFER_BYTES.toLong(), limit + 1).toInt())
        var total = 0L
        while (true) {
            val read = readWithProgress(buffer, length = minOf(buffer.size.toLong(), limit - total + 1).toInt())
            if (read < 0) return total > 0L && (expectedLength < 0L || total == expectedLength)
            total += read
            if (total > limit) return false
            output.write(buffer, 0, read)
        }
    }
}
