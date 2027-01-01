package elovaire.music.droidbeauty.app.data.playback.library

import androidx.media3.common.MediaItem
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.data.settings.MediaLibraryUserDataReader
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.data.playback.AudiobookPlaybackContext
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.domain.model.UNKNOWN_ARTIST_PLAYBACK_SOURCE
import elovaire.music.droidbeauty.app.domain.model.UNKNOWN_GENRE_PLAYBACK_SOURCE
import elovaire.music.droidbeauty.app.domain.model.ALL_SONGS_PLAYBACK_SOURCE
import elovaire.music.droidbeauty.app.domain.model.SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX
import elovaire.music.droidbeauty.app.domain.model.SONG_BUCKET_PLAYBACK_SOURCE_PREFIX
import elovaire.music.droidbeauty.app.domain.search.NormalizedSearchQuery
import elovaire.music.droidbeauty.app.domain.search.SearchableAlbum
import elovaire.music.droidbeauty.app.domain.search.SearchableAudiobook
import elovaire.music.droidbeauty.app.domain.search.SearchablePlaylist
import elovaire.music.droidbeauty.app.domain.search.SearchableSong
import elovaire.music.droidbeauty.app.domain.search.SearchablePickerArtist
import elovaire.music.droidbeauty.app.domain.search.buildPickerArtistSearchIndex
import elovaire.music.droidbeauty.app.domain.search.searchIndexedArtistsForPicker
import elovaire.music.droidbeauty.app.domain.search.searchIndexedAlbumsForPicker
import elovaire.music.droidbeauty.app.domain.search.searchIndexedPlaylists
import elovaire.music.droidbeauty.app.domain.search.searchIndexedSongsForPicker
import elovaire.music.droidbeauty.app.domain.search.toSearchableAlbum
import elovaire.music.droidbeauty.app.domain.search.toSearchableAudiobook
import elovaire.music.droidbeauty.app.domain.search.buildPickerSongSearchIndex
import java.util.Locale

private inline fun sortedDistinctNames(songs: List<Song>, name: (Song) -> String): List<String> {
    val names = LinkedHashSet<String>()
    var last: String? = null
    for (song in songs) {
        val label = name(song)
        if (label != last) names.add(label)
        last = label
    }
    val rows = names.mapTo(ArrayList(names.size)) { it to it.lowercase(Locale.ROOT) }
    rows.sortBy { it.second }
    return rows.map { it.first }
}

private const val SYMBOL_BUCKET = "#"
private val letterBuckets = ('A'..'Z').map(Char::toString)
private val bucketLabelComparator = compareBy<String> { if (it == SYMBOL_BUCKET) "ZZ" else it }

private fun bucketKey(label: String): String {
    val first = label.firstOrNull { !it.isWhitespace() }?.uppercaseChar() ?: return SYMBOL_BUCKET
    return if (first in 'A'..'Z') letterBuckets[first - 'A'] else SYMBOL_BUCKET
}

private fun sortedBucketLabels(labels: Collection<String>): List<String> =
    labels.sortedWith(bucketLabelComparator)

internal data class BrowserSearchScope(val controller: androidx.media3.session.MediaSession.ControllerInfo, val generation: Long)

internal class RankedSearch(
    private val ids: List<String>,
    val isCurrent: () -> Boolean,
    private val item: (String) -> MediaItem?,
) {
    val count = minOf(ids.size, MediaLibraryRequestPolicy.MAX_SEARCH_RESULT_ITEMS)
    val cacheable = ids.sumOf { it.length.toLong() } <= 2_000_000L

    fun page(offset: Int, limit: Int): List<MediaItem> {
        if (offset !in 0 until count || limit <= 0 || !isCurrent()) return emptyList()
        return ids.subList(offset, offset + minOf(limit, count - offset)).mapNotNull(item)
    }
}

internal interface MediaLibraryBrowser {
    fun childrenOf(id: ElovaireMediaId): List<MediaItem>
    fun childrenOfPage(id: ElovaireMediaId, page: Int, pageSize: Int): List<MediaItem> {
        val items = childrenOf(id)
        val from = page.toLong() * pageSize.toLong()
        if (page < 0 || pageSize <= 0 || from >= items.size) return emptyList()
        val to = (from + pageSize.toLong()).coerceAtMost(items.size.toLong())
        return items.subList(from.toInt(), to.toInt())
    }
    fun item(mediaId: String): MediaItem?
    fun search(query: String, limit: Int = 50): List<MediaItem>

    fun rankedSearch(query: String, scope: BrowserSearchScope? = null): RankedSearch
}

internal interface MediaLibraryCommandResolver {
    fun resolvePlayableQueue(mediaId: String): ResolvedPlayableQueue?
    fun resolveSearchQueue(query: String): ResolvedPlayableQueue?
    fun defaultPlayableQueue(): ResolvedPlayableQueue?
    fun resumptionQueue(): ResolvedPlayableQueue?
}

