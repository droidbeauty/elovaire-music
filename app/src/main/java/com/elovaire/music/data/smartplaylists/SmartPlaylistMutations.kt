package elovaire.music.droidbeauty.app.data.smartplaylists

import elovaire.music.droidbeauty.app.data.playlists.normalizePlaylistName

internal data class SmartPlaylistCreateResult(
    val playlists: List<SmartPlaylist>,
    val createdPlaylist: SmartPlaylist,
    val nextSmartPlaylistId: Long,
)

internal fun createSmartPlaylistEntry(
    playlists: List<SmartPlaylist>,
    name: String,
    nextSmartPlaylistId: Long,
    nowMs: Long,
): SmartPlaylistCreateResult? {
    val normalizedName = normalizePlaylistName(name)
    if (normalizedName.isBlank()) return null
    if (playlists.size >= MAX_SMART_PLAYLIST_COUNT &&
        playlists.count { !it.isBuiltIn } >= MAX_SMART_PLAYLIST_COUNT
    ) return null
    var candidate = nextSmartPlaylistId.coerceAtLeast(1L)
    if (playlists.any { it.id == candidate }) {
        val existingIds = playlists.mapTo(hashSetOf()) { it.id }
        while (candidate in existingIds) {
            candidate = if (candidate == Long.MAX_VALUE) 1L else candidate + 1L
        }
    }
    val created = SmartPlaylistDefaults.newUserPlaylist(candidate, nowMs).copy(name = normalizedName)
    return SmartPlaylistCreateResult(
        playlists = ArrayList<SmartPlaylist>(playlists.size + 1).apply {
            add(created)
            playlists.filterNotTo(this, SmartPlaylist::isBuiltIn)
        },
        createdPlaylist = created,
        nextSmartPlaylistId = if (candidate == Long.MAX_VALUE) 1L else candidate + 1L,
    )
}

internal fun updateSmartPlaylistEntry(
    playlists: List<SmartPlaylist>,
    playlist: SmartPlaylist,
    nowMs: Long,
): List<SmartPlaylist>? {
    if (playlist.id <= 0L || playlist.name.isBlank()) return null
    val updated = ArrayList<SmartPlaylist>(playlists.size)
    var replacement: SmartPlaylist? = null
    for (current in playlists) {
        if (current.isBuiltIn) continue
        if (current.id != playlist.id) {
            updated.add(current)
            continue
        }
        if (replacement == null) {
            replacement = playlist.copy(
                name = normalizePlaylistName(playlist.name),
                builtInType = null,
                updatedAtMs = nowMs,
            )
        }
        updated.add(replacement)
    }
    return updated.takeIf { replacement != null }
}

internal fun deleteSmartPlaylistEntries(
    playlists: List<SmartPlaylist>,
    ids: Set<Long>,
): List<SmartPlaylist>? {
    if (ids.isEmpty()) return null
    val singleId = ids.singleOrNull()
    var removed = false
    val updated = playlists.filterTo(ArrayList(playlists.size)) { playlist ->
        if (playlist.isBuiltIn) return@filterTo false
        val selected = if (singleId == null) playlist.id in ids else playlist.id == singleId
        if (selected) removed = true
        !selected
    }
    return updated.takeIf { removed }
}
