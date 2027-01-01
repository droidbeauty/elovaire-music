package elovaire.music.droidbeauty.app.data.library

import androidx.collection.MutableLongSet
import elovaire.music.droidbeauty.app.domain.model.LibrarySnapshot
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.Locale

internal data class LibrarySongPatchResult(
    val state: LibraryContentState,
    val changeSet: LibraryChangeSet,
)

internal class LibrarySnapshotPublisher(
    private val publish: (LibraryContentState) -> Unit,
    private val currentState: () -> LibraryContentState,
) {
    fun stateForSnapshot(
        snapshot: LibrarySnapshot,
        removingSongIds: Set<Long>,
        removingAlbumIds: Set<Long>,
    ): LibraryContentState {
        val current = currentState()
        val contentRevision = snapshot.contentRevision.ifBlank {
            librarySongsContentRevision(snapshot.songs)
        }
        return LibraryContentState(
            songs = snapshot.songs,
            albums = snapshot.albums,
            audiobooks = snapshot.audiobooks,
            removingSongIds = removingSongIds,
            removingAlbumIds = removingAlbumIds,
            contentRevision = contentRevision,
            // The content revision includes every field used by the portable projection.
            portableMediaIdentityRevision = if (
                contentRevision == current.contentRevision && current.portableMediaIdentityRevision.isNotBlank()
            ) {
                current.portableMediaIdentityRevision
            } else {
                MediaIdentityResolver.portableIdentityRevision(snapshot.songs)
            },
        )
    }

    fun publishState(nextState: LibraryContentState) {
        if (!hasSamePublishedState(currentState(), nextState)) {
            publish(nextState)
        }
    }

    /**
     * Applies verified metadata changes without rebuilding unrelated albums.
     * Scan snapshots are assembled from source-deduplicated songs, while mutation results
     * already contain authoritative replacement Song instances.
     */
    fun patchSongs(
        editedSongs: List<Song>,
        removingSongIds: Set<Long>,
        removingAlbumIds: Set<Long>,
        publishResult: Boolean = true,
    ): LibrarySongPatchResult {
        if (editedSongs.isEmpty()) return LibrarySongPatchResult(currentState(), LibraryChangeSet.Empty)
        val current = currentState()
        val replacementsByPosition = changedSongReplacements(editedSongs, current.songs)
        val replacementPositions = replacementsByPosition.keys.sorted()
        if (replacementPositions.isEmpty()) {
            val next = current.copy(removingSongIds = removingSongIds, removingAlbumIds = removingAlbumIds)
            if (publishResult) publishState(next)
            return LibrarySongPatchResult(next, LibraryChangeSet.Empty)
        }
        val updatedSongs = current.songs.toMutableList()
        replacementPositions.forEach { position ->
            updatedSongs[position] = replacementsByPosition.getValue(position)
        }
        val canonicalUpdatedSongs = LibrarySnapshotAssembler.canonicalizeAlbumIdsAfterPatch(
            previousSongs = current.songs,
            updatedSongs = updatedSongs,
            changedPositions = replacementPositions,
        )
        val changedPositions = if (canonicalUpdatedSongs === updatedSongs) {
            replacementPositions
        } else {
            current.songs.indices.filter { position ->
                position in replacementsByPosition || current.songs[position] != canonicalUpdatedSongs[position]
            }
        }
        val patches = changedPositions.map { position ->
            LibrarySongPatch(
                before = current.songs[position],
                after = canonicalUpdatedSongs[position],
            )
        }
        val changeSet = LibraryChangeSetCalculator.fromPatches(patches)

        val affectedAlbumIds = buildSet {
            changedPositions.forEach { position -> add(current.songs[position].albumId) }
            changedPositions.forEach { position -> add(canonicalUpdatedSongs[position].albumId) }
        }
        val singleAlbum = affectedAlbumIds.singleOrNull()
        fun affected(id: Long) = if (singleAlbum != null) id == singleAlbum else id in affectedAlbumIds
        // Preserve the original album traversal order when songs move between albums.
        val groups = HashMap<Long, MutableList<Song>>()
        var hasAudiobooks = false
        current.songs.forEachIndexed { index, original ->
            val updated = canonicalUpdatedSongs[index]
            if (updated.mediaKind == AudioMediaKind.Audiobook) hasAudiobooks = true
            else if (affected(original.albumId)) {
                groups.getOrPut(original.albumId) { ArrayList() }.add(updated)
            }
        }
        val affectedSongsByAlbum = if (patches.any { it.before.albumId != it.after.albumId }) {
            affectedAlbumIds.asSequence().flatMap { groups[it].orEmpty() }.groupBy(Song::albumId)
        } else groups
        val rebuiltAlbums = affectedAlbumIds.mapNotNull { affectedSongsByAlbum[it]?.let(::buildAlbum) }
        val updatedAlbums = current.albums.filterNotTo(ArrayList(current.albums.size)) { affected(it.id) }
        rebuiltAlbums.sortedWith(ALBUM_COMPARATOR).forEach { album ->
            val insertionPoint = updatedAlbums.binarySearch(album, ALBUM_COMPARATOR).let { index ->
                if (index >= 0) index else -index - 1
            }
            updatedAlbums.add(insertionPoint, album)
        }
        val audiobookCatalog = if (
                audiobookContentChanged(
                    previousSongs = current.songs,
                    updatedSongs = canonicalUpdatedSongs,
                    changedPositions = changedPositions,
                    globalCanonicalization = canonicalUpdatedSongs !== updatedSongs,
                ) ||
                (current.audiobooks.isEmpty() && hasAudiobooks)
        ) {
            AudiobookCatalog.build(canonicalUpdatedSongs)
        } else {
            current.audiobooks
        }
        val nextState = LibraryContentState(
            songs = canonicalUpdatedSongs,
            albums = updatedAlbums,
            audiobooks = audiobookCatalog,
            removingSongIds = removingSongIds,
            removingAlbumIds = removingAlbumIds,
            contentRevision = libraryPatchedContentRevision(
                previousRevision = current.contentRevision,
                patches = patches,
            ),
            portableMediaIdentityRevision = if (
                current.portableMediaIdentityRevision.isNotBlank() &&
                    patches.none { patch -> MediaIdentityResolver.portableIdentityChanged(patch.before, patch.after) }
            ) {
                current.portableMediaIdentityRevision
            } else {
                MediaIdentityResolver.portableIdentityRevision(canonicalUpdatedSongs)
            },
        )
        if (publishResult && !hasSamePublishedState(current, nextState)) publish(nextState)
        return LibrarySongPatchResult(nextState, changeSet)
    }

    private fun changedSongReplacements(editedSongs: List<Song>, currentSongs: List<Song>): Map<Int, Song> {
        // A patch replaces the song list. Index only its requested identities, and
        // stop once each has its first match. IDs are a fallback for relocated files.
        val keys = editedSongs.map { MediaIdentityResolver.stableKey(it) }
        val missing = keys.toHashSet()
        val byKey = HashMap<String, Int>()
        // The numeric URI segment is a cheap rejection filter, never the source identity.
        val mediaIds = if (keys.size < currentSongs.size / 2 && keys.all { it.startsWith("mediastore:") }) {
            MutableLongSet(keys.size).apply {
                keys.forEach { add(it.substringAfterLast(':').toLong()) }
            }
        } else null
        for ((index, song) in currentSongs.withIndex()) {
            if (mediaIds != null) {
                val id = song.uri.lastPathSegment?.toLongOrNull() ?: continue
                if (id !in mediaIds) continue
            }
            val key = MediaIdentityResolver.stableKey(song)
            if (missing.remove(key)) byKey[key] = index
            if (missing.isEmpty()) break
        }
        val byId = HashMap<Long, Int>()
        if (missing.isNotEmpty()) {
            val fallbackIds = hashSetOf<Long>()
            editedSongs.forEachIndexed { index, song ->
                if (keys[index] in missing) fallbackIds.add(song.id)
            }
            currentSongs.forEachIndexed { index, song ->
                if (song.id in fallbackIds && byId.putIfAbsent(song.id, index) != null) {
                    byId.remove(song.id)
                    fallbackIds.remove(song.id)
                }
            }
        }
        val replacements = hashMapOf<Int, Song>()
        editedSongs.forEachIndexed { index, edited ->
            val position = byKey[keys[index]] ?: byId[edited.id]
            if (position != null) replacements[position] = edited
        }
        replacements.entries.removeAll { (position, song) -> currentSongs[position] == song }
        return replacements
    }

    fun snapshotOf(state: LibraryContentState): LibrarySnapshot {
        return LibrarySnapshot(
            songs = state.songs,
            albums = state.albums,
            audiobooks = state.audiobooks,
            contentRevision = state.contentRevision.ifBlank {
                librarySongsContentRevision(state.songs)
            },
        )
    }

    private fun hasSamePublishedState(
        current: LibraryContentState,
        next: LibraryContentState,
    ): Boolean {
        // The revision is calculated from the complete canonical song representation. Once it
        // is present, comparing it avoids walking every song and every derived album on each
        // publication. Removal markers remain independent transient state.
        return if (
            current.contentRevision.isNotBlank() &&
                current.contentRevision == next.contentRevision
        ) {
            current.removingSongIds == next.removingSongIds &&
                current.removingAlbumIds == next.removingAlbumIds &&
                current.playbackEvidence == next.playbackEvidence
        } else if (current.contentRevision != next.contentRevision) {
            false
        } else {
            current == next
        }
    }

    private fun audiobookContentChanged(
        previousSongs: List<Song>,
        updatedSongs: List<Song>,
        changedPositions: List<Int>,
        globalCanonicalization: Boolean,
    ): Boolean {
        val positions = if (globalCanonicalization) previousSongs.indices else changedPositions
        return positions.any { index ->
            val previous = previousSongs[index]
            val updated = updatedSongs[index]
            (previous.mediaKind == AudioMediaKind.Audiobook || updated.mediaKind == AudioMediaKind.Audiobook) &&
                previous != updated
        }
    }

    private companion object {
        val ALBUM_COMPARATOR: Comparator<Album> = compareBy(
            { it.artist.lowercase(Locale.ROOT) },
            { it.title.lowercase(Locale.ROOT) },
        )
    }
}