internal class ElovaireMediaTree(
    private val libraryRepository: LibraryReader,
    private val preferenceStore: MediaLibraryUserDataReader,
    private val language: () -> AppLanguage = { AppLanguage.English },
) : MediaCatalogPort {
    private val snapshotCache = MediaTreeSnapshotCache()

    fun onMemoryPressure(pressure: MemoryPressure) {
        if (pressure != MemoryPressure.Normal) snapshotCache.clear()
    }

    fun rootChildren(): List<MediaItem> = rootChildren(snapshot())

    private fun rootChildren(snapshot: MediaTreeSnapshot): List<MediaItem> {
        return when {
            !snapshot.permissionGranted -> listOf(ElovaireMediaItems.permissionRequiredInfo(language()))
            snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty() -> listOf(ElovaireMediaItems.emptyLibraryInfo(language()))
            else -> listOf(
                ElovaireMediaItems.recentlyAddedRoot(language()),
                ElovaireMediaItems.favoritesRoot(language()),
                ElovaireMediaItems.audiobooksRoot(language()).takeIf { snapshot.audiobooks.isNotEmpty() },
                ElovaireMediaItems.albumsRoot(language()),
                ElovaireMediaItems.artistsRoot(language()),
                ElovaireMediaItems.genresRoot(language()).takeIf { snapshot.hasUsefulGenres() },
                ElovaireMediaItems.playlistsRoot(language()),
                ElovaireMediaItems.songsRoot(language()),
            ).filterNotNull()
        }
    }

    override fun childrenOf(id: ElovaireMediaId): List<MediaItem> =
        childrenOfPage(id, page = 0, pageSize = Int.MAX_VALUE)

    override fun childrenOfPage(
        id: ElovaireMediaId,
        page: Int,
        pageSize: Int,
    ): List<MediaItem> {
        if (page < 0 || pageSize <= 0) return emptyList()
        val snapshot = snapshot()
        if (id == ElovaireMediaId.Root) return pageWindow(rootChildren(snapshot), page, pageSize)
        if (!snapshot.permissionGranted || (snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty())) return emptyList()
        return when (id) {
            ElovaireMediaId.Songs -> bucketIfLargePage(
                parent = BUCKET_PARENT_SONGS,
                rowCount = snapshot.songs.size,
                rows = snapshot::songsByTitle,
                bucketKeys = snapshot::songBucketKeys,
                item = { ElovaireMediaItems.song(it, language()) },
                page = page,
                pageSize = pageSize,
            )
            ElovaireMediaId.Albums -> bucketIfLargePage(
                parent = BUCKET_PARENT_ALBUMS,
                rowCount = snapshot.albums.size,
                rows = snapshot::albumsByTitle,
                bucketKeys = snapshot::albumBucketKeys,
                item = { ElovaireMediaItems.album(it, language()) },
                page = page,
                pageSize = pageSize,
            )
            ElovaireMediaId.Artists -> bucketIfLargePage(
                parent = BUCKET_PARENT_ARTISTS,
                rowCount = snapshot.artistNames().size,
                rows = snapshot::artistNames,
                bucketKeys = snapshot::artistBucketKeys,
                item = { ElovaireMediaItems.artist(it, language()) },
                page = page,
                pageSize = pageSize,
            )
            ElovaireMediaId.Genres -> pageWindow(snapshot.genreNames(), page, pageSize)
                .map { ElovaireMediaItems.genre(it, language()) }
            ElovaireMediaId.Playlists -> pageWindow(snapshot.nonEmptyPlaylistsByName(), page, pageSize)
                .map(ElovaireMediaItems::playlist)
            ElovaireMediaId.Favorites -> pageWindow(snapshot.favoriteSongsByTitle(), page, pageSize)
                .map { ElovaireMediaItems.song(it, language()) }
            ElovaireMediaId.RecentlyAdded -> pageWindow(snapshot.recentlyAddedSongs(), page, pageSize)
                .map { ElovaireMediaItems.song(it, language()) }
            ElovaireMediaId.Audiobooks -> pageWindow(snapshot.audiobooks, page, pageSize)
                .map { ElovaireMediaItems.audiobook(it, language()) }
            is ElovaireMediaId.Album -> pageWindow(snapshot.album(id.albumId)?.songs.orEmpty(), page, pageSize)
                .map { ElovaireMediaItems.song(it, language()) }
            is ElovaireMediaId.Artist -> pageWindow(
                snapshot.songsForArtistInContext(ElovaireMediaIds.decodeName(id.encodedName)),
                page,
                pageSize,
            ).map { ElovaireMediaItems.song(it, language()) }
            is ElovaireMediaId.Genre -> pageWindow(
                snapshot.songsForGenreInContext(ElovaireMediaIds.decodeName(id.encodedName)),
                page,
                pageSize,
            ).map { ElovaireMediaItems.song(it, language()) }
            is ElovaireMediaId.Playlist -> pageWindow(snapshot.playlistSongs(id.playlistId), page, pageSize)
                .map { snapshot.mediaItem(it, language()) }
            is ElovaireMediaId.Audiobook -> pageWindow(snapshot.audiobook(id.stableKey)?.parts.orEmpty(), page, pageSize)
                .map { part -> ElovaireMediaItems.audiobookPart(part.song, language()) }
            is ElovaireMediaId.Bucket -> bucketChildrenPage(id, snapshot, page, pageSize)
            else -> emptyList()
        }
    }

    override fun item(mediaId: String): MediaItem? {
        val parsed = ElovaireMediaIds.parse(mediaId) ?: return null
        val snapshot = snapshot()
        if (!snapshot.permissionGranted) {
            return when (parsed) {
                ElovaireMediaId.Root -> ElovaireMediaItems.root()
                ElovaireMediaId.PermissionRequired -> ElovaireMediaItems.permissionRequiredInfo(language())
                else -> null
            }
        }
        return when (parsed) {
            ElovaireMediaId.Root -> ElovaireMediaItems.root()
            ElovaireMediaId.PermissionRequired -> ElovaireMediaItems.permissionRequiredInfo(language())
            ElovaireMediaId.EmptyLibrary -> ElovaireMediaItems.emptyLibraryInfo(language())
            ElovaireMediaId.Songs -> ElovaireMediaItems.songsRoot(language())
            ElovaireMediaId.Albums -> ElovaireMediaItems.albumsRoot(language())
            ElovaireMediaId.Artists -> ElovaireMediaItems.artistsRoot(language())
            ElovaireMediaId.Genres -> ElovaireMediaItems.genresRoot(language())
            ElovaireMediaId.Playlists -> ElovaireMediaItems.playlistsRoot(language())
            ElovaireMediaId.Favorites -> ElovaireMediaItems.favoritesRoot(language())
            ElovaireMediaId.RecentlyAdded -> ElovaireMediaItems.recentlyAddedRoot(language())
            ElovaireMediaId.Audiobooks -> ElovaireMediaItems.audiobooksRoot(language())
            is ElovaireMediaId.Song -> snapshot.playableSong(parsed.songId)
                ?.let { song -> if (song.mediaKind == AudioMediaKind.Audiobook) ElovaireMediaItems.audiobookPart(song, language()) else ElovaireMediaItems.song(song, language()) }
            is ElovaireMediaId.Album -> snapshot.album(parsed.albumId)
                ?.let { ElovaireMediaItems.album(it, language()) }
            is ElovaireMediaId.Artist -> ElovaireMediaIds.decodeName(parsed.encodedName)
                .takeIf { snapshot.songsForArtist(it).isNotEmpty() }
                ?.let { ElovaireMediaItems.artist(it, language()) }
            is ElovaireMediaId.Genre -> ElovaireMediaIds.decodeName(parsed.encodedName)
                .takeIf { snapshot.songsForGenre(it).isNotEmpty() }
                ?.let { ElovaireMediaItems.genre(it, language()) }
            is ElovaireMediaId.Playlist -> snapshot.playlist(parsed.playlistId)
                ?.let(ElovaireMediaItems::playlist)
            is ElovaireMediaId.Audiobook -> snapshot.audiobook(parsed.stableKey)
                ?.let { ElovaireMediaItems.audiobook(it, language()) }
            is ElovaireMediaId.Bucket -> {
                val keys = when (parsed.parent) {
                    BUCKET_PARENT_SONGS -> snapshot.songBucketKeys()
                    BUCKET_PARENT_ALBUMS -> snapshot.albumBucketKeys()
                    BUCKET_PARENT_ARTISTS -> snapshot.artistBucketKeys()
                    else -> return null
                }
                if (parsed.key in keys) ElovaireMediaItems.bucket(parsed.parent, parsed.key) else null
            }
        }
    }

    override fun resolvePlayableQueue(mediaId: String): ResolvedPlayableQueue? {
        val parsed = ElovaireMediaIds.parse(mediaId) ?: return null
        val snapshot = snapshot()
        if (!snapshot.permissionGranted || snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty()) return null
        return when (parsed) {
            ElovaireMediaId.Songs -> snapshot.songsByTitle().toQueue(ALL_SONGS_PLAYBACK_SOURCE)
            ElovaireMediaId.Favorites -> snapshot.favoriteSongsByTitle().toQueue(SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX + BuiltInSmartPlaylistType.Favorites.name)
            ElovaireMediaId.RecentlyAdded -> snapshot.recentlyAddedSongs().toQueue(SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX + BuiltInSmartPlaylistType.RecentlyAdded.name)
            is ElovaireMediaId.Song -> songQueue(snapshot, parsed)
            is ElovaireMediaId.Album -> {
                val album = snapshot.album(parsed.albumId) ?: return null
                album.songs.toQueue(album.title)
            }
            is ElovaireMediaId.Artist -> {
                val artist = ElovaireMediaIds.decodeName(parsed.encodedName)
                snapshot.songsForArtistInContext(artist)
                    .toQueue(if (artist == "Unknown Artist") UNKNOWN_ARTIST_PLAYBACK_SOURCE else artist)
            }
            is ElovaireMediaId.Genre -> {
                val genre = ElovaireMediaIds.decodeName(parsed.encodedName)
                snapshot.songsForGenreInContext(genre)
                    .toQueue(if (genre == "Unknown Genre") UNKNOWN_GENRE_PLAYBACK_SOURCE else genre)
            }
            is ElovaireMediaId.Playlist -> {
                val playlist = snapshot.playlist(parsed.playlistId) ?: return null
                snapshot.playlistSongs(playlist.id).toQueue(playlist.name, playlist.id)
            }
            is ElovaireMediaId.Audiobook -> snapshot.audiobook(parsed.stableKey)?.let { audiobookQueue(it, null) }
            is ElovaireMediaId.Bucket -> bucketQueue(parsed, snapshot)
            ElovaireMediaId.PermissionRequired,
            ElovaireMediaId.EmptyLibrary,
            ElovaireMediaId.Root,
            ElovaireMediaId.Albums,
            ElovaireMediaId.Artists,
            ElovaireMediaId.Genres,
            ElovaireMediaId.Playlists,
            ElovaireMediaId.Audiobooks,
            -> null
        }
    }

    private fun songQueue(snapshot: MediaTreeSnapshot, parsed: ElovaireMediaId.Song): ResolvedPlayableQueue? {
        val song = snapshot.playableSong(parsed.songId) ?: return null
        if (song.mediaKind == AudioMediaKind.Audiobook) {
            val book = snapshot.audiobookContainingSong(song.id) ?: return null
            return audiobookQueue(book, song)
        }
        val album = snapshot.album(song.albumId)
        return if (album != null && album.songs.any { it.id == song.id }) {
            ResolvedPlayableQueue(song, album.songs, album.title, null)
        } else {
            ResolvedPlayableQueue(song, snapshot.songsByTitle(), song.album, null)
        }
    }

    override fun search(query: String, limit: Int): List<MediaItem> {
        val snapshot = snapshot()
        if (!snapshot.permissionGranted || snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty() || limit <= 0) return emptyList()
        val normalizedQuery = NormalizedSearchQuery.from(query)
        return searchMediaIds(snapshot, normalizedQuery, limit).mapNotNull { mediaId ->
            searchMediaItem(snapshot, mediaId)
        }
    }

    private fun searchMediaIds(
        snapshot: MediaTreeSnapshot,
        normalizedQuery: NormalizedSearchQuery,
        limit: Int,
    ): List<String> {
        if (limit <= 0) return emptyList()
        if (normalizedQuery.value.isBlank()) {
            return defaultQueue(snapshot)?.queue.orEmpty().take(limit).map { song ->
                ElovaireMediaIds.song(song.id)
            }
        }
        val exactAndStrongTitleSongs = snapshot.searchableSongTitleMatches(
            query = normalizedQuery.value,
            limit = limit,
        )
        return ArrayList<String>(limit.coerceAtMost(128)).apply {
            val seen = HashSet<String>(limit.coerceAtMost(128))
            fun addDistinctId(mediaId: String) {
                if (size < limit && seen.add(mediaId)) add(mediaId)
            }
            fun <T> addDistinctIds(items: Iterable<T>, id: (T) -> String) {
                for (item in items) {
                    if (size >= limit) return
                    addDistinctId(id(item))
                }
            }
            addDistinctIds(exactAndStrongTitleSongs) { ElovaireMediaIds.song(it.id) }
            if (size < limit) {
                addDistinctIds(
                    snapshot.searchableAudiobooks().filter { book ->
                        book.normalizedTitle.contains(normalizedQuery.value) ||
                            book.normalizedAuthor.contains(normalizedQuery.value)
                    },
                ) { ElovaireMediaIds.audiobook(it.audiobook.stableKey) }
            }
            if (size < limit) {
                addDistinctIds(
                    searchIndexedAlbumsForPicker(snapshot.searchableAlbums(), normalizedQuery),
                ) { ElovaireMediaIds.album(it.id) }
            }
            if (size < limit) {
                addDistinctIds(
                    searchIndexedArtistsForPicker(snapshot.artistSearchRows(), normalizedQuery) { it },
                ) { ElovaireMediaIds.artist(it) }
            }
            if (size < limit) {
                addDistinctIds(
                    searchIndexedPlaylists(snapshot.searchablePlaylists(), normalizedQuery),
                ) { ElovaireMediaIds.playlist(it.id) }
            }
            if (size < limit) {
                addDistinctIds(
                    searchIndexedArtistsForPicker(snapshot.genreSearchRows(), normalizedQuery) { it },
                ) { ElovaireMediaIds.genre(it) }
            }
            if (size < limit) {
                addDistinctIds(
                    searchIndexedSongsForPicker(snapshot.searchableSongs(), normalizedQuery),
                ) { ElovaireMediaIds.song(it.id) }
            }
        }
    }

    private fun searchMediaItem(snapshot: MediaTreeSnapshot, mediaId: String, locale: AppLanguage = language()): MediaItem? {
        return when (val parsed = ElovaireMediaIds.parse(mediaId)) {
            is ElovaireMediaId.Song -> snapshot.playableSong(parsed.songId)?.let { song ->
                if (song.mediaKind == AudioMediaKind.Audiobook) ElovaireMediaItems.audiobookPart(song, locale) else ElovaireMediaItems.song(song, locale)
            }
            is ElovaireMediaId.Album -> snapshot.album(parsed.albumId)?.let { ElovaireMediaItems.album(it, locale) }
            is ElovaireMediaId.Artist -> ElovaireMediaItems.artist(
                ElovaireMediaIds.decodeName(parsed.encodedName),
                locale,
            )
            is ElovaireMediaId.Genre -> ElovaireMediaItems.genre(
                ElovaireMediaIds.decodeName(parsed.encodedName),
                locale,
            )
            is ElovaireMediaId.Playlist -> snapshot.playlist(parsed.playlistId)
                ?.let(ElovaireMediaItems::playlist)
            is ElovaireMediaId.Audiobook -> snapshot.audiobook(parsed.stableKey)
                ?.let { ElovaireMediaItems.audiobook(it, locale) }
            else -> null
        }
    }

    override fun rankedSearch(query: String, scope: BrowserSearchScope?): RankedSearch {
        val normalized = NormalizedSearchQuery.from(query)
        val locale = language()
        val snapshot = snapshot()
        val blank = normalized.value.isBlank()
        val favorites = if (blank) snapshot.favoriteSongIds else null
        return snapshot.ranking(normalized.value, locale, scope) {
            val max = MediaLibraryRequestPolicy.MAX_SEARCH_RESULT_ITEMS
            val allowed = snapshot.permissionGranted && (snapshot.songs.isNotEmpty() || snapshot.audiobooks.isNotEmpty())
            val queue = if (allowed && blank) defaultQueue(snapshot)?.queue.orEmpty() else null
            val ids = when {
                !allowed -> emptyList()
                queue != null -> queue.take(max).map { ElovaireMediaIds.song(it.id) }
                else -> searchMediaIds(snapshot, normalized, max)
            }
            RankedSearch(ids, isCurrent = {
                val content = libraryRepository.contentState.value
                val userData = preferenceStore.userDataSnapshot.value
                language() == locale && libraryRepository.scanState.value.permissionGranted == snapshot.permissionGranted &&
                    userData.playlists === snapshot.playlists && content.audiobooks === snapshot.audiobooks &&
                    snapshotCache.matches(content.songs, content.albums, content.contentRevision, snapshot) &&
                    (!blank || snapshot.favoritesCurrent(userData.favoriteSongIds, favorites))
            }) { id -> searchMediaItem(snapshot, id, locale) }
        }
    }

    override fun resolveSearchQueue(query: String): ResolvedPlayableQueue? {
        val snapshot = snapshot()
        if (!snapshot.permissionGranted || snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty()) return null
        val normalizedQuery = NormalizedSearchQuery.from(query)
        if (normalizedQuery.value.isBlank()) return defaultQueue(snapshot)
        search(query, limit = 1).firstOrNull()?.let { return resolvePlayableQueue(it.mediaId) }
        return null
    }

    override fun defaultPlayableQueue(): ResolvedPlayableQueue? {
        val snapshot = snapshot()
        if (!snapshot.permissionGranted || snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty()) return null
        return defaultQueue(snapshot)
    }

    override fun resumptionQueue(): ResolvedPlayableQueue? {
        val snapshot = snapshot()
        if (!snapshot.permissionGranted || snapshot.songs.isEmpty() && snapshot.audiobooks.isEmpty()) return null
        val recentSong = snapshot.recentSongIds.firstNotNullOfOrNull { songId ->
            snapshot.playableSong(songId)
        } ?: return null
        if (recentSong.mediaKind == AudioMediaKind.Audiobook) {
            val book = snapshot.audiobookContainingSong(recentSong.id) ?: return null
            return audiobookQueue(book, recentSong)
        }
        return when (snapshot.lastPlayedCollectionKind) {
            PlaybackCollectionKind.Playlist -> snapshot.lastPlayedCollectionId
                ?.let(snapshot::playlistSongs)
                ?.takeIf { songs -> songs.any { it.id == recentSong.id } }
                ?.let { songs ->
                    val playlistName = snapshot.playlists.firstOrNull { it.id == snapshot.lastPlayedCollectionId }?.name
                    ResolvedPlayableQueue(recentSong, songs, playlistName ?: "Playlist", snapshot.lastPlayedCollectionId)
                }
            PlaybackCollectionKind.Album -> snapshot.lastPlayedCollectionId
                ?.let(snapshot::album)
                ?.takeIf { album -> album.songs.any { it.id == recentSong.id } }
                ?.let { album -> ResolvedPlayableQueue(recentSong, album.songs, album.title, null) }
            null -> null
        } ?: snapshot.album(recentSong.albumId)
            ?.takeIf { album -> album.songs.any { it.id == recentSong.id } }
            ?.let { album -> ResolvedPlayableQueue(recentSong, album.songs, album.title, null) }
            ?: ResolvedPlayableQueue(recentSong, snapshot.songsByTitle(), ALL_SONGS_PLAYBACK_SOURCE, null)
    }

    private fun snapshot(): MediaTreeSnapshot {
        val content = libraryRepository.contentState.value
        val scan = libraryRepository.scanState.value
        val userData = preferenceStore.userDataSnapshot.value
        return snapshotCache.snapshot(
            permissionGranted = scan.permissionGranted,
            songs = content.songs,
            albums = content.albums,
            audiobooks = content.audiobooks,
            libraryRevision = content.contentRevision,
            playlists = userData.playlists,
            favoriteSongIds = userData.favoriteSongIds,
            recentSongIds = userData.recentSongIds,
            lastPlayedCollectionKind = userData.lastPlayedCollectionKind,
            lastPlayedCollectionId = userData.lastPlayedCollectionId,
        )
    }

    private fun List<Song>.toQueue(
        sourceLabel: String,
        sourcePlaylistId: Long? = null,
    ): ResolvedPlayableQueue? {
        val startSong = firstOrNull() ?: return null
        return ResolvedPlayableQueue(startSong, this, sourceLabel, sourcePlaylistId)
    }

    private fun bucketChildrenPage(
        id: ElovaireMediaId.Bucket,
        snapshot: MediaTreeSnapshot,
        page: Int,
        pageSize: Int,
    ): List<MediaItem> {
        return when (id.parent) {
            BUCKET_PARENT_SONGS -> pageWindow(snapshot.songsForBucket(id.key), page, pageSize)
                .map { ElovaireMediaItems.song(it, language()) }
            BUCKET_PARENT_ALBUMS -> pageWindow(snapshot.albumsForBucket(id.key), page, pageSize)
                .map { ElovaireMediaItems.album(it, language()) }
            BUCKET_PARENT_ARTISTS -> pageWindow(snapshot.artistsForBucket(id.key), page, pageSize)
                .map { ElovaireMediaItems.artist(it, language()) }
            else -> emptyList()
        }
    }

    private fun bucketQueue(
        id: ElovaireMediaId.Bucket,
        snapshot: MediaTreeSnapshot,
    ): ResolvedPlayableQueue? {
        return when (id.parent) {
            BUCKET_PARENT_SONGS -> snapshot.songsForBucket(id.key).toQueue(SONG_BUCKET_PLAYBACK_SOURCE_PREFIX + id.key)
            else -> null
        }
    }

    private inline fun <T> bucketIfLargePage(
        parent: String,
        rowCount: Int,
        rows: () -> List<T>,
        crossinline bucketKeys: () -> List<String>,
        item: (T) -> MediaItem,
        page: Int,
        pageSize: Int,
    ): List<MediaItem> {
        if (rowCount <= DIRECT_BROWSE_LIMIT) {
            return pageWindow(rows(), page, pageSize).map(item)
        }
        return pageWindow(bucketKeys(), page, pageSize)
            .map { ElovaireMediaItems.bucket(parent, it) }
    }

    private fun <T> pageWindow(rows: List<T>, page: Int, pageSize: Int): List<T> {
        if (page < 0 || pageSize <= 0) return emptyList()
        val from = page.toLong() * pageSize.toLong()
        if (from >= rows.size) return emptyList()
        val to = (from + pageSize.toLong()).coerceAtMost(rows.size.toLong())
        return rows.subList(from.toInt(), to.toInt())
    }

    private fun defaultQueue(snapshot: MediaTreeSnapshot): ResolvedPlayableQueue? {
        return snapshot.favoriteSongsByTitle().toQueue(SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX + BuiltInSmartPlaylistType.Favorites.name)
            ?: snapshot.recentlyAddedSongs().toQueue(SMART_PLAYLIST_PLAYBACK_SOURCE_PREFIX + BuiltInSmartPlaylistType.RecentlyAdded.name)
            ?: snapshot.songsByTitle().toQueue(ALL_SONGS_PLAYBACK_SOURCE)
            ?: snapshot.audiobooks.firstNotNullOfOrNull { audiobookQueue(it, null) }
    }

    private fun audiobookQueue(book: Audiobook, startSong: Song?): ResolvedPlayableQueue? {
        val seen = HashSet<Long>(book.parts.size)
        val queue = book.parts.mapNotNull { part -> part.song.takeIf { seen.add(it.id) } }
        val resolvedStartSong = startSong?.takeIf { it.id in seen }
            ?: queue.firstOrNull()
            ?: return null
        return ResolvedPlayableQueue(
            startSong = resolvedStartSong,
            queue = queue,
            sourceLabel = book.title,
            sourcePlaylistId = null,
            audiobookContext = AudiobookPlaybackContext(
                bookKey = book.stableKey,
                orderedSongIds = queue.map(Song::id),
                bookDurationMs = book.durationMs,
                orderedSongDurationsMs = queue.map(Song::durationMs),
            ),
        )
    }

    internal class MediaTreeSnapshot(
        val permissionGranted: Boolean,
        val songs: List<Song>,
        val albums: List<Album>,
        val playlists: List<Playlist>,
        favoriteSongIdSource: List<Long>,
        favoriteSongIds: Set<Long>,
        recentSongIds: List<Long>,
        lastPlayedCollectionKind: PlaybackCollectionKind?,
        lastPlayedCollectionId: Long?,
        val libraryRevision: String = "",
        val audiobooks: List<Audiobook> = emptyList(),
    ) {
        private data class SearchKey(val query: String, val language: AppLanguage, val scope: BrowserSearchScope?)

        // The snapshot owns both the indexes and rankings. Only callers for the same key wait on the lazy value.
        private val rankings = object : LinkedHashMap<SearchKey, Lazy<RankedSearch>>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SearchKey, Lazy<RankedSearch>>) = size > 4
        }

        fun ranking(query: String, language: AppLanguage, scope: BrowserSearchScope?, compute: () -> RankedSearch): RankedSearch {
            val key = SearchKey(query, language, scope)
            val pending = synchronized(rankings) { rankings.getOrPut(key) { lazy(compute) } }
            val result = pending.value
            if (!result.isCurrent() || !result.cacheable) {
                synchronized(rankings) { rankings.remove(key, pending) }
            }
            return result
        }

        fun favoritesCurrent(source: List<Long>, captured: Set<Long>?): Boolean =
            source === favoriteSongIdSource && captured === favoriteSongIds

        @Volatile
        private var favoriteSongIdSource = favoriteSongIdSource
        @Volatile
        var favoriteSongIds = favoriteSongIds
            private set
        @Volatile
        var recentSongIds = recentSongIds
            private set
        @Volatile
        var lastPlayedCollectionKind = lastPlayedCollectionKind
            private set
        @Volatile
        var lastPlayedCollectionId = lastPlayedCollectionId
            private set
        private var favoriteSongsCache: List<Song>? = null
        private var favoriteSongsByTitleCache: List<Song>? = null
        private val titleIndex = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedByDisplayName(songs, Song::title, Song::id)
        }
        private val albumsByTitle by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedByDisplayName(albums, Album::title, Album::id)
        }
        private val nonEmptyPlaylistsByName by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedByDisplayName(
                playlists.filter { it.songIds.isNotEmpty() },
                Playlist::name,
                Playlist::id,
            )
        }
        private val recentlyAddedSongs by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            if (songs.inOrder { a, b ->
                    val date = b.dateAddedSeconds.compareTo(a.dateAddedSeconds)
                    if (date != 0) date else displayOrder(a.title, b.title, a.id, b.id)
                }
            ) return@lazy songs
            if (titleIndex.isInitialized()) {
                return@lazy titleIndex.value.sortedWith { a, b -> b.dateAddedSeconds.compareTo(a.dateAddedSeconds) }
            }
            val orderByDate = Comparator<SongSortRow> { a, b ->
                var order = b.song.dateAddedSeconds.compareTo(a.song.dateAddedSeconds)
                if (order == 0) order = a.titleKey().compareTo(b.titleKey())
                if (order == 0) order = a.song.title.compareTo(b.song.title)
                if (order == 0) order = a.song.id.compareTo(b.song.id)
                order
            }
            val rows = songs.mapTo(ArrayList(songs.size)) { SongSortRow(it) }
            rows.sortWith(orderByDate)
            rows.map(SongSortRow::song)
        }
        private val artistNames by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedDistinctNames(songs, Song::libraryArtistName)
        }
        private val songsByBucket by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            if (titleIndex.isInitialized()) {
                titleIndex.value.groupBy { bucketKey(it.title) }.mapValues { lazyOf(it.value) }
            } else {
                displayNameBuckets(songs, Song::title, Song::id)
            }
        }
        private val albumsByBucket by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            displayNameBuckets(albums, Album::title, Album::id)
        }
        private val artistsByBucket by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            artistNames().groupBy(::bucketKey)
        }
        private val songBucketLabels by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedBucketLabels(songsByBucket.keys)
        }
        private val albumBucketLabels by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedBucketLabels(albumsByBucket.keys)
        }
        private val artistBucketLabels by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedBucketLabels(artistsByBucket.keys)
        }
        private val genreNames by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sortedDistinctNames(songs) { it.genre.ifBlank { UNKNOWN_GENRE } }
        }
        private val usefulGenres by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            songs.any { it.genre.isNotBlank() && it.genre != UNKNOWN_GENRE }
        }
        private val songsById by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { songs.associateBy(Song::id) }
        private val audiobooksByStableKey by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            buildMap<String, Audiobook> {
                audiobooks.forEach { book -> putIfAbsent(book.stableKey, book) }
            }
        }
        private class ChapterLookup(val book: Audiobook, val song: Song)

        private val chaptersBySongId by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            buildMap<Long, ChapterLookup> {
                for (book in audiobooks) {
                    for (part in book.parts) {
                        val song = part.song
                        val owner = get(song.id)?.book ?: book
                        put(song.id, ChapterLookup(owner, song))
                    }
                }
            }
        }
        private val albumsById by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { albums.associateBy(Album::id) }
        private val playlistsById by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { playlists.associateBy(Playlist::id) }
        private val searchableSongs by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { buildPickerSongSearchIndex(songs) }
        private val searchableSongsByTitle by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            searchableSongs.sortedBy(SearchableSong::normalizedTitle)
        }
        private val searchableAlbums by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { albums.map(Album::toSearchableAlbum) }
        private val searchableAudiobooks by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            audiobooks.map(Audiobook::toSearchableAudiobook)
        }
        private val searchablePlaylists by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            playlists
                .filter { it.songIds.isNotEmpty() }
                .map { SearchablePlaylist(it) }
        }
        private val songsByArtist by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            songs.groupByLibraryName(Song::libraryArtistName)
        }
        private val songsByGenre by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            songs.groupByLibraryName { it.genre.ifBlank { UNKNOWN_GENRE } }
        }
        private val songsByArtistForContext = hashMapOf<String, List<Song>>()
        private val songsByGenreForContext = hashMapOf<String, List<Song>>()
        private val artistSearchRows by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            buildPickerArtistSearchIndex(artistNames, { it }, ::songsForArtist) { songsForArtist(it).size }
        }
        private val genreSearchRows by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            buildPickerArtistSearchIndex(genreNames, { it }, ::songsForGenre) { songsForGenre(it).size }
        }

        @Synchronized
        fun updatePlaybackContext(
            favoriteSongIds: List<Long>,
            recentSongIds: List<Long>,
            lastPlayedCollectionKind: PlaybackCollectionKind?,
            lastPlayedCollectionId: Long?,
        ) {
            if (this.favoriteSongIdSource != favoriteSongIds) {
                this.favoriteSongIds = favoriteSongIds.toSet()
                favoriteSongsCache = null
                favoriteSongsByTitleCache = null
                synchronized(rankings) { rankings.keys.removeAll { it.query.isBlank() } }
            }
            this.favoriteSongIdSource = favoriteSongIds
            if (this.recentSongIds != recentSongIds) this.recentSongIds = recentSongIds
            this.lastPlayedCollectionKind = lastPlayedCollectionKind
            this.lastPlayedCollectionId = lastPlayedCollectionId
        }

        @Synchronized
        fun favoriteSongs(): List<Song> = favoriteSongsCache ?: (
            if (favoriteSongIds.isEmpty()) emptyList() else songs.filter { it.id in favoriteSongIds }
        ).also { favoriteSongsCache = it }

        @Synchronized
        fun favoriteSongsByTitle(): List<Song> {
            favoriteSongsByTitleCache?.let { return it }
            val favorites = when {
                favoriteSongIds.isEmpty() -> emptyList()
                titleIndex.isInitialized() && favoriteSongsCache == null ->
                    titleIndex.value.filter { it.id in favoriteSongIds }
                else -> sortedByDisplayName(favoriteSongs(), Song::title, Song::id)
            }
            favoriteSongsByTitleCache = favorites
            return favorites
        }
        fun songsByTitle(): List<Song> = titleIndex.value
        fun albumsByTitle(): List<Album> = albumsByTitle
        fun nonEmptyPlaylistsByName(): List<Playlist> = nonEmptyPlaylistsByName
        fun recentlyAddedSongs(): List<Song> = recentlyAddedSongs
        fun artistNames(): List<String> = artistNames
        fun songBucketKeys(): List<String> = songBucketLabels
        fun albumBucketKeys(): List<String> = albumBucketLabels
        fun artistBucketKeys(): List<String> = artistBucketLabels
        fun songsForBucket(key: String): List<Song> = songsByBucket[key]?.value.orEmpty()
        fun albumsForBucket(key: String): List<Album> = albumsByBucket[key]?.value.orEmpty()
        fun artistsForBucket(key: String): List<String> = artistsByBucket[key].orEmpty()
        fun genreNames(): List<String> = genreNames
        fun searchableSongs(): List<SearchableSong> = searchableSongs
        fun searchableSongTitleMatches(query: String, limit: Int): List<Song> {
            if (query.isBlank() || limit <= 0) return emptyList()
            val ordered = searchableSongsByTitle
            var low = 0
            var high = ordered.size
            while (low < high) {
                val middle = (low + high) ushr 1
                if (ordered[middle].normalizedTitle < query) {
                    low = middle + 1
                } else {
                    high = middle
                }
            }
            val matches = ArrayList<Song>(limit.coerceAtMost(64))
            while (low < ordered.size) {
                val searchable = ordered[low]
                if (!searchable.normalizedTitle.startsWith(query)) break
                matches += searchable.song
                low++
                if (matches.size >= limit) break
            }
            return matches
        }
        fun searchableAlbums(): List<SearchableAlbum> = searchableAlbums
        fun searchableAudiobooks(): List<SearchableAudiobook> = searchableAudiobooks
        fun searchablePlaylists(): List<SearchablePlaylist> = searchablePlaylists
        fun artistSearchRows(): List<SearchablePickerArtist<String>> = artistSearchRows
        fun genreSearchRows(): List<SearchablePickerArtist<String>> = genreSearchRows
        fun song(id: Long): Song? = songsById[id]
        fun playableSong(id: Long): Song? = songsById[id] ?: chaptersBySongId[id]?.song
        fun album(id: Long): Album? = albumsById[id]
        fun audiobook(stableKey: String): Audiobook? = audiobooksByStableKey[stableKey]
        fun audiobookContainingSong(songId: Long): Audiobook? = chaptersBySongId[songId]?.book
        fun playlist(id: Long): Playlist? = playlistsById[id]
        fun mediaItem(song: Song, language: AppLanguage): MediaItem = if (song.mediaKind == AudioMediaKind.Audiobook) {
            ElovaireMediaItems.audiobookPart(song, language)
        } else {
            ElovaireMediaItems.song(song, language)
        }
        fun songsForArtist(name: String): List<Song> = songsByArtist[name.lowercase(Locale.ROOT)].orEmpty()
        fun songsForGenre(name: String): List<Song> = songsByGenre[name.lowercase(Locale.ROOT)].orEmpty()
        fun songsForArtistInContext(name: String): List<Song> = synchronized(songsByArtistForContext) {
            val key = name.lowercase(Locale.ROOT)
            val songs = songsByArtist[key] ?: return emptyList()
            songsByArtistForContext.getOrPut(key) { sortedSongsForContext(songs) }
        }
        fun songsForGenreInContext(name: String): List<Song> = synchronized(songsByGenreForContext) {
            val key = name.lowercase(Locale.ROOT)
            val songs = songsByGenre[key] ?: return emptyList()
            songsByGenreForContext.getOrPut(key) { sortedSongsForContext(songs) }
        }
        fun hasUsefulGenres(): Boolean = usefulGenres
        // Pages and playback share the last resolved playlist only within this snapshot.
        private var lastPlaylist: Pair<Long, List<Song>>? = null

        @Synchronized
        fun playlistSongs(playlistId: Long): List<Song> {
            lastPlaylist?.let { if (it.first == playlistId) return it.second }
            val playlist = playlistsById[playlistId] ?: return emptyList()
            val songs = playlist.songIds.mapNotNull(::playableSong)
            lastPlaylist = playlistId to songs
            return songs
        }
    }

    private companion object {
        const val DIRECT_BROWSE_LIMIT = 100
        const val BUCKET_PARENT_SONGS = "songs"
        const val BUCKET_PARENT_ALBUMS = "albums"
        const val BUCKET_PARENT_ARTISTS = "artists"
        const val UNKNOWN_GENRE = "Unknown Genre"
    }
}

