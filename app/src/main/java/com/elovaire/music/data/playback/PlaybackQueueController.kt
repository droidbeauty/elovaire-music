package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.Player
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.LibrarySongDuplicateResolver
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal interface PlaybackQueueRuntime {
    val player: Player
    val state: PlaybackUiState
    val isReleased: Boolean get() = false

    fun publishState(state: PlaybackUiState)
    fun updateState()
    fun requestAudioFocus(): Boolean
    fun effectivePlayerGain(): Float
    fun cancelPauseFade(resetVolume: Boolean = true)
    fun clearInterruptionResumeState()
    fun recordManualPlaybackStart()
    fun stopAndClearQueue()
    fun resetAudioPathState()
    fun resetUnexpectedIdleRecoveryGuard()
    fun resolveCurrentQueueIndex(state: PlaybackUiState): Int
    fun scheduleAudioPathReevaluation(reason: String, delayMs: Long)
    fun requestFormatFailureReset()
    fun clearFailedPlaybackSongIds()
}

internal class PlaybackQueueController(
    private val runtime: PlaybackQueueRuntime,
    private val queueMetadataRefresher: PlaybackQueueMetadataRefresher,
    private val language: () -> AppLanguage = { AppLanguage.English },
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private var queueBackedByLibrary = false

    fun onLibraryQueueRestored() {
        queueBackedByLibrary = true
    }

    fun setQueue(
        songs: List<Song>,
        startIndex: Int,
        sourceLabel: String?,
        shuffleEnabled: Boolean,
        sourcePlaylistId: Long?,
        audioPathDelayMs: Long,
        libraryBacked: Boolean = true,
        startPositionMs: Long = 0L,
    ) {
        if (songs.isEmpty()) return
        val safeStartIndex = songs.safeStartIndex(startIndex)
        queueBackedByLibrary = libraryBacked
        prepareQueueReplacement(audioPathDelayMs)

        val player = runtime.player
        allowStrictModeDiskReads {
            // MediaSession metadata publication may synchronously ask MediaProvider to validate artwork URI grants.
            player.setMediaItems(
                songs.mapTo(ArrayList(songs.size)) { it.toPlaybackMediaItem(language()) },
                safeStartIndex,
                startPositionMs.coerceAtLeast(0L),
            )
        }
        player.shuffleModeEnabled = shuffleEnabled
        player.prepare()
        val shouldAutoPlay = runtime.requestAudioFocus()
        if (shouldAutoPlay) {
            player.volume = runtime.effectivePlayerGain()
            player.playWhenReady = true
            player.play()
        } else {
            player.playWhenReady = false
        }
        runtime.publishState(
            runtime.state.copy(
                queue = songs,
                currentIndex = safeStartIndex,
                sourceLabel = sourceLabel,
                transportShowsPause = shouldAutoPlay,
                sourcePlaylistId = sourcePlaylistId,
            ),
        )
        runtime.updateState()
    }

    fun stageExternalQueue(
        songs: List<Song>,
        startIndex: Int,
        sourceLabel: String?,
        sourcePlaylistId: Long?,
        audioPathDelayMs: Long,
        libraryBacked: Boolean = true,
    ) {
        if (songs.isEmpty()) return
        queueBackedByLibrary = libraryBacked
        prepareQueueReplacement(audioPathDelayMs)
        val state = runtime.state
        runtime.publishState(
            state.copy(
                queue = songs,
                currentIndex = songs.safeStartIndex(startIndex),
                sourceLabel = sourceLabel,
                sourcePlaylistId = sourcePlaylistId,
            ),
        )
    }

    private fun prepareQueueReplacement(audioPathDelayMs: Long) {
        runtime.clearFailedPlaybackSongIds()
        runtime.requestFormatFailureReset()
        runtime.cancelPauseFade(true)
        runtime.clearInterruptionResumeState()
        runtime.resetAudioPathState()
        runtime.scheduleAudioPathReevaluation("set-queue", audioPathDelayMs)
        runtime.resetUnexpectedIdleRecoveryGuard()
    }

    fun playQueueIndex(index: Int) {
        val state = runtime.state
        if (index !in state.queue.indices) return
        val player = runtime.player
        runtime.cancelPauseFade(true)
        runtime.recordManualPlaybackStart()
        runtime.clearInterruptionResumeState()
        player.seekToDefaultPosition(index)
        if (runtime.requestAudioFocus()) {
            player.volume = runtime.effectivePlayerGain()
            player.playWhenReady = true
            if (!player.isPlaying) {
                player.play()
            }
        } else {
            player.playWhenReady = false
        }
        runtime.updateState()
    }

    fun enqueueSong(song: Song) {
        val state = runtime.state
        val existingQueue = state.queue
        if (existingQueue.isEmpty() || runtime.player.mediaItemCount == 0) {
            setQueue(
                songs = listOf(song),
                startIndex = 0,
                sourceLabel = song.album,
                shuffleEnabled = false,
                sourcePlaylistId = null,
                audioPathDelayMs = 80L,
                libraryBacked = queueBackedByLibrary,
            )
            return
        }
        val player = runtime.player
        allowStrictModeDiskReads {
            // MediaSession metadata publication may synchronously ask MediaProvider to validate artwork URI grants.
            player.addMediaItem(song.toPlaybackMediaItem(language()))
        }
        runtime.publishState(state.copy(queue = existingQueue + song))
        runtime.updateState()
    }

    fun removeQueueIndex(index: Int) {
        val state = runtime.state
        val existingQueue = state.queue
        if (index !in existingQueue.indices) return
        if (existingQueue.size == 1) {
            runtime.stopAndClearQueue()
            return
        }
        val player = runtime.player
        runtime.cancelPauseFade(true)
        runtime.clearInterruptionResumeState()
        val currentIndex = runtime.resolveCurrentQueueIndex(state)
            .takeIf { it in existingQueue.indices }
            ?: state.currentIndex
        val shouldKeepPlaying = state.transportShowsPause || player.isPlaying || player.playWhenReady
        val updatedQueue = existingQueue.toMutableList().apply { removeAt(index) }
        player.removeMediaItem(index)
        val fallbackIndex = when {
            index < currentIndex -> currentIndex - 1
            currentIndex >= updatedQueue.size -> updatedQueue.lastIndex
            else -> currentIndex
        }.coerceIn(0, updatedQueue.lastIndex)
        runtime.publishState(
            state.copy(
                queue = updatedQueue,
                currentIndex = fallbackIndex,
                transportShowsPause = shouldKeepPlaying,
            ),
        )
        if (shouldKeepPlaying && runtime.requestAudioFocus()) {
            player.volume = runtime.effectivePlayerGain()
            player.playWhenReady = true
            if (!player.isPlaying) {
                player.play()
            }
        } else if (shouldKeepPlaying) {
            player.playWhenReady = false
        }
        runtime.updateState()
    }

    fun removeSongsFromQueue(songIds: Set<Long>) {
        if (songIds.isEmpty()) return
        val state = runtime.state
        val existingQueue = state.queue
        val removal = planQueueRemoval(existingQueue, songIds) ?: return
        val indicesToRemove = removal.indices
        val updatedQueue = removal.remaining
        if (updatedQueue.isEmpty()) {
            runtime.stopAndClearQueue()
            return
        }
        val player = runtime.player
        val shouldKeepPlaying = state.transportShowsPause || player.isPlaying || player.playWhenReady
        runtime.cancelPauseFade(true)
        runtime.clearInterruptionResumeState()
        val currentIndex = player.currentMediaItemIndex
        if (currentIndex in existingQueue.indices && indicesToRemove.binarySearch(currentIndex) < 0) {
            player.removeConsecutiveMediaItems(indicesToRemove)
        } else {
            indicesToRemove.asReversed().forEach(player::removeMediaItem)
        }
        runtime.publishState(
            state.copy(
                queue = updatedQueue,
                currentIndex = player.currentMediaItemIndex.coerceIn(0, updatedQueue.lastIndex),
                transportShowsPause = shouldKeepPlaying,
            ),
        )
        if (shouldKeepPlaying && runtime.requestAudioFocus()) {
            player.volume = runtime.effectivePlayerGain()
            player.playWhenReady = true
            if (!player.isPlaying) player.play()
        } else if (shouldKeepPlaying) {
            player.playWhenReady = false
        }
        runtime.updateState()
    }

    suspend fun refreshQueuedLibraryMetadataIfNeeded(
        updatedSongs: List<Song>,
        authoritative: Boolean = false,
        isCurrent: () -> Boolean = { true },
    ) {
        var state: PlaybackUiState
        var refreshedQueue: List<Song>?
        do {
            if (!isCurrent() || runtime.isReleased) return
            state = runtime.state
            if (state.queue.isEmpty()) return
            if (authoritative && queueBackedByLibrary) {
                reconcileAuthoritativeLibrary(updatedSongs, isCurrent)
                return
            }
            if (updatedSongs.isEmpty()) return
            val queue = state.queue
            refreshedQueue = withContext(defaultDispatcher) {
                val context = coroutineContext
                val lookup = prepareQueuedMetadataLookup(queue, updatedSongs) { context.ensureActive() }
                queueMetadataRefresher.refreshQueueIfNeeded(
                    queue, lookup.songsById, lookup.songsByIdentity, lookup.songsByPath,
                ) { context.ensureActive() }
            }
        } while (!runtime.isReleased && (runtime.state.queue !== state.queue || authoritative && queueBackedByLibrary))
        if (!isCurrent() || runtime.isReleased) return
        state = runtime.state
        refreshedQueue ?: return
        val player = runtime.player
        val currentIndex = runtime.resolveCurrentQueueIndex(state)
        val playbackActive = player.isPlaying || player.playWhenReady
        refreshedQueue.forEachIndexed { index, refreshedSong ->
            if (
                !state.queue[index].hasSamePlaybackMetadata(refreshedSong) &&
                index < player.mediaItemCount &&
                !(playbackActive && index == currentIndex)
            ) {
                player.replaceMediaItem(index, refreshedSong.toPlaybackMediaItem(language()))
            }
        }
        val previousCurrentSong = state.queue.getOrNull(currentIndex)
        val refreshedCurrentSong = refreshedQueue.getOrNull(currentIndex)
        val refreshedSourceLabel = refreshedSourceLabel(state, previousCurrentSong, refreshedCurrentSong)
        runtime.publishState(
            state.copy(
                queue = refreshedQueue,
                sourceLabel = refreshedSourceLabel,
            ),
        )
        runtime.updateState()
    }

    private suspend fun reconcileAuthoritativeLibrary(
        librarySongs: List<Song>,
        isCurrent: () -> Boolean,
    ) {
        var state: PlaybackUiState
        var reconciliation: PlaybackQueueReconciliation?
        do {
            if (!isCurrent() || runtime.isReleased || !queueBackedByLibrary) return
            state = runtime.state
            if (state.queue.isEmpty()) return
            reconciliation = withContext(defaultDispatcher) {
                val context = coroutineContext
                queueMetadataRefresher.reconcileQueue(state.queue, librarySongs) { context.ensureActive() }
            }
        } while (!runtime.isReleased && queueBackedByLibrary && runtime.state.queue !== state.queue)
        if (!isCurrent() || runtime.isReleased || !queueBackedByLibrary) return
        state = runtime.state
        reconciliation ?: return
        val player = runtime.player
        val oldCurrentIndex = runtime.resolveCurrentQueueIndex(state)
        val oldCurrentSong = state.queue.getOrNull(oldCurrentIndex)
        val currentWasRemoved = oldCurrentIndex in reconciliation.removedOriginalIndices
        val shouldKeepPlaying = state.transportShowsPause || player.isPlaying || player.playWhenReady

        removeReconciledMediaItems(player, state.queue.size, reconciliation.removedOriginalIndices, currentWasRemoved)
        if (reconciliation.queue.isEmpty()) {
            runtime.stopAndClearQueue()
            return
        }

        reconciliation.queue.forEachIndexed { newIndex, refreshedSong ->
            val oldIndex = reconciliation.retainedOriginalIndices[newIndex]
            if (
                !state.queue[oldIndex].hasSamePlaybackMetadata(refreshedSong) &&
                newIndex < player.mediaItemCount &&
                !(shouldKeepPlaying && !currentWasRemoved && oldIndex == oldCurrentIndex)
            ) {
                player.replaceMediaItem(newIndex, refreshedSong.toPlaybackMediaItem(language()))
            }
        }

        val newCurrentIndex = reconciledCurrentIndex(reconciliation, oldCurrentIndex, player, currentWasRemoved)
        if (currentWasRemoved) {
            player.seekToDefaultPosition(newCurrentIndex)
        }
        val refreshedCurrentSong = reconciliation.queue.getOrNull(newCurrentIndex)
        val refreshedSourceLabel = refreshedSourceLabel(state, oldCurrentSong, refreshedCurrentSong)
        runtime.publishState(
            state.copy(
                queue = reconciliation.queue,
                currentIndex = newCurrentIndex,
                sourceLabel = refreshedSourceLabel,
                transportShowsPause = shouldKeepPlaying,
            ),
        )
        if (shouldKeepPlaying && runtime.requestAudioFocus()) {
            player.volume = runtime.effectivePlayerGain()
            player.playWhenReady = true
            if (!player.isPlaying) player.play()
        } else if (shouldKeepPlaying) {
            player.playWhenReady = false
        }
        runtime.updateState()
    }
}

