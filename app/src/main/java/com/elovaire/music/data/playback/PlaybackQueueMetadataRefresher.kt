package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.MediaSourceIdentity
import elovaire.music.droidbeauty.app.data.library.LibrarySongDuplicateResolver
import elovaire.music.droidbeauty.app.data.library.PreparedTrackMatcher
import elovaire.music.droidbeauty.app.data.library.TrackMatchConfidence
import elovaire.music.droidbeauty.app.data.library.isLocalLocator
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
            val librarySong = if (songById != null && songById.uri == queuedSong.uri &&
                queuedSong.uri.scheme.equals("content", ignoreCase = true)
            ) {
                // Content identity depends on the URI alone, even when the file path changed.
                songById
            } else {
                val identity = MediaIdentityResolver.stableKey(queuedSong)
                songById?.takeIf { MediaIdentityResolver.stableKey(it) == identity }
                    ?: librarySongsByIdentity[identity]
                    ?: LibrarySongDuplicateResolver.realPath(queuedSong)
                        ?.let(librarySongsByPath::get)
            }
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

    // A MediaStore ID is only a prefilter. The full key still checks volume and ambiguity.
    private fun mediaIdPrefilter(
        queue: List<Song>,
        librarySize: Int,
        checkCancellation: () -> Unit,
    ): Set<Long>? {
        if (queue.size >= librarySize / 2) return null
        val ids = hashSetOf<Long>()
        for ((index, song) in queue.withIndex()) {
            if (index and 127 == 0) checkCancellation()
            val source = MediaIdentityResolver.resolve(song) as? MediaSourceIdentity.MediaStoreItem
                ?: return null
            ids.add(source.mediaId)
        }
        return ids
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

        fun uniqueSongsBy(ambiguous: MutableSet<String>, key: (Song) -> String?): Map<String, Song> {
            val wanted = if (queue.size < librarySongs.size / 2) {
                val keys = HashSet<String>()
                queue.forEachIndexed { index, song ->
                    if (index and 127 == 0) checkCancellation()
                    key(song)?.let(keys::add)
                }
                keys
            } else null
            if (wanted != null && wanted.isEmpty()) return emptyMap()
            val matches = HashMap<String, Song>(minOf(queue.size, librarySongs.size))
            librarySongs.forEachIndexed { index, song ->
                if (index and 127 == 0) checkCancellation()
                val value = key(song) ?: return@forEachIndexed
                if (wanted == null || value in wanted) matches.putUnique(value, song, ambiguous)
            }
            return matches
        }

        val mediaIds = mediaIdPrefilter(queue, librarySongs.size, checkCancellation)
        val ambiguousSources = HashSet<String>()
        val songsByIdentity = uniqueSongsBy(ambiguousSources) { song ->
            if (mediaIds != null && song.uri.pathSegments.lastOrNull()?.toLongOrNull() !in mediaIds) null
            else MediaIdentityResolver.stableKey(song)
        }
        if (queue === librarySongs && ambiguousSources.isEmpty()) return null
        val songsByPath by lazy(LazyThreadSafetyMode.NONE) {
            uniqueSongsBy(HashSet()) { LibrarySongDuplicateResolver.realPath(it) }
        }
        // The exact source pass above already handled all source identities.
        val trackMatcher by lazy(LazyThreadSafetyMode.NONE) {
            PreparedTrackMatcher(librarySongs, checkCancellation, metadataOnlyFor = queue)
        }

        val retained = ArrayList<Song>(queue.size)
        val retainedOriginalIndices = ArrayList<Int>(queue.size)
        val removedOriginalIndices = ArrayList<Int>()
        val unresolvedOriginalIndices = ArrayList<Int>()
        queue.forEachIndexed { index, queuedSong ->
            if (index and 127 == 0) checkCancellation()
            val key = MediaIdentityResolver.stableKey(queuedSong)
            val match = songsByIdentity[key] ?: if (key in ambiguousSources || !queuedSong.uri.isLocalLocator()) {
                null
            } else {
                LibrarySongDuplicateResolver.realPath(queuedSong)?.let { songsByPath[it] }
                    ?: trackMatcher.resolve(
                        MediaIdentityResolver.trackMatchIdentity(queuedSong, includeSourceStableKey = false),
                        queuedSong.mediaKind,
                    ).takeIf { it.confidence == TrackMatchConfidence.Strong }?.song
            }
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
