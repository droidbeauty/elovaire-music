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
        filePath?.let(::File)?.takeIf { it.isFile && it.canRead() }?.let(::readFile)?.let { return it }
        val extension = fileName.substringAfterLast('.', "")
            .takeIf { it.length in 1..12 && it.all(Char::isLetterOrDigit) } ?: "tmp"
        return try {
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                if (descriptor.length > MAX_EMBEDDED_TAG_COPY_BYTES) return null
                val temp = File.createTempFile("tag-read-", ".$extension", appContext.cacheDir)
                try {
                    descriptor.createInputStream().use { input ->
                        if (!input.copyTagSource(temp)) return null
                    }
                    readFile(temp)
                } finally {
                    temp.delete()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun InputStream.copyTagSource(temp: File): Boolean {
        temp.outputStream().use { output ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            var total = 0L
            while (true) {
                val read = readWithProgress(buffer)
                if (read < 0) return true
                total += read
                if (total > MAX_EMBEDDED_TAG_COPY_BYTES) return false
                output.write(buffer, 0, read)
            }
        }
    }

    private fun readFile(file: File): EmbeddedTagMetadata? {
        return runCatching {
            val tag = AudioTagIO.read(file) ?: return@runCatching null
            EmbeddedTagMetadata(
                title = tag.text(FieldKey.TITLE),
                artist = tag.text(FieldKey.ARTIST),
                albumArtist = tag.text(FieldKey.ALBUM_ARTIST),
                album = tag.text(FieldKey.ALBUM),
                description = EmbeddedDescriptionMetadata.read(tag),
                releaseYear = sequenceOf(FieldKey.YEAR, FieldKey.ORIGINAL_YEAR)
                    .mapNotNull { field -> tag.text(field) }
                    .mapNotNull(::parseReleaseYear)
                    .firstOrNull(),
                genre = tag.text(FieldKey.GENRE),
                trackNumber = tag.text(FieldKey.TRACK)?.parsePositiveNumber(),
                discNumber = tag.text(FieldKey.DISC_NO)?.parsePositiveNumber(),
                volumeNormalization = tag.volumeNormalizationMetadata(),
            )
        }.getOrNull()
    }

    private fun org.jaudiotagger.tag.Tag.text(field: FieldKey): String? {
        return runCatching { getFirst(field) }
            .getOrNull()
            ?.trim()
            ?.takeIf(String::isNotBlank)
    }

    private fun org.jaudiotagger.tag.Tag.volumeNormalizationMetadata(): VolumeNormalizationMetadata? {
        // Prefer exact names in their original order. Some tag implementations
        // expose custom fields only through the iterator, so scan it at most once.
        val values = java.util.EnumMap<GainTag, String>(GainTag::class.java)
        for (tag in GainTag.entries) {
            val value = tag.aliases.firstNotNullOfOrNull { name ->
                runCatching { getFirst(name) }.getOrNull()?.trim()?.takeIf(String::isNotBlank)
            }
            if (value != null) values[tag] = value
        }
        if (values.size < GainTag.entries.size) {
            val fields = runCatching { getFields() }.getOrNull()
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

    private fun parseReleaseYear(value: String): Int? {
        return YEAR_REGEX.find(value)?.value?.toIntOrNull()?.takeIf { it in 1..9999 }
    }

    private fun String.parsePositiveNumber(): Int? {
        return substringBefore('/').trim().toIntOrNull()?.takeIf { it > 0 }
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
        val YEAR_REGEX = Regex("""\b\d{1,4}\b""")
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

internal const val MAX_EMBEDDED_TAG_COPY_BYTES = 512L * 1024L * 1024L