private fun refreshedSourceLabel(state: PlaybackUiState, previousSong: Song?, refreshedSong: Song?): String? = when {
    state.sourcePlaylistId != null -> state.sourceLabel
    state.sourceLabel == previousSong?.album -> refreshedSong?.album
    else -> state.sourceLabel
}

private fun removeReconciledMediaItems(player: Player, queueSize: Int, removedIndices: List<Int>, currentWasRemoved: Boolean) {
    if (
        !currentWasRemoved &&
        player.currentMediaItemIndex.let { it in 0 until queueSize && it !in removedIndices }
    ) {
        val mediaItemCount = player.mediaItemCount
        player.removeConsecutiveMediaItems(removedIndices.takeWhile { it < mediaItemCount })
    } else {
        removedIndices.asReversed().forEach { index ->
            if (index < player.mediaItemCount) player.removeMediaItem(index)
        }
    }
}

private fun reconciledCurrentIndex(
    reconciliation: PlaybackQueueReconciliation,
    oldCurrentIndex: Int,
    player: Player,
    currentWasRemoved: Boolean,
): Int = if (!currentWasRemoved) {
    reconciliation.retainedOriginalIndices.indexOf(oldCurrentIndex)
        .takeIf { it >= 0 }
        ?: player.currentMediaItemIndex
} else {
    reconciliation.retainedOriginalIndices.indexOfFirst { it > oldCurrentIndex }
        .takeIf { it >= 0 }
        ?: reconciliation.queue.lastIndex
}.coerceIn(reconciliation.queue.indices)

