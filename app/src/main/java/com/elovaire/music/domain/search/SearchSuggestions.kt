package elovaire.music.droidbeauty.app.domain.search

import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Song

private const val SUGGESTION_LIMIT = 6

private class SuggestedAlbumCandidate(
    val searchableAlbum: SearchableAlbum,
    val playRank: Long,
    val isRecent: Boolean,
)

internal fun buildSuggestedAlbums(
    albums: List<SearchableAlbum>,
    albumPlayCounts: Map<Long, Int>,
    recentAlbumIds: List<Long>,
): List<Album> {
    val recentAlbumIdSet = recentAlbumIds.toHashSet()
    val hasCounts = albumPlayCounts.isNotEmpty()
    val hasRecents = recentAlbumIdSet.isNotEmpty()
    val best = ArrayList<SuggestedAlbumCandidate>(SUGGESTION_LIMIT)
    albums.forEach { album ->
        val id = album.album.id
        val count = if (hasCounts) albumPlayCounts[id] ?: 0 else 0
        if (count < 0) return@forEach
        val rank = if (count == 0) Long.MAX_VALUE else count.toLong()
        if (best.size == SUGGESTION_LIMIT && rank > best.last().playRank) return@forEach
        val recent = hasRecents && id in recentAlbumIdSet
        var position = best.size
        while (position > 0 && compareSuggestedAlbum(album, rank, recent, best[position - 1]) < 0) {
            position--
        }
        if (position == SUGGESTION_LIMIT) return@forEach
        val existing = best.indexOfFirst { it.searchableAlbum.album.id == id }
        if (existing >= 0) {
            if (existing < position) return@forEach
            best.removeAt(existing)
        } else if (best.size == SUGGESTION_LIMIT) {
            best.removeAt(best.lastIndex)
        }
        best.add(position, SuggestedAlbumCandidate(album, rank, recent))
    }
    return best.map { it.searchableAlbum.album }
}

private fun compareSuggestedAlbum(
    album: SearchableAlbum,
    playRank: Long,
    isRecent: Boolean,
    other: SuggestedAlbumCandidate,
): Int {
    val byPlayCount = playRank.compareTo(other.playRank)
    if (byPlayCount != 0) return byPlayCount
    val byRecent = isRecent.compareTo(other.isRecent)
    if (byRecent != 0) return byRecent
    val byArtist = album.normalizedArtist.compareTo(other.searchableAlbum.normalizedArtist)
    if (byArtist != 0) return byArtist
    return album.normalizedTitle.compareTo(other.searchableAlbum.normalizedTitle)
}

internal fun List<Song>.playbackSourceLabel(fallbackAlbum: String): String {
    var albumName: String? = null
    forEach { song ->
        val candidate = song.album.takeIf(String::isNotBlank) ?: return@forEach
        if (albumName != null && albumName != candidate) return elovaire.music.droidbeauty.app.domain.model.SEARCH_PLAYBACK_SOURCE
        albumName = candidate
    }
    return albumName ?: fallbackAlbum
}
