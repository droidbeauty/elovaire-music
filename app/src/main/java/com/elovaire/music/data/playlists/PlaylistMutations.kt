package elovaire.music.droidbeauty.app.data.playlists

import elovaire.music.droidbeauty.app.domain.model.Playlist
import java.util.Collections

private val PlaylistWhitespaceRegex = Regex("\\s+")

internal data class PlaylistCreateResult(
    val playlists: List<Playlist>,
    val createdPlaylist: Playlist,
    val nextPlaylistId: Long,
)

internal fun normalizePlaylistName(name: String): String {
    val trimmed = name.trim()
    if (trimmed.all { it in ' '..'~' } && "  " !in trimmed) return trimmed
    return trimmed.replace(PlaylistWhitespaceRegex, " ")
}

internal fun normalizePlaylistSongIds(songIds: List<Long>): List<Long> {
    val seen = LinkedHashSet<Long>(songIds.size)
    songIds.forEach { id ->
        if (id != 0L) {
            seen += id
        }
    }
    return seen.toList()
}

internal fun validPlaylistSongIds(songIds: List<Long>): List<Long> = if (0L in songIds) songIds.filterNot { it == 0L } else songIds

internal fun distinctImportedPlaylists(
    existing: List<Playlist>,
    incoming: List<Playlist>,
): List<Playlist> {
    if (incoming.isEmpty()) return emptyList()
    val candidates = incoming.mapNotNull { source ->
        val name = normalizePlaylistName(source.name)
        if (name.isBlank()) null else source.copy(
            name = name,
            songIds = source.songIds.filterNot { it == 0L },
            isSystem = false,
        )
    }
    if (candidates.isEmpty()) return emptyList()
    // Only a matching name can require hashing a potentially large track list.
    val names = candidates.mapTo(hashSetOf(), Playlist::name)
    val knownKeys = hashSetOf<Pair<String, List<Long>>>()
    for (playlist in existing) {
        if (playlist.isSystem) continue
        val name = normalizePlaylistName(playlist.name)
        if (name !in names) continue
        val ids = playlist.songIds
        knownKeys += name to validPlaylistSongIds(ids)
    }
    return candidates.filter { knownKeys.add(it.name to it.songIds) }
}

internal fun generatePlaylistId(
    existingIds: Set<Long>,
    initialCandidate: Long,
): Long {
    var candidate = initialCandidate.coerceAtLeast(1L)
    while (candidate in existingIds || candidate <= 0L) {
        candidate = if (candidate == Long.MAX_VALUE) 1L else candidate + 1L
    }
    return candidate
}

internal fun createPlaylistEntries(
    playlists: List<Playlist>,
    name: String,
    nextPlaylistId: Long,
): PlaylistCreateResult? {
    val normalizedName = normalizePlaylistName(name)
    if (normalizedName.isBlank() || normalizedName.length > MAX_PLAYLIST_NAME_CHARS) return null
    if (playlists.size >= MAX_PLAYLIST_COUNT && playlists.count { !it.isSystem } >= MAX_PLAYLIST_COUNT) return null
    val candidate = nextPlaylistId.coerceAtLeast(1L)
    val id = if (playlists.none { it.id == candidate }) candidate else {
        generatePlaylistId(playlists.mapTo(hashSetOf(), Playlist::id), candidate)
    }
    val createdPlaylist = Playlist(
        id = id,
        name = normalizedName,
    )
    return PlaylistCreateResult(
        playlists = listOf(createdPlaylist) + playlists,
        createdPlaylist = createdPlaylist,
        nextPlaylistId = if (createdPlaylist.id == Long.MAX_VALUE) 1L else createdPlaylist.id + 1L,
    )
}

internal fun addSongsToPlaylistEntries(
    playlists: List<Playlist>,
    playlistId: Long,
    songIds: List<Long>,
): List<Playlist>? {
    if (songIds.isEmpty()) return null
    return playlists.replacePlaylist(playlistId) { playlist ->
        if (playlist.isSystem) return@replacePlaylist playlist
        val added = if (songIds.size == 1) {
            val id = songIds.first()
            if (id == 0L || id in playlist.songIds) return@replacePlaylist playlist
            songIds
        } else {
            val pending = songIds.filterTo(linkedSetOf()) { it != 0L }
            for (id in playlist.songIds) {
                pending.remove(id)
                if (pending.isEmpty()) return@replacePlaylist playlist
            }
            pending
        }
        if (added.isEmpty()) playlist else playlist.copy(songIds = playlist.songIds + added)
    }
}

internal fun renamePlaylistEntry(
    playlists: List<Playlist>,
    playlistId: Long,
    name: String,
): List<Playlist>? {
    val normalizedName = normalizePlaylistName(name)
    if (normalizedName.isBlank() || normalizedName.length > MAX_PLAYLIST_NAME_CHARS) return null
    return playlists.replacePlaylist(playlistId) { playlist ->
        if (playlist.isSystem || playlist.name == normalizedName) {
            playlist
        } else {
            playlist.copy(name = normalizedName)
        }
    }
}

internal fun updatePlaylistSongIdsEntry(
    playlists: List<Playlist>,
    playlistId: Long,
    songIds: List<Long>,
): List<Playlist>? {
    val normalizedIds = validPlaylistSongIds(songIds)
    return playlists.replacePlaylist(playlistId) { playlist ->
        if (playlist.isSystem || playlist.songIds == normalizedIds) {
            playlist
        } else {
            playlist.copy(songIds = normalizedIds.toList())
        }
    }
}

internal fun deletePlaylistEntries(
    playlists: List<Playlist>,
    playlistIds: Set<Long>,
): List<Playlist>? {
    if (playlistIds.isEmpty()) return null
    val updated = playlists.filterNot { playlist ->
        playlist.id in playlistIds && !playlist.isSystem
    }
    return updated.takeIf { it != playlists }
}

internal fun removeSongReferencesFromPlaylists(
    playlists: List<Playlist>,
    songIds: Set<Long>,
): List<Playlist>? {
    val validSongIds = songIds.filterTo(hashSetOf()) { it != 0L }
    if (validSongIds.isEmpty()) return null
    var changed = false
    val updated = playlists.map { playlist ->
        if (Collections.disjoint(validSongIds, playlist.songIds)) {
            playlist
        } else {
            changed = true
            playlist.copy(songIds = playlist.songIds.filterNot { it in validSongIds })
        }
    }
    return updated.takeIf { changed }
}

private inline fun List<Playlist>.replacePlaylist(
    playlistId: Long,
    transform: (Playlist) -> Playlist,
): List<Playlist>? {
    val index = indexOfFirst { it.id == playlistId }
    if (index < 0) return null
    val current = this[index]
    val replacement = transform(current)
    if (replacement == current) return null
    return toMutableList().apply { set(index, replacement) }
}