internal fun List<Song>.safeStartIndex(startIndex: Int): Int = startIndex.coerceIn(indices)

private data class QueuedMetadataLookup(
    val songsById: Map<Long, Song>,
    val songsByIdentity: Map<String, Song>,
    val songsByPath: Map<String, Song>,
)

private fun prepareQueuedMetadataLookup(
    queue: List<Song>,
    updatedSongs: List<Song>,
    checkCancellation: () -> Unit,
): QueuedMetadataLookup {
    val queuedIds = hashSetOf<Long>()
    val queuedIdentities = hashSetOf<String>()
    val queuedPaths = hashSetOf<String>()
    queue.forEachIndexed { index, song ->
        if (index and 127 == 0) checkCancellation()
        queuedIds += song.id
        queuedIdentities += MediaIdentityResolver.stableKey(song)
        LibrarySongDuplicateResolver.realPath(song)?.let(queuedPaths::add)
    }
    val songsById = LinkedHashMap<Long, Song>(queuedIds.size)
    val ambiguousIds = hashSetOf<Long>()
    val songsByIdentity = LinkedHashMap<String, Song>()
    val songsByPath = LinkedHashMap<String, Song>()
    val ambiguousIdentities = hashSetOf<String>()
    val ambiguousPaths = hashSetOf<String>()
    updatedSongs.forEachIndexed { index, song ->
        if (index and 127 == 0) checkCancellation()
        if (song.id in queuedIds) songsById.putUnique(song.id, song, ambiguousIds)
        val identity = MediaIdentityResolver.stableKey(song)
        if (identity in queuedIdentities) songsByIdentity.putUnique(identity, song, ambiguousIdentities)
        if (queuedPaths.isNotEmpty()) {
            val path = LibrarySongDuplicateResolver.realPath(song)
            if (path != null && path in queuedPaths) songsByPath.putUnique(path, song, ambiguousPaths)
        }
    }
    return QueuedMetadataLookup(songsById, songsByIdentity, songsByPath)
}

internal class QueueRemoval(val indices: List<Int>, val remaining: List<Song>)

internal fun planQueueRemoval(queue: List<Song>, songIds: Set<Long>): QueueRemoval? {
    val indices = queue.indices.filter { queue[it].id in songIds }
    if (indices.isEmpty()) return null
    if (indices.size == queue.size) return QueueRemoval(indices, emptyList())
    val remaining = ArrayList<Song>(queue.size - indices.size)
    var next = 0
    for (removed in indices) {
        while (next < removed) remaining.add(queue[next++])
        next++
    }
    while (next < queue.size) remaining.add(queue[next++])
    return QueueRemoval(indices, remaining)
}

private fun Player.removeConsecutiveMediaItems(indices: List<Int>) {
    if (indices.isEmpty()) return
    var end = indices.last() + 1
    var start = end - 1
    for (index in indices.lastIndex - 1 downTo 0) {
        val next = indices[index]
        if (next == start - 1) {
            start = next
        } else {
            removeMediaItems(start, end)
            start = next
            end = next + 1
        }
    }
    removeMediaItems(start, end)
}
