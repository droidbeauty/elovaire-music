package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.domain.kernel.normalizePlaybackQueue
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import elovaire.music.droidbeauty.app.domain.model.Song

@UnstableApi
internal class PlaybackStateReducer(
    private val playerProvider: () -> Player,
    private val onRecentPlaybackChanged: (
        songIds: List<Long>,
        albumIds: List<Long>,
        lastPlayedCollectionKind: PlaybackCollectionKind?,
        lastPlayedCollectionId: Long?,
    ) -> Unit,
) {
    var lastRecordedSongId: Long? = null
        private set
    var lastKnownQueueIndex: Int = -1
        private set
    var lastKnownPositionMs: Long = 0L
        private set

    fun clearCurrentSongTracking() {
        lastRecordedSongId = null
    }

    fun reduce(
        existingState: PlaybackUiState,
        isPauseTransitioningToStopped: Boolean,
        resolvedQueueIndex: Int,
        displayedVolume: Float,
    ): PlaybackUiState {
        val player = playerProvider()
        val normalizedQueue = normalizePlaybackQueue(
            queueSize = existingState.queue.size,
            currentIndex = resolvedQueueIndex,
            sourcePlaylistId = existingState.sourcePlaylistId,
        )
        val currentIndex = normalizedQueue.currentIndex
        val currentSong = existingState.queue.getOrNull(currentIndex)
        if (currentIndex >= 0) {
            lastKnownQueueIndex = currentIndex
            lastKnownPositionMs = player.currentPosition.coerceAtLeast(0L)
        }
        val hasNewSong = currentSong != null && currentSong.id != lastRecordedSongId
        val recentSongIds = if (hasNewSong) {
            lastRecordedSongId = currentSong.id
            pushRecentId(currentSong.id, existingState.recentSongIds)
        } else {
            existingState.recentSongIds
        }
        val recentAlbumIds = if (hasNewSong) {
            pushRecentId(currentSong.albumId, existingState.recentAlbumIds)
        } else {
            existingState.recentAlbumIds
        }
        val currentCollectionKind = if (normalizedQueue.sourcePlaylistId != null) {
            PlaybackCollectionKind.Playlist
        } else {
            PlaybackCollectionKind.Album
        }
        val currentCollectionId = normalizedQueue.sourcePlaylistId ?: currentSong?.albumId
        val collectionChanged = currentSong != null && (
            existingState.lastPlayedCollectionKind != currentCollectionKind ||
                existingState.lastPlayedCollectionId != currentCollectionId
            )
        val updateCollection = hasNewSong || collectionChanged
        val lastPlayedCollectionKind = if (updateCollection) {
            currentCollectionKind
        } else {
            existingState.lastPlayedCollectionKind
        }
        val lastPlayedCollectionId = if (updateCollection) {
            currentCollectionId
        } else {
            existingState.lastPlayedCollectionId
        }
        if (currentSong == null) {
            lastRecordedSongId = null
        }

        return existingState.copy(
            currentIndex = currentIndex,
            sourcePlaylistId = normalizedQueue.sourcePlaylistId,
            isPlaying = if (isPauseTransitioningToStopped) false else player.isPlaying,
            transportShowsPause = !isPauseTransitioningToStopped &&
                currentSong != null &&
                player.playWhenReady,
            repeatMode = player.repeatMode.toPlaybackRepeatMode(),
            shuffleEnabled = player.shuffleModeEnabled,
            sourceLabel = existingState.sourceLabel ?: currentSong?.album,
            volume = displayedVolume,
            audioSessionId = player.audioSessionId.takeIf { it > 0 } ?: 0,
            hasDolbyAtmosContent = currentSong != null && hasSelectedDolbyAtmosTrack(player.currentTracks),
            recentSongIds = recentSongIds,
            recentAlbumIds = recentAlbumIds,
            lastPlayedCollectionKind = lastPlayedCollectionKind,
            lastPlayedCollectionId = lastPlayedCollectionId,
        )
    }

    fun notifyRecentPlaybackChanged(
        updatedState: PlaybackUiState,
        existingState: PlaybackUiState,
    ) {
        if (
            updatedState.recentSongIds != existingState.recentSongIds ||
            updatedState.recentAlbumIds != existingState.recentAlbumIds ||
            updatedState.lastPlayedCollectionKind != existingState.lastPlayedCollectionKind ||
            updatedState.lastPlayedCollectionId != existingState.lastPlayedCollectionId
        ) {
            onRecentPlaybackChanged(
                updatedState.recentSongIds,
                updatedState.recentAlbumIds,
                updatedState.lastPlayedCollectionKind,
                updatedState.lastPlayedCollectionId,
            )
        }
    }

    fun resolveCurrentQueueIndex(existingState: PlaybackUiState): Int {
        val player = playerProvider()
        val playerIndex = player.currentMediaItemIndex.takeIf { it >= 0 }
        if (playerIndex != null) return playerIndex

        val playerMediaId = player.currentMediaItem?.mediaId?.toLongOrNull()
        if (playerMediaId != null) {
            val matchedQueueIndex = existingState.queue.indexOfFirst { it.id == playerMediaId }
            if (matchedQueueIndex >= 0) return matchedQueueIndex
        }

        val fallbackIndex = existingState.currentIndex
        return fallbackIndex.takeIf { it in existingState.queue.indices } ?: -1
    }

    private fun pushRecentId(
        id: Long,
        existing: List<Long>,
    ): List<Long> {
        return buildList {
            add(id)
            existing.asSequence()
                .filter { it != id }
                .take(MAX_HISTORY_ITEMS - 1)
                .forEach(::add)
        }
    }

    private companion object {
        const val MAX_HISTORY_ITEMS = 12
    }
}

internal fun hasSelectedDolbyAtmosTrack(tracks: Tracks): Boolean = tracks.groups.any { group ->
    group.type == C.TRACK_TYPE_AUDIO && (0 until group.length).any { index ->
        isDolbyAtmosAudioTrack(group.isTrackSelected(index), group.getTrackFormat(index).sampleMimeType)
    }
}

internal fun isDolbyAtmosAudioTrack(selected: Boolean, mimeType: String?): Boolean =
    selected && mimeType == MimeTypes.AUDIO_E_AC3_JOC

/** An empty track list is still loading; a selected track may be playable beyond its reported capability. */
internal fun hasUnplayableAudioTracks(tracks: Tracks): Boolean =
    tracks.containsType(C.TRACK_TYPE_AUDIO) &&
        !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO) &&
        !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
