package elovaire.music.droidbeauty.app.data.lyrics

import android.content.Context
import elovaire.music.droidbeauty.app.core.MemoryPressure
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationJournal
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationRuntime
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

internal interface LyricsReader {
    suspend fun lyricsForSong(song: Song): LyricsResult
}

internal interface LyricsWriter {
    suspend fun saveEmbeddedLyrics(
        song: Song,
        lyrics: String,
        operationId: String? = null,
        approvedMediaUri: android.net.Uri? = null,
    ): EmbeddedLyricsWriteResult
}

internal class LyricsService internal constructor(
    context: Context,
    mediaMutationJournal: MediaMutationJournal? = null,
    mediaMutationRuntime: MediaMutationRuntime? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onlineLyricsEnabled: () -> Boolean = { true },
    resourceTracker: BackendResourceTracker = BackendResourceRegistry,
) : LyricsReader, LyricsWriter {
    private val embeddedLyricsWriter = EmbeddedLyricsWriter(
        context.applicationContext,
        mediaMutationJournal,
        mediaMutationRuntime,
    )
    private val repository = LyricsRepository(
        appContext = context.applicationContext,
        ioDispatcher = ioDispatcher,
        lrclibClient = LrclibClient(resourceTracker = resourceTracker),
    )

    fun clearCacheFor(song: Song) {
        repository.clearCacheFor(song)
    }

    override suspend fun saveEmbeddedLyrics(
        song: Song,
        lyrics: String,
        operationId: String?,
        approvedMediaUri: android.net.Uri?,
    ): EmbeddedLyricsWriteResult = withContext(ioDispatcher) {
        embeddedLyricsWriter.write(song, lyrics, operationId, approvedMediaUri).also { result ->
            if (result is EmbeddedLyricsWriteResult.Success) {
                repository.clearCacheFor(song)
            }
        }
    }

    internal fun onMemoryPressure(pressure: MemoryPressure) {
        repository.onMemoryPressure(pressure)
    }

    override suspend fun lyricsForSong(song: Song): LyricsResult = try {
        repository.fetchLyrics(song, allowCachedNotFound = false, onlineEnabled = onlineLyricsEnabled)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: java.io.IOException) {
        LyricsResult.Unavailable
    } catch (_: SecurityException) {
        LyricsResult.Unavailable
    }
}