private data class DisplayNameSortKey<T>(
    val value: T,
    val normalizedName: String,
    val originalName: String,
    val id: Long,
)

private fun <T> displayNameBuckets(
    values: List<T>,
    name: (T) -> String,
    id: (T) -> Long,
): Map<String, Lazy<List<T>>> {
    val groups = LinkedHashMap<String, MutableList<T>>()
    var previous: String? = null
    var bucket: MutableList<T>? = null
    for (value in values) {
        val key = bucketKey(name(value))
        if (bucket == null || key != previous) {
            bucket = groups.getOrPut(key) { ArrayList() }
            previous = key
        }
        bucket.add(value)
    }
    return groups.mapValues { (_, rows) -> lazy { sortedByDisplayName(rows, name, id) } }
}

private fun <T> sortedByDisplayName(
    values: List<T>,
    name: (T) -> String,
    id: (T) -> Long,
): List<T> {
    if (values.inOrder { a, b -> displayOrder(name(a), name(b), id(a), id(b)) }) return values
    val rows = values.mapTo(ArrayList(values.size)) { value ->
        val originalName = name(value)
        DisplayNameSortKey(value, originalName.lowercase(Locale.ROOT), originalName, id(value))
    }
    val order = Comparator<DisplayNameSortKey<T>> { a, b ->
        var result = a.normalizedName.compareTo(b.normalizedName)
        if (result == 0) result = a.originalName.compareTo(b.originalName)
        if (result == 0) result = a.id.compareTo(b.id)
        result
    }
    rows.sortWith(order)
    return rows.map(DisplayNameSortKey<T>::value)
}

