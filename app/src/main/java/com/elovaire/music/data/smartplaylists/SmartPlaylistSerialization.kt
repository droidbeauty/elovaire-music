package elovaire.music.droidbeauty.app.data.smartplaylists

import java.nio.charset.CharacterCodingException
import java.util.Base64
import kotlin.enums.enumEntries

private const val Prefix = "v1:"
private const val RecordSeparator = "\u001E"
private const val FieldSeparator = "\u001F"
private const val ListSeparator = "\u001D"

internal fun serializeSmartPlaylists(playlists: List<SmartPlaylist>): String {
    return buildString {
        append(Prefix)
        for (playlist in playlists) {
            if (playlist.isBuiltIn) continue
            if (length > Prefix.length) append(RecordSeparator)
            append(playlist.id).append(FieldSeparator)
            append(playlist.name.smartEncode()).append(FieldSeparator)
            append(playlist.matchMode.name).append(FieldSeparator)
            val rules = buildString {
                playlist.rules.forEachIndexed { index, rule ->
                    if (index > 0) append(ListSeparator)
                    appendRule(rule)
                }
            }
            append(rules.smartEncode()).append(FieldSeparator)
            append(playlist.sort.field.name).append(FieldSeparator)
            append(playlist.sort.direction.name).append(FieldSeparator)
            playlist.limit?.let { append(it) }
            append(FieldSeparator).append(playlist.createdAtMs).append(FieldSeparator).append(playlist.updatedAtMs)
        }
    }
}

internal fun deserializeSmartPlaylists(value: String?): List<SmartPlaylist> {
    val raw = value?.removePrefix("\uFEFF")?.takeIf { it.isNotBlank() } ?: return emptyList()
    if (raw.length > MAX_SMART_PLAYLIST_SERIALIZED_CHARS) return emptyList()
    val versioned = raw.startsWith(Prefix)
    if (!versioned && VERSIONED_PREFIX_MARKER.containsMatchIn(raw)) return emptyList()
    val body = if (versioned) raw.removePrefix(Prefix) else raw
    return body.takeIf { it.isNotBlank() }
        ?.split(RecordSeparator, limit = MAX_SMART_PLAYLIST_COUNT + 1)
        ?.takeIf { it.size <= MAX_SMART_PLAYLIST_COUNT }
        ?.mapNotNull { deserializeSmartPlaylist(it, allowLegacySort = !versioned) }
        ?.distinctBy(SmartPlaylist::id)
        .orEmpty()
}

private fun deserializeSmartPlaylist(entry: String, allowLegacySort: Boolean): SmartPlaylist? {
    val parts = entry.split(FieldSeparator, limit = 10)
    if (parts.size != 9) return null
    val id = parts[0].toLongOrNull()?.takeIf { it > 0L } ?: return null
    val name = parts[1].smartDecode()?.trim()?.takeIf {
        it.isNotBlank() && it.length <= MAX_SMART_PLAYLIST_NAME_CHARS
    } ?: return null
    val matchMode = parts[2].enumValueOrNull<SmartPlaylistMatchMode>() ?: return null
    val encodedRules = parts[3].smartDecode(MAX_RULE_BLOCK_CHARS) ?: return null
    val rules = if (encodedRules.isEmpty()) {
        emptyList()
    } else {
        encodedRules.split(ListSeparator, limit = MAX_SMART_PLAYLIST_RULE_COUNT + 1)
            .takeIf { it.size <= MAX_SMART_PLAYLIST_RULE_COUNT }
            ?.map { deserializeRule(it) ?: return null }
            ?: return null
    }
    val sortField = (
        parts[4].enumValueOrNull<SmartPlaylistSortField>()
            ?: if (allowLegacySort) legacySortField(parts[4]) else null
        ) ?: return null
    val sortDirection = parts[5].enumValueOrNull<SortDirection>() ?: return null
    val limitText = parts[6]
    val limit = when {
        limitText.isBlank() -> null
        else -> limitText.toIntOrNull()?.takeIf { it in 1..MAX_SMART_PLAYLIST_RESULT_LIMIT }
            ?: return null
    }
    return SmartPlaylist(
        id = id,
        name = name,
        matchMode = matchMode,
        rules = rules,
        sort = SmartPlaylistSort(sortField, sortDirection),
        limit = limit,
        createdAtMs = parts[7].toLongOrNull()?.takeIf { it >= 0L } ?: return null,
        updatedAtMs = parts[8].toLongOrNull()?.takeIf { it >= 0L } ?: return null,
    )
}

private fun StringBuilder.appendRule(rule: SmartPlaylistRule) {
    when (rule) {
        is SmartPlaylistRule.TitleContains -> append("title:").append(rule.query.smartEncode()).append(':').append(rule.negate)
        is SmartPlaylistRule.ArtistContains -> append("artist:").append(rule.query.smartEncode()).append(':').append(rule.negate)
        is SmartPlaylistRule.AlbumContains -> append("album:").append(rule.query.smartEncode()).append(':').append(rule.negate)
        is SmartPlaylistRule.GenreMatches -> append("genre:").append(rule.query.smartEncode()).append(':').append(rule.mode.name)
        is SmartPlaylistRule.FavoriteIs -> append("favorite:").append(rule.favorite)
        is SmartPlaylistRule.DurationBetween -> {
            append("duration:")
            rule.minMs?.let { append(it) }
            append(':')
            rule.maxMs?.let { append(it) }
        }
        is SmartPlaylistRule.PlayCount -> append("play_count:").append(rule.operator.name).append(':').append(rule.value)
        is SmartPlaylistRule.FileFormatIs -> append("format:").append(rule.extension.smartEncode())
        is SmartPlaylistRule.FolderContains -> append("folder:").append(rule.query.smartEncode())
    }
}

