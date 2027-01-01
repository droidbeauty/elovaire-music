package elovaire.music.droidbeauty.app.data.tags

import android.net.Uri
import elovaire.music.droidbeauty.app.data.audio.EmbeddedDescriptionMetadata
import elovaire.music.droidbeauty.app.domain.model.Song

internal data class TagEditPlan(
    val song: Song,
    val trackEdit: EditableAlbumTrack?,
    val hasAlbumLevelChanges: Boolean,
    val artworkChanged: Boolean,
) {
    val requiresMutation: Boolean = trackEdit != null || hasAlbumLevelChanges || artworkChanged
}

internal object TagEditPlanner {
    fun validationFailure(request: TagMutationRequest): TagEditValidationFailure? {
        val remaining = HashSet<Long>(request.songs.size)
        for (song in request.songs) {
            if (song.id == 0L || !remaining.add(song.id)) return TagEditValidationFailure.InvalidTrackSelection
        }
        for (track in request.tracks) {
            if (!remaining.remove(track.songId)) return TagEditValidationFailure.InvalidTrackSelection
            if (track.trackNumber !in VALID_TAG_NUMBER_RANGE || track.discNumber !in VALID_TAG_NUMBER_RANGE) {
                return TagEditValidationFailure.InvalidTrackNumber
            }
            if (track.title.length > MAX_TAG_TEXT_LENGTH || track.artist.length > MAX_TAG_TEXT_LENGTH) {
                return TagEditValidationFailure.TextTooLong
            }
        }
        if (request.collectionTitle.tooLong() || request.collectionArtist.tooLong() || request.genre.tooLong()) {
            return TagEditValidationFailure.TextTooLong
        }
        if ((request.collectionDescription as? TagFieldEdit.Value<String>)
                ?.value
                ?.length
                ?.let { it > EmbeddedDescriptionMetadata.MAX_CHARACTERS } == true
        ) {
            return TagEditValidationFailure.TextTooLong
        }
        if (request.coverArtBytes?.size?.let { it > MAX_TAG_ARTWORK_BYTES } == true) {
            return TagEditValidationFailure.ArtworkTooLarge
        }
        return null
    }

    fun plansFor(request: TagMutationRequest): List<TagEditPlan> {
        val trackEditsById = request.tracks.associateBy(EditableAlbumTrack::songId)
        val hasAlbumLevelChanges = request.hasAlbumLevelChanges()
        val artworkChanged = request.coverArtUri != null || request.coverArtBytes != null
        return request.songs.mapNotNull { song ->
            TagEditPlan(
                song = song,
                trackEdit = trackEditsById[song.id],
                hasAlbumLevelChanges = hasAlbumLevelChanges,
                artworkChanged = artworkChanged,
            ).takeIf(TagEditPlan::requiresMutation)
        }
    }
}

internal enum class TagEditValidationFailure {
    InvalidTrackSelection,
    InvalidTrackNumber,
    TextTooLong,
    ArtworkTooLarge,
}

internal fun TagMutationRequest.mutatedUris(): List<Uri> {
    if (hasAlbumLevelChanges() || coverArtUri != null || coverArtBytes != null) return songs.map(Song::uri)
    if (tracks.isEmpty()) return emptyList()
    val editedIds = tracks.mapTo(HashSet(tracks.size), EditableAlbumTrack::songId)
    return songs.mapNotNull { song -> if (song.id in editedIds) song.uri else null }
}

internal fun AlbumTagEditRequest.retryForFailures(
    failedSongIds: Set<Long>,
): AlbumTagEditRequest {
    return copy(
        album = album.copy(songs = album.songs.filter { it.id in failedSongIds }),
        tracks = tracks.filter { it.songId in failedSongIds },
    )
}

private fun TagMutationRequest.hasAlbumLevelChanges(): Boolean {
    return collectionTitle !is TagFieldEdit.Unchanged ||
        collectionArtist !is TagFieldEdit.Unchanged ||
        collectionDescription !is TagFieldEdit.Unchanged ||
        releaseYear !is TagFieldEdit.Unchanged ||
        genre !is TagFieldEdit.Unchanged
}

private fun TagFieldEdit<String>.tooLong(): Boolean =
    this is TagFieldEdit.Value && value.length > MAX_TAG_TEXT_LENGTH

internal const val MAX_TAG_ARTWORK_BYTES = 16 * 1024 * 1024
private const val MAX_TAG_TEXT_LENGTH = 4_096
private val VALID_TAG_NUMBER_RANGE = 1..9_999