private inline fun <T> List<T>.inOrder(compare: (T, T) -> Int): Boolean {
    if (size < 2) return true
    val items = iterator()
    var previous = items.next()
    while (items.hasNext()) {
        val current = items.next()
        if (compare(previous, current) > 0) return false
        previous = current
    }
    return true
}

// Match Locale.ROOT lexical order without allocating lowercase copies for ordered ASCII rows.
private fun displayOrder(a: String, b: String, aId: Long, bId: Long): Int {
    for (i in 0 until minOf(a.length, b.length)) {
        val left = a[i]
        val right = b[i]
        if (left > '~' || right > '~') {
            val result = a.lowercase(Locale.ROOT).compareTo(b.lowercase(Locale.ROOT))
            if (result != 0) return result
            val original = a.compareTo(b)
            return if (original != 0) original else aId.compareTo(bId)
        }
        if (left == right) continue
        val result = left.lowercaseChar().compareTo(right.lowercaseChar())
        if (result != 0) return result
    }
    val length = a.length.compareTo(b.length)
    if (length != 0) return length
    val original = a.compareTo(b)
    return if (original != 0) original else aId.compareTo(bId)
}

private inline fun List<Song>.groupByLibraryName(name: (Song) -> String): Map<String, List<Song>> {
    val groups = HashMap<String, MutableList<Song>>()
    // Case variants must share a group while retaining the original playback order.
    val bySpelling = HashMap<String, MutableList<Song>>()
    for (song in this) {
        val label = name(song)
        bySpelling.getOrPut(label) {
            groups.getOrPut(label.lowercase(Locale.ROOT)) { ArrayList() }
        }.add(song)
    }
    return groups
}

