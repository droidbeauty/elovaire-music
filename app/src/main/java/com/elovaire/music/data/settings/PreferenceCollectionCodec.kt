package elovaire.music.droidbeauty.app.data.settings

import android.net.Uri
import androidx.core.net.toUri
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.decimalAt
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind

internal object PreferenceCollectionCodec {
    const val RECORD_SEPARATOR = "\u001E"
    private const val FIELD_SEPARATOR = "\u001F"
    private const val VERSIONED_PREFIX = "v2:"
    private const val MAX_DECODED_FIELD_CHARS = 16 * 1024
    // A three-byte UTF-8 character occupies four Base64 characters.
    private const val MAX_SERIALIZED_FIELD_CHARS = MAX_DECODED_FIELD_CHARS * 4
    private const val MAX_PLAY_COUNT_SERIALIZED_CHARS = 4 * 1024 * 1024
    const val MAX_PLAY_COUNT_ENTRIES = 100_000

    fun serializeSearchHistory(entry: SearchHistoryEntry): String = listOf(
        entry.key,
        entry.kind.name,
        entry.title,
        entry.subtitle,
        entry.artUri?.toString().orEmpty(),
        entry.albumId?.toString().orEmpty(),
        entry.query.orEmpty(),
    ).joinToString(FIELD_SEPARATOR, prefix = VERSIONED_PREFIX, transform = ::encodeField)

    fun deserializeSearchHistory(value: String): SearchHistoryEntry? {
        val versioned = value.startsWith(VERSIONED_PREFIX)
        val maxLength = if (versioned) VERSIONED_PREFIX.length + 6 + 7 * MAX_SERIALIZED_FIELD_CHARS else 32 * 1024
        if (value.length > maxLength) return null
        if (!versioned && VERSIONED_PREFIX_MARKER.containsMatchIn(value)) return null
        val parts = (if (versioned) value.removePrefix(VERSIONED_PREFIX) else value)
            .split(FIELD_SEPARATOR, limit = 8)
        if (parts.size != 7) return null
        val fields = if (versioned) parts.map { decodeField(it) ?: return null } else parts
        val kind = SearchHistoryKind.entries.firstOrNull { it.name == fields[1] } ?: return null
        return SearchHistoryEntry(
            key = fields[0],
            kind = kind,
            title = fields[2],
            subtitle = fields[3],
            artUri = fields[4].takeIf(String::isNotBlank)?.let(Uri::parse),
            albumId = fields[5].toLongOrNull()?.takeIf(::isValidMediaId),
            query = fields[6].takeIf(String::isNotBlank),
        )
    }

    fun serializeLibraryFolder(selection: LibraryFolderSelection): String = listOf(
        selection.uri?.toString().orEmpty(),
        selection.path,
        selection.displayName,
        selection.isDefaultMusicFolder.toString(),
    ).joinToString(FIELD_SEPARATOR, prefix = VERSIONED_PREFIX, transform = ::encodeField)

    fun deserializeLibraryFolder(value: String): LibraryFolderSelection? {
        val versioned = value.startsWith(VERSIONED_PREFIX)
        val maxLength = if (versioned) VERSIONED_PREFIX.length + 3 + 4 * MAX_SERIALIZED_FIELD_CHARS else 32 * 1024
        if (value.length > maxLength) return null
        if (!versioned && VERSIONED_PREFIX_MARKER.containsMatchIn(value)) return null
        val parts = (if (versioned) value.removePrefix(VERSIONED_PREFIX) else value)
            .split(FIELD_SEPARATOR, limit = 5)
        if (parts.size != 4) return null
        val fields = if (versioned) parts.map { decodeField(it) ?: return null } else parts
        if ('\u0000' in fields[0] || '\u0000' in fields[1]) return null
        val path = fields[1].trimCodecWhitespace()
        val uri = fields[0].takeIf(String::isNotBlank)?.let(::parseStoredFolderUri)
        if (fields[0].isNotBlank() && uri == null) return null
        if (path.isBlank() && uri == null) return null
        return LibraryFolderSelection(
            uri = uri,
            path = path.ifBlank { uri.toString() },
            displayName = fields[2].trimCodecWhitespace().ifBlank { "Library folder" },
            isDefaultMusicFolder = fields[3].toBooleanStrictOrNull() ?: return null,
        )
    }

    fun serializePlayCounts(counts: Map<Long, Int>): String = buildString {
        for ((id, count) in counts) {
            require(isValidMediaId(id) && count >= 0)
            if (isNotEmpty()) append(',')
            append(id).append(':').append(count)
        }
    }

    fun deserializePlayCounts(value: String): Map<Long, Int> {
        if (value.length > MAX_PLAY_COUNT_SERIALIZED_CHARS) return emptyMap()
        val decoded = LinkedHashMap<Long, Int>(minOf(value.length / 8, MAX_PLAY_COUNT_ENTRIES))
        var start = 0
        var entries = 0
        while (start <= value.length) {
            if (++entries > MAX_PLAY_COUNT_ENTRIES) return emptyMap()
            val comma = value.indexOf(',', start)
            val end = if (comma < 0) value.length else comma
            var separator = start
            while (separator < end && value[separator] != ':') separator++
            if (separator < end) {
                val id = value.decimalAt(start, separator)?.takeIf(::isValidMediaId)
                val count = value.decimalAt(separator + 1, end)
                    ?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()?.coerceAtLeast(0)
                if (id != null && count != null && decoded.put(id, count) != null) return emptyMap()
            }
            if (comma < 0) break
            start = comma + 1
        }
        return decoded
    }

    private fun encodeField(value: String): String {
        return java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(Charsets.UTF_8))
    }

    private fun decodeField(value: String): String? {
        if (value.length > MAX_SERIALIZED_FIELD_CHARS) return null
        return try {
            java.util.Base64.getUrlDecoder().decode(value).decodeToString(throwOnInvalidSequence = true)
                .takeIf { it.length <= MAX_DECODED_FIELD_CHARS }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.nio.charset.CharacterCodingException) {
            null
        }
    }

    private fun parseStoredFolderUri(raw: String): Uri? {
        if (raw.length > MAX_SERIALIZED_FIELD_CHARS || raw.any(Char::isWhitespace)) return null
        return runCatching { raw.toUri() }
            .getOrNull()
            ?.takeIf { it.scheme.equals("content", ignoreCase = true) && !it.authority.isNullOrBlank() }
    }

    private fun String.trimCodecWhitespace(): String = trim {
        it != '\u001E' && it != '\u001F' && (it.isWhitespace() || it.code <= 0x20)
    }

    private val VERSIONED_PREFIX_MARKER = Regex("(?i)^v\\d+:")
}
