package elovaire.music.droidbeauty.app.domain.search

import android.net.Uri
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.PriorityQueue

internal data class SearchArtistResult(
    val name: String,
    val songCount: Int,
    val artUri: Uri?,
)

internal data class SearchResults(
    val allMatchingSongs: List<Song> = emptyList(),
    val matchingSongs: List<Song> = emptyList(),
    val totalSongMatchCount: Int = 0,
    val matchingAlbums: List<Album> = emptyList(),
    val matchingArtists: List<SearchArtistResult> = emptyList(),
    val matchingAudiobooks: List<Audiobook> = emptyList(),
)

private const val SONG_PREVIEW_LIMIT = 20

private val rankedArtistComparator = compareByDescending<RankedResult<SearchableArtist>> { it.score }
    .thenByDescending { it.value.songCount }
    .thenBy { it.value.normalizedName }

private val rankedAudiobookComparator = compareByDescending<RankedResult<SearchableAudiobook>> { it.score }
    .thenBy { it.value.normalizedTitle }
    .thenBy { it.value.normalizedAuthor }

internal fun buildSearchResults(
    query: NormalizedSearchQuery,
    sortMode: SearchSortMode,
    index: SearchIndex,
    includeAllSongs: Boolean = true,
    cancellationCheck: () -> Unit = {},
): SearchResults {
    if (query.isBlank) return SearchResults()

    val (sortedSongs, totalSongMatchCount) = if (includeAllSongs || index.songs.size <= SONG_PREVIEW_LIMIT) {
        val matches = topRankedMatches(
            items = index.songs,
            limit = index.songs.size,
            rankedComparator = rankedSongComparator(sortMode),
            score = { song -> song.scoreFor(query) },
            cancellationCheck = cancellationCheck,
        )
        cancellationCheck()
        TopMatchingSongs(matches.mapRanked { it.song }, matches.size)
    } else {
        topMatchingSongs(
            songs = index.songs,
            query = query,
            sortMode = sortMode,
            limit = SONG_PREVIEW_LIMIT,
            cancellationCheck = cancellationCheck,
        )
    }

    cancellationCheck()
    val matchingAlbums = topRankedMatches(
        items = index.albums,
        limit = 12,
        rankedComparator = rankedAlbumComparator,
        score = { album ->
            scoreMatch(
                query = query,
                normalizedTitle = album.normalizedTitle,
                normalizedArtist = album.normalizedArtist,
                normalizedComposite = album.normalizedComposite,
            )
        },
        cancellationCheck = cancellationCheck,
    ).mapRanked { it.album }

    cancellationCheck()
    val matchingArtists = topRankedMatches(
        items = index.artists,
        limit = 6,
        rankedComparator = rankedArtistComparator,
        score = { artist ->
            scoreMatch(
                query = query,
                normalizedTitle = artist.normalizedName,
                normalizedArtist = "",
                normalizedComposite = artist.normalizedName,
            )
        },
        cancellationCheck = cancellationCheck,
    )
        .mapRanked { artist ->
            SearchArtistResult(
                name = artist.displayName,
                songCount = artist.songCount,
                artUri = artist.artUri,
            )
        }

    cancellationCheck()
    val matchingAudiobooks = topRankedMatches(
        items = index.audiobooks,
        limit = 6,
        rankedComparator = rankedAudiobookComparator,
        score = { audiobook ->
            scoreMatch(
                query = query,
                normalizedTitle = audiobook.normalizedTitle,
                normalizedArtist = audiobook.normalizedAuthor,
                normalizedComposite = audiobook.normalizedComposite,
            )
        },
        cancellationCheck = cancellationCheck,
    )
        .mapRanked { it.audiobook }

    return SearchResults(
        allMatchingSongs = if (includeAllSongs) sortedSongs else emptyList(),
        matchingSongs = if (includeAllSongs) sortedSongs.take(SONG_PREVIEW_LIMIT) else sortedSongs,
        totalSongMatchCount = totalSongMatchCount,
        matchingAlbums = matchingAlbums,
        matchingArtists = matchingArtists,
        matchingAudiobooks = matchingAudiobooks,
    )
}

private data class TopMatchingSongs(
    val songs: List<Song>,
    val matchCount: Int,
)

private inline fun <T, R> List<RankedResult<T>>.mapRanked(transform: (T) -> R): List<R> =
    if (isEmpty()) emptyList() else map { transform(it.value) }

private inline fun <T> topRankedMatches(
    items: List<T>,
    limit: Int,
    rankedComparator: Comparator<RankedResult<T>>,
    score: (T) -> Int?,
    cancellationCheck: () -> Unit,
): List<RankedResult<T>> {
    if (limit <= 0 || items.isEmpty()) return emptyList()
    // A stable sort already preserves source order for ties when every item fits.
    if (items.size <= limit) {
        var matches: ArrayList<RankedResult<T>>? = null
        for (index in items.indices) {
            if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
            val item = items[index]
            val matchScore = score(item) ?: continue
            if (matches == null) matches = ArrayList(minOf(items.size, SONG_PREVIEW_LIMIT))
            matches.add(RankedResult(item, matchScore, sourceIndex = index))
        }
        cancellationCheck()
        matches?.sortWith(rankedComparator)
        return matches.orEmpty()
    }
    val stableBestFirst = rankedComparator.thenComparator { left, right ->
        left.sourceIndex.compareTo(right.sourceIndex)
    }
    val heap = PriorityQueue<RankedResult<T>>(limit, stableBestFirst.reversed())
    items.forEachIndexed { index, item ->
        if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
        score(item)?.let { matchScore ->
            val candidate = RankedResult(item, matchScore, sourceIndex = index)
            if (heap.size < limit) {
                heap += candidate
            } else if (stableBestFirst.compare(candidate, requireNotNull(heap.peek())) < 0) {
                heap.poll()
                heap += candidate
            }
        }
    }
    cancellationCheck()
    return heap.sortedWith(stableBestFirst)
}

private fun SearchableSong.scoreFor(query: NormalizedSearchQuery): Int? = scoreMatch(
    query = query,
    normalizedTitle = normalizedTitle,
    normalizedArtist = normalizedArtist,
    normalizedAlbum = normalizedAlbum,
    normalizedComposite = normalizedComposite,
    normalizedAlbumArtist = normalizedAlbumArtist,
)

private fun topMatchingSongs(
    songs: List<SearchableSong>,
    query: NormalizedSearchQuery,
    sortMode: SearchSortMode,
    limit: Int,
    cancellationCheck: () -> Unit = {},
): TopMatchingSongs {
    val songOrder = searchableSongComparator(sortMode)
    val bestFirst = rankedSongComparator(sortMode).thenBy { it.sourceIndex }
    val worstFirst = bestFirst.reversed()
    val heap = PriorityQueue<RankedResult<SearchableSong>>(limit, worstFirst)
    var matchCount = 0
    songs.forEachIndexed { index, song ->
        if (index and SEARCH_CANCELLATION_CHECK_MASK == 0) cancellationCheck()
        song.scoreFor(query)?.let { score ->
            matchCount++
            if (heap.size == limit) {
                val worst = heap.element()
                // An equal item arrived later, so it cannot win the stable source-order tie.
                if (score < worst.score || score == worst.score && songOrder.compare(song, worst.value) >= 0) return@let
                heap.poll()
            }
            heap += RankedResult(song, score, sourceIndex = index)
        }
    }
    cancellationCheck()
    return TopMatchingSongs(
        songs = heap.sortedWith(bestFirst).mapRanked { it.song },
        matchCount = matchCount,
    )
}