// Sort-local only. A title is needed only for ties on the primary ordering fields.
private class SongSortRow(val song: Song, val albumKey: String = "") {
    private var title: String? = null

    fun titleKey(): String = title ?: song.title.lowercase(Locale.ROOT).also { title = it }
}

private fun sortedSongsForContext(songs: List<Song>): List<Song> {
    if (songs.size < 2) return songs
    // Album groups often arrive in playback order. Fall back on ties requiring title keys.
    var previous = songs.first()
    for (index in 1 until songs.size) {
        val song = songs[index]
        val albumOrder = if (previous.album == song.album) 0 else
            previous.album.lowercase(Locale.ROOT).compareTo(song.album.lowercase(Locale.ROOT))
        if (albumOrder > 0 || albumOrder == 0 && (previous.discNumber > song.discNumber ||
                previous.discNumber == song.discNumber && previous.trackNumber >= song.trackNumber)
        ) return sortContextRows(songs)
        previous = song
    }
    return songs
}

private fun sortContextRows(songs: List<Song>): List<Song> {
    val albumKeys = HashMap<String, String>()
    val rows = songs.mapTo(ArrayList(songs.size)) { song ->
        SongSortRow(song, albumKeys.getOrPut(song.album) { song.album.lowercase(Locale.ROOT) })
    }
    rows.sortWith { a, b ->
        var order = a.albumKey.compareTo(b.albumKey)
        if (order == 0) order = a.song.discNumber.compareTo(b.song.discNumber)
        if (order == 0) order = a.song.trackNumber.compareTo(b.song.trackNumber)
        if (order == 0) order = a.titleKey().compareTo(b.titleKey())
        if (order == 0) order = a.song.id.compareTo(b.song.id)
        order
    }
    return rows.map(SongSortRow::song)
}

