package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

@UnstableApi
internal abstract class PlaybackQueueCommandGuard(
    delegate: Player,
    protected val allowsAccess: () -> Boolean,
) : ForwardingPlayer(delegate) {
    // ForwardingPlayer otherwise sends queue mutations directly to the live player.
    override fun setMediaItems(mediaItems: List<MediaItem>) {
        if (allowsAccess()) super.setMediaItems(mediaItems)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        if (allowsAccess()) super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (allowsAccess()) super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        if (allowsAccess()) super.setMediaItem(mediaItem)
    }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
        if (allowsAccess()) super.setMediaItem(mediaItem, startPositionMs)
    }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
        if (allowsAccess()) super.setMediaItem(mediaItem, resetPosition)
    }

    override fun addMediaItem(mediaItem: MediaItem) {
        if (allowsAccess()) super.addMediaItem(mediaItem)
    }

    override fun addMediaItem(index: Int, mediaItem: MediaItem) {
        if (allowsAccess()) super.addMediaItem(index, mediaItem)
    }

    override fun addMediaItems(mediaItems: List<MediaItem>) {
        if (allowsAccess()) super.addMediaItems(mediaItems)
    }

    override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
        if (allowsAccess()) super.addMediaItems(index, mediaItems)
    }

    override fun moveMediaItem(currentIndex: Int, newIndex: Int) {
        if (allowsAccess()) super.moveMediaItem(currentIndex, newIndex)
    }

    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
        if (allowsAccess()) super.moveMediaItems(fromIndex, toIndex, newIndex)
    }

    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) {
        if (allowsAccess()) super.replaceMediaItem(index, mediaItem)
    }

    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) {
        if (allowsAccess()) super.replaceMediaItems(fromIndex, toIndex, mediaItems)
    }

    override fun removeMediaItem(index: Int) {
        if (allowsAccess()) super.removeMediaItem(index)
    }

    override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
        if (allowsAccess()) super.removeMediaItems(fromIndex, toIndex)
    }

    override fun clearMediaItems() {
        if (allowsAccess()) super.clearMediaItems()
    }
}

@UnstableApi
internal class PlaybackExternalCommandGateway(
    delegate: Player,
    private val dispatchPlaybackCommand: (PlaybackCommand, PlaybackCommandOrigin) -> Unit,
    private val seek: (Long) -> Unit,
    private val skipNext: () -> Unit,
    private val skipPrevious: () -> Unit,
    allowsAccess: () -> Boolean,
) : PlaybackQueueCommandGuard(delegate, allowsAccess) {
    // Keep teardown commands available while access is being checked.
    override fun prepare() {
        if (allowsAccess()) super.prepare()
    }

    override fun setRepeatMode(repeatMode: Int) {
        if (allowsAccess()) super.setRepeatMode(repeatMode)
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (allowsAccess()) super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    override fun seekToDefaultPosition() {
        if (allowsAccess()) super.seekToDefaultPosition()
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (allowsAccess()) super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (allowsAccess()) super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekBack() {
        if (allowsAccess()) super.seekBack()
    }

    override fun seekForward() {
        if (allowsAccess()) super.seekForward()
    }

    override fun seekToPrevious() {
        if (allowsAccess()) super.seekToPrevious()
    }

    override fun seekToNext() {
        if (allowsAccess()) super.seekToNext()
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        if (allowsAccess()) super.setPlaybackParameters(playbackParameters)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (allowsAccess()) super.setPlaybackSpeed(speed)
    }

    override fun setTrackSelectionParameters(parameters: TrackSelectionParameters) {
        if (allowsAccess()) super.setTrackSelectionParameters(parameters)
    }

    override fun setPlaylistMetadata(mediaMetadata: MediaMetadata) {
        if (allowsAccess()) super.setPlaylistMetadata(mediaMetadata)
    }

    override fun play() {
        if (!allowsAccess()) return
        dispatchPlaybackCommand(PlaybackCommand.Play, PlaybackCommandOrigin.ExternalController)
    }

    override fun pause() {
        dispatchPlaybackCommand(PlaybackCommand.Pause, PlaybackCommandOrigin.ExternalController)
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady && !allowsAccess()) return
        dispatchPlaybackCommand(
            if (playWhenReady) PlaybackCommand.Play else PlaybackCommand.Pause,
            PlaybackCommandOrigin.ExternalController,
        )
    }

    override fun seekTo(positionMs: Long) {
        if (!allowsAccess()) return
        seek(positionMs)
    }

    override fun seekToNextMediaItem() {
        if (!allowsAccess()) return
        skipNext()
    }

    override fun seekToPreviousMediaItem() {
        if (!allowsAccess()) return
        skipPrevious()
    }
}
