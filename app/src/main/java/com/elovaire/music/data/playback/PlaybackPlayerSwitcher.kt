package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.exoplayer.ExoPlayer
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import kotlinx.coroutines.CancellationException

internal class PlaybackPlayerSwitcher(
    private val createPlayer: (Boolean) -> ExoPlayer,
    private val releasePlayer: (ExoPlayer) -> Unit,
    private val attachPlayerObservers: (ExoPlayer) -> Unit,
    private val detachPlayerObservers: (ExoPlayer) -> Unit,
    private val onPlayerReplaced: (ExoPlayer) -> Unit,
    private val applyPreferredAudioDevice: (Boolean) -> Unit,
    private val targetPlayerOutputGain: (Boolean) -> Float,
    private val language: () -> AppLanguage = { AppLanguage.English },
) {
    fun switchPlayerAudioPath(
        currentPlayer: ExoPlayer,
        queueSnapshot: List<Song>,
        useDirectPlayback: Boolean,
        playbackSnapshot: PlaybackSnapshot = PlaybackSnapshot.from(currentPlayer),
    ): ExoPlayer {
        var replacementPlayer: ExoPlayer? = null
        var handoffStarted = false
        var publicationAttempted = false
        var pausedOriginal = false
        val result = runCatching {
            val replacement = createPlayer(!useDirectPlayback)
            replacementPlayer = replacement
            replacement.volume = targetPlayerOutputGain(useDirectPlayback)
            replacement.repeatMode = currentPlayer.repeatMode
            replacement.shuffleModeEnabled = currentPlayer.shuffleModeEnabled
            replacement.playbackParameters = playbackSnapshot.playbackParameters
            if (queueSnapshot.isNotEmpty()) {
                replacement.setMediaItems(
                    queueSnapshot.map { it.toPlaybackMediaItem(language()) },
                    playbackSnapshot.currentIndex.coerceIn(0, queueSnapshot.lastIndex),
                    playbackSnapshot.positionMs,
                )
                replacement.prepare()
            }
            // Attaching the candidate advances the single observer generation, even if registration fails.
            handoffStarted = true
            detachPlayerObservers(currentPlayer)
            attachPlayerObservers(replacement)
            publicationAttempted = true
            onPlayerReplaced(replacement)
            applyPreferredAudioDevice(true)
            if (queueSnapshot.isNotEmpty() && playbackSnapshot.playWhenReady) {
                pausedOriginal = currentPlayer.playWhenReady
                if (pausedOriginal) currentPlayer.pause()
                replacement.play()
            }
            replacement
        }.getOrElse { failure ->
            if (publicationAttempted) {
                runCatching { onPlayerReplaced(currentPlayer) }
            }
            if (handoffStarted) {
                replacementPlayer?.let { runCatching { detachPlayerObservers(it) } }
            }
            replacementPlayer?.let { runCatching { releasePlayer(it) } }
            if (pausedOriginal) runCatching { currentPlayer.play() }
            if (handoffStarted) {
                runCatching { attachPlayerObservers(currentPlayer) }
            }
            if (failure !is RuntimeException || failure is CancellationException) throw failure
            currentPlayer
        }
        if (result !== currentPlayer) {
            runCatching { releasePlayer(currentPlayer) }
        }
        return result
    }
}