private fun List<Song>.musicOnly(): List<Song> {
    val firstExcluded = indexOfFirst { it.mediaKind != AudioMediaKind.Music }
    if (firstExcluded < 0) return this
    val music = ArrayList<Song>(firstExcluded)
    music.addAll(subList(0, firstExcluded))
    return subList(firstExcluded + 1, size).filterTo(music) { it.mediaKind == AudioMediaKind.Music }
}

internal class MediaTreeSnapshotCache {
    @Volatile private var snapshot: ElovaireMediaTree.MediaTreeSnapshot? = null
    @Volatile private var musicSongSource: List<Song>? = null
    private var musicSongRevision: String = ""
    private var musicSongs: List<Song>? = null

    fun matches(songs: List<Song>, albums: List<Album>, revision: String, captured: ElovaireMediaTree.MediaTreeSnapshot): Boolean =
        snapshot === captured && revision == captured.libraryRevision &&
            (revision.isNotBlank() || musicSongSource === songs && captured.albums === albums)

    @Synchronized
    fun clear() {
        snapshot = null
        musicSongSource = null
        musicSongRevision = ""
        musicSongs = null
    }

    @Synchronized
    fun snapshot(
        permissionGranted: Boolean,
        songs: List<Song>,
        albums: List<Album>,
        playlists: List<Playlist>,
        favoriteSongIds: List<Long>,
        recentSongIds: List<Long>,
        lastPlayedCollectionKind: PlaybackCollectionKind?,
        lastPlayedCollectionId: Long?,
        libraryRevision: String = "",
        audiobooks: List<Audiobook> = emptyList(),
    ): ElovaireMediaTree.MediaTreeSnapshot {
        val musicSongs = when {
            libraryRevision.isNotBlank() && musicSongRevision == libraryRevision ->
                requireNotNull(this.musicSongs)
            libraryRevision.isBlank() && musicSongSource === songs -> requireNotNull(this.musicSongs)
            else -> songs.musicOnly().also {
                musicSongSource = songs
                musicSongRevision = libraryRevision
                this.musicSongs = it
            }
        }
        snapshot?.takeIf {
            it.permissionGranted == permissionGranted &&
                (libraryRevision.isNotBlank() && it.libraryRevision == libraryRevision ||
                    libraryRevision.isBlank() && it.libraryRevision.isBlank() && it.songs === musicSongs && it.albums === albums) &&
                it.audiobooks === audiobooks &&
                it.playlists === playlists
        }?.let { cached ->
            cached.updatePlaybackContext(
                favoriteSongIds = favoriteSongIds,
                recentSongIds = recentSongIds,
                lastPlayedCollectionKind = lastPlayedCollectionKind,
                lastPlayedCollectionId = lastPlayedCollectionId,
            )
            return cached
        }
        return ElovaireMediaTree.MediaTreeSnapshot(
            permissionGranted = permissionGranted,
            songs = musicSongs,
            albums = albums,
            audiobooks = audiobooks,
            libraryRevision = libraryRevision,
            playlists = playlists,
            favoriteSongIdSource = favoriteSongIds,
            favoriteSongIds = favoriteSongIds.toSet(),
            recentSongIds = recentSongIds,
            lastPlayedCollectionKind = lastPlayedCollectionKind,
            lastPlayedCollectionId = lastPlayedCollectionId,
        ).also { snapshot = it }
    }
}

private fun Song.libraryArtistName(): String {
    return albumArtist?.takeIf { it.isNotBlank() } ?: artist.ifBlank { "Unknown Artist" }
}

internal data class ResolvedPlayableQueue(
    val startSong: Song,
    val queue: List<Song>,
    val sourceLabel: String,
    val sourcePlaylistId: Long?,
    val audiobookContext: AudiobookPlaybackContext? = null,
)
