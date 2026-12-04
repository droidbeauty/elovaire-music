package elovaire.music.droidbeauty.app.ui.screens

import elovaire.music.droidbeauty.app.domain.model.Playlist

internal data class PlaylistEditDraft(
    val playlistId: Long,
    val originalSongIds: List<Long>,
    val songIds: List<Long>,
    val markedForRemoval: Set<Int> = emptySet(),
) {
    val dirty: Boolean
        get() = songIds != originalSongIds || markedForRemoval.isNotEmpty()

    val finalSongIds: List<Long>
        get() = songIds.filterIndexed { index, _ -> index !in markedForRemoval }

    fun addSongs(ids: List<Long>): PlaylistEditDraft = copy(
        songIds = songIds + ids.distinct().filterNot(songIds.toSet()::contains),
    )

    fun toggleRemoval(index: Int): PlaylistEditDraft = copy(
        markedForRemoval = if (index in markedForRemoval) {
            markedForRemoval - index
        } else {
            markedForRemoval + index
        },
    )

    fun removeMarked(): PlaylistEditDraft = copy(
        songIds = finalSongIds,
        markedForRemoval = emptySet(),
    )

    fun move(fromIndex: Int, delta: Int): PlaylistEditDraft {
        if (fromIndex !in songIds.indices || delta == 0) return this
        val targetIndex = (fromIndex + delta).coerceIn(0, songIds.lastIndex)
        if (targetIndex == fromIndex) return this
        return copy(
            songIds = songIds.toMutableList().apply {
                add(targetIndex, removeAt(fromIndex))
            },
            markedForRemoval = markedForRemoval.mapTo(mutableSetOf()) { index ->
                when {
                    index == fromIndex -> targetIndex
                    fromIndex < targetIndex && index in (fromIndex + 1)..targetIndex -> index - 1
                    targetIndex < fromIndex && index in targetIndex until fromIndex -> index + 1
                    else -> index
                }
            },
        )
    }

    companion object {
        fun fromPersisted(playlist: Playlist): PlaylistEditDraft = PlaylistEditDraft(
            playlistId = playlist.id,
            originalSongIds = playlist.songIds,
            songIds = playlist.songIds,
        )
    }
}
