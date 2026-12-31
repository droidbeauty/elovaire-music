package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.LibrarySongDuplicateResolver
import elovaire.music.droidbeauty.app.data.library.TrackMatchConfidence
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.domain.model.Song

internal class PlaybackQueueMetadataRefresher {
    fun refreshQueueIfNeeded(
        queue: List<Song>,
        librarySongsById: Map<Long, Song>,
        librarySongsByIdentity: Map<String, Song> = emptyMap(),
        librarySongsByPath: Map<String, Song> = emptyMap(),
        checkCancellation: () -> Unit = {},
    ): List<Song>? {
        if (
            queue.isEmpty() ||
            (librarySongsById.isEmpty() && librarySongsByIdentity.isEmpty() && librarySongsByPath.isEmpty())
        ) return null
        var refreshedQueue: ArrayList<Song>? = null
        queue.forEachIndexed { index, queuedSong ->
            if (index and 127 == 0) checkCancellation()
            val songById = librarySongsById[queuedSong.id]
            if (songById === queuedSong) {
                refreshedQueue?.add(queuedSong)
                return@forEachIndexed
            }
            val identity = MediaIdentityResolver.stableKey(queuedSong)
            val librarySong = songById
                ?.takeIf { MediaIdentityResolver.stableKey(it) == identity }
                ?: librarySongsByIdentity[identity]
                ?: LibrarySongDuplicateResolver.normalizedRealPath(queuedSong.libraryPath)
                    ?.let(librarySongsByPath::get)
            if (librarySong != null && librarySong != queuedSong) {
                val target = refreshedQueue ?: ArrayList<Song>(queue.size).also {
                    it.addAll(queue.subList(0, index))
                    refreshedQueue = it
                }
                target.add(librarySong)
            } else {
                refreshedQueue?.add(queuedSong)
            }
        }
        return refreshedQueue
    }

    /**
     * Reconciles a library-backed queue against an authoritative library snapshot. Matching is
     * source-first: a reused numeric id must not silently bind the queue to a different file.
     * Metadata matching is only used when it produces one strong candidate.
     */
    fun reconcileQueue(
        queue: List<Song>,
        librarySongs: List<Song>,
        checkCancellation: () -> Unit = {},
    ): PlaybackQueueReconciliation? {
        if (queue.isEmpty()) return null

        fun uniqueSongsBy(key: (Song) -> String?): Map<String, Song> {
            val wanted = if (queue.size < librarySongs.size / 2) queue.mapNotNullTo(HashSet(), key) else null
            val matches = HashMap<String, Song>(minOf(queue.size, librarySongs.size))
            val ambiguous = HashSet<String>()
            librarySongs.forEachIndexed { index, song ->
                if (index and 127 == 0) checkCancellation()
                val value = key(song) ?: return@forEachIndexed
                if (wanted == null || value in wanted) matches.putUnique(value, song, ambiguous)
            }
            return matches
        }

        val songsByIdentity = uniqueSongsBy(MediaIdentityResolver::stableKey)
        val songsByPath by lazy(LazyThreadSafetyMode.NONE) {
            uniqueSongsBy { LibrarySongDuplicateResolver.normalizedRealPath(it.libraryPath) }
        }
        val trackMatcher by lazy { MediaIdentityResolver.prepareTrackMatcher(librarySongs, checkCancellation) }

        val retained = ArrayList<Song>(queue.size)
        val retainedOriginalIndices = ArrayList<Int>(queue.size)
        val removedOriginalIndices = ArrayList<Int>()
        val unresolvedOriginalIndices = ArrayList<Int>()
        queue.forEachIndexed { index, queuedSong ->
            if (index and 127 == 0) checkCancellation()
            val match = songsByIdentity[MediaIdentityResolver.stableKey(queuedSong)]
                ?: LibrarySongDuplicateResolver.normalizedRealPath(queuedSong.libraryPath)
                    ?.let { songsByPath[it] }
                ?: if (NetworkResourceUri.isNetworkUri(queuedSong.uri)) null else trackMatcher.resolve(
                    MediaIdentityResolver.trackMatchIdentity(queuedSong, includeSourceStableKey = false),
                ).takeIf { it.confidence == TrackMatchConfidence.Strong &&
                    it.song?.let { song -> !NetworkResourceUri.isNetworkUri(song.uri) } == true
                }?.song
            if (match == null) {
                removedOriginalIndices += index
                unresolvedOriginalIndices += index
            } else {
                retained += match
                retainedOriginalIndices += index
            }
        }
        if (removedOriginalIndices.isEmpty() && retained == queue) return null
        return PlaybackQueueReconciliation(
            queue = retained,
            retainedOriginalIndices = retainedOriginalIndices,
            removedOriginalIndices = removedOriginalIndices,
            unresolvedOriginalIndices = unresolvedOriginalIndices,
        )
    }
}

internal data class PlaybackQueueReconciliation(
    val queue: List<Song>,
    val retainedOriginalIndices: List<Int>,
    val removedOriginalIndices: List<Int>,
    val unresolvedOriginalIndices: List<Int>,
)

internal fun <K> MutableMap<K, Song>.putUnique(key: K, song: Song, ambiguous: MutableSet<K>) {
    if (key !in ambiguous && putIfAbsent(key, song) != null) {
        remove(key)
        ambiguous.add(key)
    }
}
