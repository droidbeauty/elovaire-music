package elovaire.music.droidbeauty.app.data.playlists

import elovaire.music.droidbeauty.app.domain.model.Playlist

private val PlaylistWhitespaceRegex = Regex("\\s+")

internal data class PlaylistCreateResult(
    val playlists: List<Playlist>,
    val createdPlaylist: Playlist,
    val nextPlaylistId: Long,
)

internal fun normalizePlaylistName(name: String): String {
    val trimmed = name.trim()
    if ("  " !in trimmed && trimmed.none { it in '\t'..'\r' || it > '~' && !it.isLetterOrDigit() }) return trimmed
    return trimmed.replace(PlaylistWhitespaceRegex, " ")
}

internal fun normalizePlaylistSongIds(songIds: List<Long>): List<Long> {
    val seen = HashSet<Long>(songIds.size)
    return songIds.filterTo(ArrayList(songIds.size)) { it != 0L && seen.add(it) }
}

internal fun validPlaylistSongIds(songIds: List<Long>): List<Long> = if (0L in songIds) {
    songIds.filterTo(ArrayList(songIds.size)) { it != 0L }
} else songIds

internal fun distinctImportedPlaylists(
    existing: List<Playlist>,
    incoming: List<Playlist>,
): List<Playlist> {
    if (incoming.isEmpty()) return emptyList()
    val names = HashSet<String>()
    val collisions = HashSet<String>()
    val candidates = incoming.mapNotNull { source ->
        val name = normalizePlaylistName(source.name)
        if (name.isBlank()) return@mapNotNull null
        if (!names.add(name)) collisions.add(name)
        source.copy(
            name = name,
            songIds = source.songIds.filterNotTo(ArrayList(source.songIds.size)) { it == 0L },
            isSystem = false,
        )
    }
    if (candidates.isEmpty()) return emptyList()
    // Only a matching name can require hashing a potentially large track list.
    val knownKeys = hashSetOf<Pair<String, List<Long>>>()
    for (playlist in existing) {
        if (playlist.isSystem) continue
        val name = normalizePlaylistName(playlist.name)
        if (name !in names) continue
        collisions.add(name)
        val ids = playlist.songIds
        knownKeys += name to validPlaylistSongIds(ids)
    }
    if (collisions.isEmpty()) return candidates
    return candidates.filter { it.name !in collisions || knownKeys.add(it.name to it.songIds) }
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
            if (playlist.songIds.isEmpty()) {
                val ids = normalizePlaylistSongIds(songIds)
                return@replacePlaylist if (ids.isEmpty()) playlist else playlist.copy(songIds = ids)
            }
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
    return playlists.replacePlaylist(playlistId) { playlist ->
        if (playlist.isSystem) return@replacePlaylist playlist
        val normalizedIds = validPlaylistSongIds(songIds)
        if (playlist.songIds == normalizedIds) {
            playlist
        } else {
            playlist.copy(songIds = if (normalizedIds === songIds) songIds.toList() else normalizedIds)
        }
    }
}

internal fun deletePlaylistEntries(
    playlists: List<Playlist>,
    playlistIds: Set<Long>,
): List<Playlist>? {
    if (playlistIds.isEmpty()) return null
    val singleId = playlistIds.singleOrNull()
    fun selected(playlist: Playlist) = !playlist.isSystem &&
        (if (singleId == null) playlist.id in playlistIds else playlist.id == singleId)
    val first = playlists.indexOfFirst(::selected)
    if (first < 0) return null
    return ArrayList<Playlist>(playlists.size - 1).apply {
        addAll(playlists.subList(0, first))
        playlists.subList(first + 1, playlists.size).filterNotTo(this, ::selected)
    }
}

internal fun removeSongReferencesFromPlaylists(
    playlists: List<Playlist>,
    songIds: Set<Long>,
): List<Playlist>? {
    val validSongIds = if (0L in songIds) songIds - 0L else songIds
    if (validSongIds.isEmpty()) return null
    var updated: MutableList<Playlist>? = null
    playlists.forEachIndexed { index, playlist ->
        val ids = playlist.songIds
        val first = ids.indexOfFirst { it in validSongIds }
        if (first < 0) return@forEachIndexed
        val remaining = ArrayList<Long>(ids.size - 1).apply {
            addAll(ids.subList(0, first))
            ids.subList(first + 1, ids.size).filterNotTo(this) { it in validSongIds }
        }
        val result = updated ?: playlists.toMutableList().also { updated = it }
        result[index] = playlist.copy(songIds = remaining)
    }
    return updated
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
