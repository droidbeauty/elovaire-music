package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import androidx.core.content.edit
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import elovaire.music.droidbeauty.app.data.settings.commitChanges
import org.json.JSONException
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AudiobookProgress(
    val songId: Long,
    val positionMs: Long,
    val completed: Boolean,
    val updatedAtMs: Long,
    val bookElapsedMs: Long? = null,
    val bookDurationMs: Long? = null,
)

internal interface AudiobookProgressRepository {
    val progressRevision: StateFlow<Long>
    suspend fun awaitProgressLoaded() = Unit

    fun load(bookKey: String): AudiobookProgress?

    fun save(
        bookKey: String,
        progress: AudiobookProgress,
        force: Boolean = false,
    )

    fun remapBookKey(oldBookKey: String, newBookKey: String): Deferred<Unit>
}

/** App-owned audiobook checkpoints. Song identity is the existing stable media identity. */
internal class AudiobookProgressStore(
    context: Context,
    private val clock: AppClock = AndroidAppClock,
) : AudiobookProgressRepository {
    private val revision = MutableStateFlow(0L)
    override val progressRevision = revision.asStateFlow()
    private val preferences = allowStrictModeDiskReads {
        context.applicationContext.getSharedPreferences(LEGACY_FILE_NAME, Context.MODE_PRIVATE)
    }

    @Synchronized
    override fun load(bookKey: String): AudiobookProgress? = load(bookKey, clock.wallTimeMs())

    @Synchronized
    fun load(bookKey: String, nowMs: Long): AudiobookProgress? {
        if (bookKey.isBlank()) return null
        return readRaw(key(bookKey))?.let { decodeCheckpointOrNull(it, nowMs) }
    }

    private fun readRaw(key: String): String? = try {
        preferences.getString(key, null)
    } catch (_: ClassCastException) {
        null
    }

    /** Reads legacy rows for the one-time Room migration. Keys are already hashed. */
    @Synchronized
    fun readLegacyRows(): Map<String, AudiobookProgress> = buildMap {
        preferences.all.forEach { (preferenceKey, rawValue) ->
            if (!preferenceKey.startsWith(BOOK_KEY_PREFIX) || rawValue !is String) return@forEach
            val progress = runCatching { decodeProgress(rawValue, clock.wallTimeMs()) }.getOrNull() ?: return@forEach
            put(preferenceKey.removePrefix(BOOK_KEY_PREFIX), progress)
        }
    }

    @Synchronized
    fun clearLegacyRows() {
        preferences.edit {
            preferences.all.keys.filter { it.startsWith(BOOK_KEY_PREFIX) }.forEach(::remove)
        }
    }

    @Synchronized
    @Suppress("TooGenericExceptionCaught")
    fun save(
        bookKey: String,
        songId: Long,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long,
        bookElapsedMs: Long? = null,
        bookDurationMs: Long? = null,
    ) {
        try {
            if (bookKey.isBlank() || !isValidMediaId(songId)) return
            val progress = snapshot(
                songId = songId,
                positionMs = positionMs,
                durationMs = durationMs,
                nowMs = nowMs,
                bookElapsedMs = bookElapsedMs,
                bookDurationMs = bookDurationMs,
            )
            save(bookKey, progress)
        } catch (_: RuntimeException) {
            // A failed checkpoint must never interrupt playback.
        }
    }

    @Synchronized
    override fun save(bookKey: String, progress: AudiobookProgress, force: Boolean) {
        if (bookKey.isBlank() || !isValidMediaId(progress.songId)) return
        val json = JSONObject()
            .put("positionMs", progress.positionMs.coerceAtLeast(0L))
            .put("songId", progress.songId)
            .put("completed", progress.completed)
            .put("updatedAtMs", progress.updatedAtMs.coerceAtLeast(0L))
        progress.bookElapsedMs?.let { json.put("bookElapsedMs", it.coerceAtLeast(0L)) }
        progress.bookDurationMs?.takeIf { it > 0L }?.let { json.put("bookDurationMs", it) }
        preferences.edit { putString(key(bookKey), json.toString()) }
        revision.update { it + 1L }
    }

    /** Moves a checkpoint when a verified tag edit changes the catalog identity of a book. */
    @Synchronized
    override fun remapBookKey(oldBookKey: String, newBookKey: String): Deferred<Unit> {
        if (oldBookKey.isBlank() || newBookKey.isBlank() || oldBookKey == newBookKey) {
            return CompletableDeferred(Unit)
        }
        val oldPreferenceKey = key(oldBookKey)
        val newPreferenceKey = key(newBookKey)
        val oldRaw = readRaw(oldPreferenceKey) ?: return CompletableDeferred(Unit)
        val newRaw = readRaw(newPreferenceKey)
        val selected = selectNewestCheckpoint(oldRaw, newRaw) ?: return CompletableDeferred(Unit)
        val committed = preferences.edit().commitChanges {
            putString(newPreferenceKey, selected)
            remove(oldPreferenceKey)
        }
        if (!committed) return CompletableDeferred<Unit>().apply {
            completeExceptionally(java.io.IOException("Unable to move audiobook checkpoint"))
        }
        revision.update { it + 1L }
        return CompletableDeferred(Unit)
    }

    private fun key(bookKey: String): String = BOOK_KEY_PREFIX + storageKey(bookKey)

    private fun decodeProgress(raw: String, nowMs: Long): AudiobookProgress? {
        return JSONObject(raw).let { json ->
            val bookDurationMs = json.exactLong("bookDurationMs")?.takeIf { it > 0L }
            val positionMs = json.exactLong("positionMs")?.takeIf { it >= 0L } ?: return@let null
            val updatedAtMs = json.exactLong("updatedAtMs")?.takeIf { it > 0L } ?: return@let null
            if (updatedAtMs - FUTURE_TIMESTAMP_SKEW_MS > nowMs) return@let null
            AudiobookProgress(
                songId = json.exactLong("songId")?.takeIf(::isValidMediaId) ?: return@let null,
                positionMs = bookDurationMs?.let(positionMs::coerceAtMost) ?: positionMs,
                completed = json.optBoolean("completed"),
                updatedAtMs = updatedAtMs,
                bookElapsedMs = json.exactLong("bookElapsedMs")?.takeIf { it >= 0L }
                    ?.let { elapsed -> bookDurationMs?.let(elapsed::coerceAtMost) ?: elapsed },
                bookDurationMs = bookDurationMs,
            )
        }
    }

    private fun JSONObject.exactLong(key: String): Long? = when (val value = opt(key)) {
        is Long -> value
        is Int -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }

    companion object {
        fun snapshot(
            songId: Long,
            positionMs: Long,
            durationMs: Long,
            nowMs: Long,
            bookElapsedMs: Long? = null,
            bookDurationMs: Long? = null,
            isFinalSong: Boolean = true,
        ): AudiobookProgress {
            val position = positionMs.coerceAtLeast(0L)
            val normalizedBookDuration = bookDurationMs?.takeIf { it > 0L }
            val normalizedBookElapsed = bookElapsedMs
                ?.coerceAtLeast(0L)
                ?.let { elapsed -> normalizedBookDuration?.let(elapsed::coerceAtMost) ?: elapsed }
            val completed = isFinalSong && if (normalizedBookDuration != null && normalizedBookElapsed != null) {
                isAudiobookComplete(normalizedBookDuration, normalizedBookElapsed)
            } else {
                isAudiobookComplete(durationMs, position)
            }
            return AudiobookProgress(
                songId = songId,
                positionMs = position,
                completed = completed,
                updatedAtMs = nowMs.coerceAtLeast(0L),
                bookElapsedMs = normalizedBookElapsed,
                bookDurationMs = normalizedBookDuration,
            )
        }

        fun storageKey(bookKey: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(bookKey.toByteArray(StandardCharsets.UTF_8))
            val digits = "0123456789abcdef"
            return buildString(digest.size * 2) {
                digest.forEach { byte ->
                    val value = byte.toInt() and 0xff
                    append(digits[value ushr 4])
                    append(digits[value and 0x0f])
                }
            }
        }

        const val LEGACY_FILE_NAME = "audiobook_progress"
        const val LEGACY_SPEED_KEY = "playback_speed"
        const val BOOK_KEY_PREFIX = "book_"
        const val FUTURE_TIMESTAMP_SKEW_MS = 5 * 60 * 1_000L
    }

    private fun selectNewestCheckpoint(first: String, second: String?): String? {
        val now = clock.wallTimeMs()
        val firstProgress = decodeCheckpointOrNull(first, now)
        val secondProgress = second?.let { decodeCheckpointOrNull(it, now) }
        return when (selectNewestValidCheckpoint(firstProgress, secondProgress)) {
            0 -> first
            1 -> second
            else -> null
        }
    }

    private fun decodeCheckpointOrNull(raw: String, now: Long): AudiobookProgress? = try {
        decodeProgress(raw, now)
    } catch (_: JSONException) {
        null
    } catch (_: RuntimeException) {
        null
    }
}

internal fun selectNewestValidCheckpoint(first: AudiobookProgress?, second: AudiobookProgress?): Int? = when {
    first == null -> if (second == null) null else 1
    second == null || first.updatedAtMs > second.updatedAtMs -> 0
    else -> 1
}
