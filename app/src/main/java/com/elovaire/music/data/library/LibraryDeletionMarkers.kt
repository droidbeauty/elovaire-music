package elovaire.music.droidbeauty.app.data.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class LibraryDeletionMarkers {
    val pendingSongIds = MutableStateFlow<Set<Long>>(emptySet())
    val pendingAlbumIds = MutableStateFlow<Set<Long>>(emptySet())
    val confirmedSongIds = MutableStateFlow<Set<Long>>(emptySet())

    fun markSongs(ids: Collection<Long>) {
        if (ids.isNotEmpty()) pendingSongIds.update { it + ids }
    }

    fun markAlbums(ids: Collection<Long>) {
        if (ids.isNotEmpty()) pendingAlbumIds.update { it + ids }
    }

    fun clearSongs(ids: Collection<Long>) {
        pendingSongIds.clearPending(ids)
    }

    fun clearAlbums(ids: Collection<Long>) {
        pendingAlbumIds.clearPending(ids)
    }

    private fun MutableStateFlow<Set<Long>>.clearPending(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val removed = if (ids is Set<Long>) ids else ids.toSet()
        update { pending ->
            when {
                pending.isEmpty() -> pending
                pending.size <= removed.size && removed.containsAll(pending) -> emptySet()
                else -> pending - removed
            }
        }
    }

    fun suppressingSongIds(): Set<Long> {
        val pending = pendingSongIds.value
        val confirmed = confirmedSongIds.value
        return when {
            pending.isEmpty() -> confirmed
            confirmed.isEmpty() -> pending
            else -> pending + confirmed
        }
    }

    fun confirmDeletedSongs(ids: Collection<Long>) {
        if (ids.isNotEmpty()) confirmedSongIds.update { it + ids }
    }

    fun clearConfirmedSongs(observed: Set<Long>, resolved: Set<Long>) {
        if (resolved.isNotEmpty()) confirmedSongIds.update { if (it == observed) it - resolved else it }
    }

    fun clear() {
        pendingSongIds.value = emptySet()
        pendingAlbumIds.value = emptySet()
        confirmedSongIds.value = emptySet()
    }
}