private fun deserializeRule(value: String): SmartPlaylistRule? {
    val first = value.indexOf(':')
    if (first <= 0) return null
    val kind = value.substring(0, first)
    val second = value.indexOf(':', first + 1)
    if (second < 0) return singleArgumentRule(kind, value.substring(first + 1))
    if (value.indexOf(':', second + 1) >= 0) return null
    val argument = value.substring(first + 1, second)
    val option = value.substring(second + 1)
    return when (kind) {
        "title", "artist", "album" -> {
            val query = argument.smartDecode() ?: return null
            val negate = option.toBooleanStrictOrNull() ?: return null
            when (kind) {
                "title" -> SmartPlaylistRule.TitleContains(query, negate)
                "artist" -> SmartPlaylistRule.ArtistContains(query, negate)
                else -> SmartPlaylistRule.AlbumContains(query, negate)
            }
        }
        "genre" -> {
            val query = argument.smartDecode()?.takeIf(String::isNotBlank) ?: return null
            val mode = option.enumValueOrNull<TextRuleMode>() ?: return null
            SmartPlaylistRule.GenreMatches(query, mode)
        }
        "duration" -> deserializeDurationRule(argument, option)
        "play_count" -> {
            val operator = argument.enumValueOrNull<NumericOperator>() ?: return null
            val count = option.toIntOrNull()?.takeIf { it in 0..MAX_SMART_PLAYLIST_PLAY_COUNT } ?: return null
            SmartPlaylistRule.PlayCount(operator, count)
        }
        else -> null
    }
}

private fun singleArgumentRule(kind: String, argument: String): SmartPlaylistRule? = when (kind) {
    "favorite" -> argument.toBooleanStrictOrNull()?.let { SmartPlaylistRule.FavoriteIs(it) }
    "format" -> argument.smartDecode()?.takeIf(String::isNotBlank)?.let { SmartPlaylistRule.FileFormatIs(it) }
    "folder" -> argument.smartDecode()?.takeIf(String::isNotBlank)?.let { SmartPlaylistRule.FolderContains(it) }
    else -> null
}

private fun deserializeDurationRule(minText: String, maxText: String): SmartPlaylistRule? {
    val min = minText.toNonNegativeLongOrNull() ?: if (minText.isBlank()) null else return null
    val max = maxText.toNonNegativeLongOrNull() ?: if (maxText.isBlank()) null else return null
    if (min != null && max != null && min > max) return null
    return SmartPlaylistRule.DurationBetween(min, max)
}

private val smartEncoder = Base64.getUrlEncoder().withoutPadding()

private fun String.smartEncode(): String {
    return smartEncoder.encodeToString(toByteArray(Charsets.UTF_8))
}

private fun String.smartDecode(maxChars: Int = MAX_SMART_PLAYLIST_TEXT_CHARS): String? {
    if (length > maxChars * 4) return null
    return try {
        Base64.getUrlDecoder().decode(this).decodeToString(throwOnInvalidSequence = true)
            .takeIf { it.length <= maxChars }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: CharacterCodingException) {
        null
    }
}

private fun String.toNonNegativeLongOrNull(): Long? = toLongOrNull()?.takeIf { it >= 0L }

private inline fun <reified T : Enum<T>> String?.enumValueOrNull(): T? {
    return this?.let { value -> enumEntries<T>().firstOrNull { it.name == value } }
}

private fun legacySortField(value: String?): SmartPlaylistSortField? {
    return when (value) {
        "RecentlyPlayed" -> SmartPlaylistSortField.PlayCount
        else -> null
    }
}

private const val MAX_SMART_PLAYLIST_SERIALIZED_CHARS = 4 * 1024 * 1024
internal const val MAX_SMART_PLAYLIST_COUNT = 2_048
private const val MAX_SMART_PLAYLIST_NAME_CHARS = 512
private const val MAX_SMART_PLAYLIST_RULE_COUNT = 64
private const val MAX_SMART_PLAYLIST_TEXT_CHARS = 4_096
// The outer field contains up to 64 independently encoded queries plus rule syntax.
private const val MAX_RULE_BLOCK_CHARS = MAX_SMART_PLAYLIST_RULE_COUNT * (MAX_SMART_PLAYLIST_TEXT_CHARS * 4 + 64)
private const val MAX_SMART_PLAYLIST_RESULT_LIMIT = 100_000
private const val MAX_SMART_PLAYLIST_PLAY_COUNT = 1_000_000_000
private val VERSIONED_PREFIX_MARKER = Regex("(?i)^v\\d+:")
