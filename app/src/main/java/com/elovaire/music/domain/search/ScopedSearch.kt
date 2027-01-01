package elovaire.music.droidbeauty.app.domain.search

import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song

internal data class SearchablePlaylist(
    val playlist: Playlist,
    val normalizedName: String = normalizeSearchName(playlist.name),
)

internal data class SearchablePickerArtist<T>(
    val value: T,
    val normalizedName: String,
    val normalizedComposite: String,
    val songCount: Int,
)

internal fun searchSongsForPicker(
    songs: List<Song>,
    rawQuery: String,
    preserveInputOrderWhenBlank: Boolean = true,
): List<Song> {
    return searchSongsForPicker(
        songs = songs,
        query = NormalizedSearchQuery.from(rawQuery),
        preserveInputOrderWhenBlank = preserveInputOrderWhenBlank,
    )
}

internal fun searchSongsForPicker(
    songs: List<Song>,
    query: NormalizedSearchQuery,
    preserveInputOrderWhenBlank: Boolean = true,
): List<Song> {
    if (query.value.isBlank()) {
        if (preserveInputOrderWhenBlank) return songs
        val index = buildPickerSongSearchIndex(songs)
        index.sortWith(searchableSongComparator(SearchSortMode.Title))
        return index.map(SearchableSong::song)
    }

    return searchIndexedSongsForPicker(buildPickerSongSearchIndex(songs), query)
}

internal fun searchIndexedSongsForPicker(
    songs: List<SearchableSong>,
    query: NormalizedSearchQuery,
): List<Song> {
    if (query.isBlank) return songs.map(SearchableSong::song)
    return sortRankedSongs(
        ranked = songs.rankMatching(
            query = query,
            normalizedTitle = SearchableSong::normalizedTitle,
            normalizedArtist = SearchableSong::normalizedArtist,
            normalizedAlbum = SearchableSong::normalizedAlbum,
            normalizedComposite = SearchableSong::normalizedComposite,
            normalizedAlbumArtist = SearchableSong::normalizedAlbumArtist,
        ),
        sortMode = SearchSortMode.Title,
    )
}

internal fun searchAlbumsForPicker(
    albums: List<Album>,
    rawQuery: String,
): List<Album> {
    return searchAlbumsForPicker(
        albums = albums,
        query = NormalizedSearchQuery.from(rawQuery),
    )
}

internal fun searchAlbumsForPicker(
    albums: List<Album>,
    query: NormalizedSearchQuery,
): List<Album> {
    if (query.value.isBlank()) return albums
    return searchIndexedAlbumsForPicker(
        albums = albums.map(Album::toSearchableAlbum),
        query = query,
    )
}

internal fun searchIndexedAlbumsForPicker(
    albums: List<SearchableAlbum>,
    query: NormalizedSearchQuery,
): List<Album> {
    if (query.value.isBlank()) return albums.map(SearchableAlbum::album)

    return sortRankedAlbums(
        albums.rankMatching(
            query = query,
            normalizedTitle = SearchableAlbum::normalizedTitle,
            normalizedArtist = SearchableAlbum::normalizedArtist,
            normalizedComposite = SearchableAlbum::normalizedComposite,
        ),
    )
}

internal fun searchPlaylists(
    playlists: List<Playlist>,
    rawQuery: String,
): List<Playlist> {
    return searchPlaylists(
        playlists = playlists,
        query = NormalizedSearchQuery.from(rawQuery),
    )
}

internal fun searchPlaylists(
    playlists: List<Playlist>,
    query: NormalizedSearchQuery,
): List<Playlist> {
    if (query.value.isBlank()) return playlists
    return searchIndexedPlaylists(
        playlists = playlists.map { SearchablePlaylist(it) },
        query = query,
    )
}

internal fun searchIndexedPlaylists(
    playlists: List<SearchablePlaylist>,
    query: NormalizedSearchQuery,
): List<Playlist> {
    if (query.value.isBlank()) return playlists.map(SearchablePlaylist::playlist)

    val ranked = playlists
        .rankMatching(
            query = query,
            normalizedTitle = SearchablePlaylist::normalizedName,
            normalizedArtist = { "" },
            normalizedComposite = SearchablePlaylist::normalizedName,
        )
    ranked.sortWith { a, b ->
        var order = b.score.compareTo(a.score)
        if (order == 0) order = a.value.normalizedName.compareTo(b.value.normalizedName)
        if (order == 0) order = a.value.playlist.id.compareTo(b.value.playlist.id)
        order
    }
    return ranked.map { it.value.playlist }
}

internal fun <T> buildPickerArtistSearchIndex(
    artists: List<T>,
    name: (T) -> String,
    songs: (T) -> List<Song>,
    songCount: (T) -> Int,
): List<SearchablePickerArtist<T>> = artists.map { artist ->
    val normalizedName = normalizeSearchName(name(artist))
    val normalizedComposite = buildString {
        append(normalizedName)
        var albums: MutableSet<String>? = null
        var previous: String? = null
        for (song in songs(artist)) {
            val album = song.album
            if (album == previous) continue
            if (previous != null) {
                val seen = albums ?: hashSetOf(previous).also { albums = it }
                if (!seen.add(album)) continue
            }
            previous = album
            val title = normalizeSearchName(album)
            if (title.isNotEmpty()) {
                if (isNotEmpty()) append(' ')
                append(title)
            }
        }
    }
    SearchablePickerArtist(
        value = artist,
        normalizedName = normalizedName,
        normalizedComposite = normalizedComposite,
        songCount = songCount(artist),
    )
}

internal fun <T> searchIndexedArtistsForPicker(
    artists: List<SearchablePickerArtist<T>>,
    query: NormalizedSearchQuery,
    name: (T) -> String,
): List<T> {
    if (query.value.isBlank()) return artists.map(SearchablePickerArtist<T>::value)
    val ranked = artists
        .rankMatching(
            query = query,
            normalizedTitle = { it.normalizedName },
            normalizedArtist = { "" },
            normalizedComposite = { it.normalizedComposite },
        )
    ranked.sortWith { a, b ->
        var order = b.score.compareTo(a.score)
        if (order == 0) order = a.value.normalizedName.compareTo(b.value.normalizedName)
        if (order == 0) order = b.value.songCount.compareTo(a.value.songCount)
        if (order == 0) order = name(a.value.value).compareTo(name(b.value.value))
        order
    }
    return ranked.map { it.value.value }
}
