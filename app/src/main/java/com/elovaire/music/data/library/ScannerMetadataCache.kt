package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import elovaire.music.droidbeauty.app.core.MemoryPressure
import java.io.File

internal class ScannerMetadataCache {
    private val metadata = mutableMapOf<String, CachedSongMetadata>()

    @Synchronized
    operator fun get(mediaUri: String): CachedSongMetadata? = metadata[mediaUri]

    @Synchronized
    fun put(mediaUri: String, cachedMetadata: CachedSongMetadata): CachedSongMetadata {
        val previous = metadata[mediaUri]
        val preservedQuality = cachedMetadata.metadata.quality
            ?: previous?.takeIf {
                it.songId == cachedMetadata.songId && it.metadata.format == cachedMetadata.metadata.format &&
                    it.matches(cachedMetadata.fileName, cachedMetadata.filePath, cachedMetadata.dateAddedSeconds,
                        cachedMetadata.dateModifiedSeconds, cachedMetadata.fileSizeBytes, cachedMetadata.durationMs,
                        requireEnriched = false)
            }?.metadata?.quality
        val stored = if (preservedQuality == cachedMetadata.metadata.quality) {
            cachedMetadata
        } else {
            cachedMetadata.copy(
                metadata = cachedMetadata.metadata.copy(quality = preservedQuality),
            )
        }
        metadata[mediaUri] = stored
        return stored
    }

    @Synchronized
    fun retainOnly(mediaUris: Set<String>) {
        metadata.keys.retainAll(mediaUris)
    }

    @Synchronized
    fun prime(songs: List<Song>) {
        metadata.clear()
        songs.forEach { song ->
            val hasMeaningfulGenre = song.genre.isNotBlank() && song.genre != "Unknown Genre"
            val cachedMetadata = SongMetadata(
                title = song.title,
                artist = song.artist,
                albumArtist = song.albumArtist,
                album = song.album,
                description = song.description,
                releaseYear = song.releaseYear,
                genre = song.genre.takeIf { hasMeaningfulGenre },
                format = song.audioFormat,
                quality = song.audioQuality,
                trackNumber = song.trackNumber.takeIf { it > 0 },
                discNumber = song.discNumber.takeIf { it > 0 },
                volumeNormalization = song.volumeNormalization,
            )
            metadata[MediaIdentityResolver.sourceKey(song)] = CachedSongMetadata(
                songId = song.id,
                fileName = song.fileName,
                filePath = song.libraryPath,
                dateAddedSeconds = song.dateAddedSeconds,
                dateModifiedSeconds = song.dateModifiedSeconds,
                isEnriched = song.metadataResolved,
                metadata = cachedMetadata,
                fileSizeBytes = null,
                durationMs = song.durationMs,
            )
        }
    }

    @Synchronized
    fun clear() {
        metadata.clear()
    }

    @Synchronized
    fun onMemoryPressure(pressure: MemoryPressure) {
        if (pressure != MemoryPressure.Normal) clear()
    }

    fun invalidatePaths(paths: Collection<String>) = invalidate(emptyList(), paths)

    fun invalidateSongIds(songIds: Collection<Long>) = invalidate(songIds, emptyList())

    @Synchronized
    fun invalidate(songIds: Collection<Long>, paths: Collection<String>) {
        if (paths.isEmpty() && songIds.size == 1) {
            val id = songIds.first()
            metadata.values.removeAll { it.songId == id }
            return
        }
        val normalizedPaths = if (paths.isEmpty()) emptySet() else paths.asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .toSet()
        val ids = if (songIds.isEmpty()) emptySet() else songIds.toSet()
        if (normalizedPaths.isEmpty() && ids.isEmpty()) return
        val fileNames = if (normalizedPaths.isEmpty()) emptySet() else normalizedPaths.asSequence()
            .map(::File)
            .map(File::getName)
            .map(String::trim)
            .filter(String::isNotBlank)
            .toSet()
        when {
            ids.isEmpty() -> metadata.entries.removeAll { (_, cached) ->
                cached.filePath in normalizedPaths || cached.fileName in fileNames
            }
            normalizedPaths.isEmpty() -> metadata.entries.removeAll { (_, cached) -> cached.songId in ids }
            else -> metadata.entries.removeAll { (_, cached) ->
                cached.songId in ids || cached.filePath in normalizedPaths || cached.fileName in fileNames
            }
        }
    }
}

internal data class CachedSongMetadata(
    val songId: Long,
    val fileName: String,
    val filePath: String?,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long?,
    val isEnriched: Boolean,
    val metadata: SongMetadata,
    val fileSizeBytes: Long? = null,
    val durationMs: Long? = null,
) {
    fun matches(
        fileName: String,
        filePath: String?,
        dateAddedSeconds: Long,
        dateModifiedSeconds: Long?,
        fileSizeBytes: Long?,
        durationMs: Long?,
        requireEnriched: Boolean,
    ): Boolean = this.fileName == fileName &&
        (this.filePath == null || filePath == null || this.filePath == filePath) &&
        this.dateAddedSeconds == dateAddedSeconds &&
        this.dateModifiedSeconds == dateModifiedSeconds &&
        (this.fileSizeBytes == null || fileSizeBytes == null || this.fileSizeBytes == fileSizeBytes) &&
        (this.durationMs == null || this.durationMs == durationMs) &&
        (!requireEnriched || isEnriched)
}

internal data class SongMetadata(
    val title: String?,
    val artist: String?,
    val albumArtist: String?,
    val album: String?,
    val description: String?,
    val releaseYear: Int?,
    val genre: String?,
    val format: String,
    val quality: String?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val volumeNormalization: VolumeNormalizationMetadata?,
)
