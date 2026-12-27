package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.getParcelableExtraCompat
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.data.playback.library.ResolvedPlayableQueue
import elovaire.music.droidbeauty.app.data.library.AudiobookCatalog
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

internal data class MediaButtonPlaybackResumption(
    val queue: ResolvedPlayableQueue,
    val persisted: PersistedPlaybackSession,
)

internal interface PlaybackResumptionGateway {
    suspend fun resolve(): MediaButtonPlaybackResumption?
}

internal class DefaultPlaybackResumptionGateway(
    private val hasAudioReadPermission: () -> Boolean,
    private val persistedSessionReader: () -> PersistedPlaybackSession?,
    private val librarySongsReader: () -> List<Song>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val progress: AudiobookProgressRepository? = null,
) : PlaybackResumptionGateway {
    override suspend fun resolve(): MediaButtonPlaybackResumption? = withContext(ioDispatcher) {
        if (!hasAudioReadPermission()) return@withContext null
        val persisted = persistedSessionReader() ?: return@withContext null
        val currentSongId = persisted.currentSongId ?: return@withContext null
        if (currentSongId !in persisted.queueSongIds) return@withContext null
        val resolved = resolveMediaButtonResumption(persisted, librarySongsReader()) ?: return@withContext null
        val book = resolved.queue.audiobookContext ?: return@withContext resolved
        progress?.awaitProgressLoaded()
        val position = persisted.restorePositionMs(currentSongId, progress?.load(book.bookKey))
        resolved.copy(persisted = resolved.persisted.copy(positionMs = position, shuffleEnabled = false))
    }
}

internal class PendingMediaButtonResumptionStore {
    private data class Entry(val generation: Long, val value: MediaButtonPlaybackResumption)
    private val pending = AtomicReference<Entry?>()

    fun store(generation: Long, value: MediaButtonPlaybackResumption) {
        pending.set(Entry(generation, value))
    }

    fun take(generation: Long, consume: Boolean): MediaButtonPlaybackResumption? {
        while (true) {
            val entry = pending.get() ?: return null
            if (entry.generation > generation) return null
            if (entry.generation < generation) {
                if (pending.compareAndSet(entry, null)) return null
            } else if (!consume || pending.compareAndSet(entry, null)) {
                return entry.value
            }
        }
    }

    fun clear() { pending.set(null) }

    fun clear(generation: Long) {
        while (true) {
            val entry = pending.get() ?: return
            if (entry.generation != generation || pending.compareAndSet(entry, null)) return
        }
    }
}

private val pendingMediaButtonResumption = PendingMediaButtonResumptionStore()
private val mediaButtonResumptionInFlight = AtomicBoolean()

internal fun pendingMediaButtonResumption(consume: Boolean, generation: Long): MediaButtonPlaybackResumption? =
    pendingMediaButtonResumption.take(generation, consume)

internal fun clearPendingMediaButtonResumption() = pendingMediaButtonResumption.clear()

internal fun resolveMediaButtonResumption(
    persisted: PersistedPlaybackSession?,
    songs: List<Song>,
): MediaButtonPlaybackResumption? {
    persisted ?: return null
    if (songs.isEmpty() || persisted.queueSongIds.isEmpty() || persisted.currentSongId == null) return null
    val songsById = if (persisted.queueSongIds.size >= songs.size / 2) {
        songs.associateBy(Song::id)
    } else {
        val requestedIds = persisted.queueSongIds.toHashSet()
        HashMap<Long, Song>(requestedIds.size).also { matches ->
            songs.forEach { song ->
                if (song.id in requestedIds) matches[song.id] = song
            }
        }
    }
    val queue = persisted.queueSongIds.map { songsById[it] ?: return null }
    val index = persisted.currentIndex
        .takeIf { it in queue.indices && queue[it].id == persisted.currentSongId }
        ?: queue.indexOfFirst { it.id == persisted.currentSongId }.takeIf { it >= 0 }
        ?: return null
    val currentSong = queue[index]
    val audiobookContext = if (currentSong.mediaKind == AudioMediaKind.Audiobook) {
        AudiobookCatalog.findContaining(queue, currentSong)?.let { book ->
            AudiobookPlaybackContext(
                bookKey = book.stableKey,
                orderedSongIds = book.parts.map { it.song.id },
                bookDurationMs = book.durationMs,
                orderedSongDurationsMs = book.parts.map { it.song.durationMs },
            )
        }
    } else {
        null
    }
    return MediaButtonPlaybackResumption(
        queue = ResolvedPlayableQueue(
            startSong = currentSong,
            queue = queue,
            sourceLabel = currentSong.album,
            sourcePlaylistId = persisted.sourcePlaylistId,
            audiobookContext = audiobookContext,
        ),
        persisted = if (persisted.currentIndex == index) persisted else persisted.copy(currentIndex = index),
    )
}

@OptIn(UnstableApi::class)
class ElovaireMediaButtonReceiver : MediaButtonReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!intent.isPlaybackStartRequest()) {
            val app = context.applicationContext as? ElovaireApp ?: return
            if (app.integrityCoordinator.allowsAccess()) super.onReceive(context, intent)
            return
        }
        if (!mediaButtonResumptionInFlight.compareAndSet(false, true)) return
        val pendingResult = goAsync()
        val applicationContext = context.applicationContext
        val serviceIntent = Intent(intent)
        val app = applicationContext as? ElovaireApp
        if (app == null) {
            mediaButtonResumptionInFlight.set(false)
            pendingResult.finish()
            return
        }
        app.integrityScope.launch {
            try {
                if (app.integrityCoordinator.ensureEvaluated() != IntegrityDecision.Allowed ||
                    !app.integrityCoordinator.allowsAccess()
                ) return@launch
                val generation = app.integrityCoordinator.accessGeneration() ?: return@launch
                val gateway = app.integrityCoordinator.ifAllowed { app.container.playbackResumptionGateway }
                    ?: return@launch
                val resumption = gateway.resolve()
                if (resumption == null) {
                    pendingMediaButtonResumption.clear(generation)
                    return@launch
                }
                if (app.integrityCoordinator.accessGeneration() != generation) return@launch
                pendingMediaButtonResumption.store(generation, resumption)
                withContext(Dispatchers.Main.immediate) {
                    if (app.integrityCoordinator.accessGeneration() == generation) {
                        handleIntentAndMaybeStartTheService(applicationContext, serviceIntent)
                    } else {
                        pendingMediaButtonResumption.clear(generation)
                    }
                }
            } finally {
                mediaButtonResumptionInFlight.set(false)
                pendingResult.finish()
            }
        }
    }
}

private fun Intent?.isPlaybackStartRequest(): Boolean {
    if (this?.action != Intent.ACTION_MEDIA_BUTTON) return false
    val keyEvent = getParcelableExtraCompat<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
    if (keyEvent.action != KeyEvent.ACTION_DOWN || keyEvent.repeatCount != 0) return false
    return keyEvent.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
        keyEvent.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
        keyEvent.keyCode == KeyEvent.KEYCODE_HEADSETHOOK
}
