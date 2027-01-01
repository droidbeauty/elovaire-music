package elovaire.music.droidbeauty.app.data.playlists

import elovaire.music.droidbeauty.app.data.library.decimalAt
import elovaire.music.droidbeauty.app.domain.model.Playlist
import java.nio.charset.CharacterCodingException
import java.util.Base64

private const val PlaylistSchemaV2Prefix = "v2:"
private const val PlaylistRecordSeparator = "\u001E"
private const val PlaylistFieldSeparator = "\u001F"
private const val LegacyPlaylistRecordSeparator = PlaylistRecordSeparator
private const val LegacyPlaylistFieldSeparator = PlaylistFieldSeparator

internal fun deserializePlaylists(value: String?): List<Playlist> {
    if (value == null || value.length > MAX_PLAYLIST_SERIALIZED_CHARS) return emptyList()
    val rawValue = value.removePrefix("\uFEFF")
    if (rawValue.isBlank()) return emptyList()
    return when {
        rawValue.startsWith(PlaylistSchemaV2Prefix) -> deserializePlaylistsV2(rawValue)
        VERSIONED_PREFIX_MARKER.containsMatchIn(rawValue) -> emptyList()
        else -> deserializePlaylistsLegacy(rawValue)
    }
}

internal fun serializePlaylists(playlists: List<Playlist>): String = buildString {
    append(PlaylistSchemaV2Prefix)
    for (playlist in playlists) {
        if (playlist.isSystem) continue
        if (length > PlaylistSchemaV2Prefix.length) append(PlaylistRecordSeparator)
        append(playlist.id).append(PlaylistFieldSeparator)
        append(playlist.name.encodePlaylistField()).append(PlaylistFieldSeparator)
        val idsStart = length
        for (id in playlist.songIds) {
            if (id == 0L) continue
            if (length > idsStart) append(',')
            append(id)
        }
        append(PlaylistFieldSeparator).append(false)
    }
}

private fun deserializePlaylistsV2(value: String): List<Playlist> {
    val records = value.split(PlaylistRecordSeparator, limit = MAX_PLAYLIST_COUNT + 1)
    if (records.size > MAX_PLAYLIST_COUNT) return emptyList()
    val seen = HashSet<Long>(records.size)
    return records.mapIndexedNotNull { index, entry ->
        val start = if (index == 0) PlaylistSchemaV2Prefix.length else 0
        entry.decodePlaylistRecord(start, seen)
    }
}

private fun String.decodePlaylistRecord(start: Int, seen: MutableSet<Long>): Playlist? {
    val idEnd = indexOf(PlaylistFieldSeparator, start)
    if (idEnd <= start) return null
    val id = decimalAt(start, idEnd) ?: return null
    if (id <= 0L || id in seen) return null
    val nameEnd = indexOf(PlaylistFieldSeparator, idEnd + 1)
    if (nameEnd < 0 || nameEnd - idEnd - 1 > MAX_PLAYLIST_ENCODED_NAME_CHARS) return null
    val idsEnd = indexOf(PlaylistFieldSeparator, nameEnd + 1)
    if (idsEnd < 0 || indexOf(PlaylistFieldSeparator, idsEnd + 1) >= 0) return null
    val name = substring(idEnd + 1, nameEnd).decodePlaylistField()?.let(::normalizePlaylistName) ?: return null
    if (name.isBlank() || name.length > MAX_PLAYLIST_NAME_CHARS) return null
    val ids = decodePlaylistSongIds(this, from = nameEnd + 1, until = idsEnd) ?: return null
    seen.add(id)
    return Playlist(id, name, ids, isSystem = length - idsEnd == 5 && endsWith("true"))
}

private fun deserializePlaylistsLegacy(value: String): List<Playlist> {
    return value.split(LegacyPlaylistRecordSeparator, limit = MAX_PLAYLIST_COUNT + 1)
        .takeIf { it.size <= MAX_PLAYLIST_COUNT }
        ?.mapNotNull { entry -> entry.toLegacyPlaylistOrNull() }
        ?.deduplicatePlaylistIds()
        .orEmpty()
}

private fun List<Playlist>.deduplicatePlaylistIds(): List<Playlist> {
    val seen = HashSet<Long>(size)
    return filter { seen.add(it.id) }
}

private fun String.toLegacyPlaylistOrNull(): Playlist? {
    val parts = split(LegacyPlaylistFieldSeparator, limit = 5)
    if (parts.size !in 3..4) return null
    val id = parts[0].toLongOrNull() ?: return null
    val normalizedName = normalizePlaylistName(parts[1])
    if (id <= 0L || normalizedName.isBlank() || normalizedName.length > MAX_PLAYLIST_NAME_CHARS) return null
    val songIds = decodePlaylistSongIds(parts[2], unique = true) ?: return null
    return Playlist(
        id = id,
        name = normalizedName,
        songIds = songIds,
        isSystem = parts.getOrNull(3)?.toBooleanStrictOrNull() ?: false,
    )
}

// Count even malformed fields toward the input cap without retaining every token.
private fun decodePlaylistSongIds(
    encoded: String,
    unique: Boolean = false,
    from: Int = 0,
    until: Int = encoded.length,
): List<Long>? {
    if (from == until) return emptyList()
    val seen = if (unique) HashSet<Long>() else null
    val ids = ArrayList<Long>()
    var start = from
    repeat(MAX_PLAYLIST_SONG_COUNT) {
        val end = encoded.indexOf(',', start).let { if (it < 0 || it > until) until else it }
        val id = encoded.decimalAt(start, end)
        if (id != null && id != 0L && seen?.add(id) != false) ids.add(id)
        if (end == until) return ids
        start = end + 1
    }
    return null
}

private fun String.decodePlaylistField(): String? {
    if (length > MAX_PLAYLIST_ENCODED_NAME_CHARS) return null
    return try {
        Base64.getUrlDecoder().decode(this).decodeToString(throwOnInvalidSequence = true)
            .takeIf { it.length <= MAX_PLAYLIST_NAME_CHARS }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: CharacterCodingException) {
        null
    }
}

private fun String.encodePlaylistField(): String {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(toByteArray(Charsets.UTF_8))
}

private const val MAX_PLAYLIST_SERIALIZED_CHARS = 4 * 1024 * 1024
internal const val MAX_PLAYLIST_COUNT = 2_048
internal const val MAX_PLAYLIST_SONG_COUNT = 100_000
internal const val MAX_PLAYLIST_NAME_CHARS = 4_096
private const val MAX_PLAYLIST_ENCODED_NAME_CHARS = 16 * 1024
private val VERSIONED_PREFIX_MARKER = Regex("(?i)^v\\d+:")
