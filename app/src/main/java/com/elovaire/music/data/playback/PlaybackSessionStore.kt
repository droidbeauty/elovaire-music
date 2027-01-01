package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.content.SharedPreferences
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.library.decimalAt
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import elovaire.music.droidbeauty.app.data.settings.commitChanges

internal data class PersistedPlaybackSession(
    val queueSongIds: List<Long>,
    val currentSongId: Long?,
    val currentIndex: Int,
    val positionMs: Long,
    val repeatMode: PlaybackRepeatMode,
    val shuffleEnabled: Boolean,
    val sourcePlaylistId: Long?,
    val wasPlaying: Boolean,
    val savedAtWallTimeMs: Long,
    val networkSourceScopes: Map<Long, String> = emptyMap(),
)

internal fun PersistedPlaybackSession.restorePositionMs(songId: Long, checkpoint: AudiobookProgress?): Long {
    if (songId != currentSongId) return 0L
    val newer = checkpoint?.takeIf { it.songId == songId && it.updatedAtMs > savedAtWallTimeMs }
    return (newer?.positionMs ?: positionMs).coerceAtLeast(0L)
}

internal interface PlaybackSessionPersistence {
    fun load(): PersistedPlaybackSession?

    fun save(session: PersistedPlaybackSession)

    fun clear()
}

internal class PlaybackSessionStore(
    context: Context,
    private val clock: AppClock = AndroidAppClock,
) : PlaybackSessionPersistence {
    private val committedPreferences = allowStrictModeDiskReads {
        context.applicationContext.getSharedPreferences(COMMITTED_FILE_NAME, Context.MODE_PRIVATE)
    }
    private val structurePreferences by lazy(LazyThreadSafetyMode.NONE) {
        context.applicationContext.getSharedPreferences(STRUCTURE_FILE_NAME, Context.MODE_PRIVATE)
    }
    private val recoveryPreferences by lazy(LazyThreadSafetyMode.NONE) {
        context.applicationContext.getSharedPreferences(RECOVERY_FILE_NAME, Context.MODE_PRIVATE)
    }
    private val legacyPreferences by lazy(LazyThreadSafetyMode.NONE) {
        context.applicationContext.getSharedPreferences(LEGACY_FILE_NAME, Context.MODE_PRIVATE)
    }
    private var lastSavedSession: PersistedPlaybackSession? = null
    private var nextGeneration = 0L
    private var legacyPreferencesCleared = false
    private var clearStateKnown = false
    private var pendingClear: SharedPreferences? = null

    @Synchronized
    override fun load(): PersistedPlaybackSession? {
        if (hasUnsupportedSession()) return null
        return if (committedPreferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION) == CURRENT_FORMAT_VERSION) {
            load(committedPreferences, committedPreferences)
        } else {
            val hasDualFileState = structurePreferences.contains(KEY_FORMAT_VERSION)
            val version = if (hasDualFileState) {
                structurePreferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION)
            } else {
                legacyPreferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION)
            }
            if (!isSupportedPlaybackSessionVersion(version)) {
                clear()
                null
            } else {
                if (hasDualFileState && version == DUAL_FILE_FORMAT_VERSION) {
                    load(structurePreferences, recoveryPreferences)
                } else {
                    load(legacyPreferences, legacyPreferences)
                }
            }
        }
    }

    private fun load(
        structure: SharedPreferences,
        recovery: SharedPreferences,
    ): PersistedPlaybackSession? {
        // A single malformed preference must not prevent restoring the other fields.
        val fields = structure.all
        val checkpoint = if (structure === recovery) fields else recovery.all
        val structureGeneration = fields[KEY_GENERATION] as? Long ?: 0L
        val recoveryGeneration = checkpoint[KEY_GENERATION] as? Long ?: 0L
        nextGeneration = maxOf(nextGeneration, structureGeneration, recoveryGeneration)
        val generationsCoherent = structure === recovery || (
            structureGeneration == recoveryGeneration &&
                (KEY_GENERATION !in fields || fields[KEY_GENERATION] is Long) &&
                (KEY_GENERATION !in checkpoint || checkpoint[KEY_GENERATION] is Long)
            )
        val savedAtMs = if (generationsCoherent) checkpoint[KEY_SAVED_AT] as? Long ?: 0L else clock.wallTimeMs()
        if (!isPlaybackSessionFresh(clock.wallTimeMs(), savedAtMs)) {
            clear()
            return null
        }
        val index = if (generationsCoherent) checkpoint[KEY_CURRENT_INDEX] as? Int ?: -1 else 0
        var restoredIndex = index
        var rewriteQueue = structure !== committedPreferences
        val ids = parseQueue(fields[KEY_QUEUE_IDS] as? String, MAX_QUEUE_SIZE) { invalidIndex ->
            rewriteQueue = true
            if (invalidIndex < index) restoredIndex--
        }
        if (ids.isEmpty()) {
            clear()
            return null
        }
        return normalizePersistedPlaybackSession(
            PersistedPlaybackSession(
                queueSongIds = ids,
                currentSongId = (checkpoint[KEY_CURRENT_SONG_ID] as? Long)
                    ?.takeIf { generationsCoherent && isValidMediaId(it) },
                currentIndex = restoredIndex,
                positionMs = if (generationsCoherent) checkpoint[KEY_POSITION_MS] as? Long ?: 0L else 0L,
                repeatMode = PlaybackRepeatMode.entries.firstOrNull { it.name == fields[KEY_REPEAT_MODE] }
                    ?: PlaybackRepeatMode.Off,
                shuffleEnabled = fields[KEY_SHUFFLE] == true,
                sourcePlaylistId = (fields[KEY_SOURCE_PLAYLIST_ID] as? Long)?.takeIf { id ->
                    if (KEY_SOURCE_PLAYLIST_PRESENT in fields) fields[KEY_SOURCE_PLAYLIST_PRESENT] == true && id != 0L
                    else id > 0L
                },
                wasPlaying = checkpoint[KEY_WAS_PLAYING] == true && generationsCoherent,
                savedAtWallTimeMs = savedAtMs,
                networkSourceScopes = parsePlaybackSourceScopes(fields[KEY_NETWORK_SOURCE_SCOPES] as? String, ids),
            ),
        ).also {
            // Never checkpoint a corrected index against the old, unfiltered queue.
            lastSavedSession = if (rewriteQueue) null else it.withoutSavedAt()
        }
    }

    @Synchronized
    override fun save(session: PersistedPlaybackSession) {
        if (hasUnsupportedSession()) return
        val normalized = normalizePersistedPlaybackSession(session)
        if (normalized.queueSongIds.isEmpty()) {
            clear()
            return
        }
        val comparable = normalized.withoutSavedAt()
        val plan = playbackSessionSavePlan(lastSavedSession, comparable)
        if (plan == PlaybackSessionSavePlan.None) {
            clearObsoletePreferencesIfNeeded()
            return
        }
        clearStateKnown = false
        val generation = try {
            committedPreferences.getLong(KEY_GENERATION, 0L)
        } catch (_: ClassCastException) {
            0L
        }
        val structureNeedsGeneration = generation <= 0L
        val saveStructure = plan.saveStructure || structureNeedsGeneration
        nextGeneration = maxOf(
            nextGeneration + 1L,
            generation + 1L,
            1L,
        )
        // A failed commit can still replace the in-memory preferences. The next save
        // must rewrite the whole queue, even when returning to the last durable session.
        lastSavedSession = null
        val persisted = committedPreferences.edit().commitChanges {
            putInt(KEY_FORMAT_VERSION, CURRENT_FORMAT_VERSION)
            putLong(KEY_GENERATION, nextGeneration)
            if (saveStructure) {
                putString(KEY_QUEUE_IDS, serializePlaybackQueue(normalized.queueSongIds))
                putString(KEY_NETWORK_SOURCE_SCOPES, serializePlaybackSourceScopes(normalized.networkSourceScopes))
                putString(KEY_REPEAT_MODE, normalized.repeatMode.name)
                putBoolean(KEY_SHUFFLE, normalized.shuffleEnabled)
                putBoolean(KEY_SOURCE_PLAYLIST_PRESENT, normalized.sourcePlaylistId != null)
                putLong(KEY_SOURCE_PLAYLIST_ID, normalized.sourcePlaylistId ?: -1L)
            }
            if (plan.saveRecovery || saveStructure) {
                putLong(KEY_CURRENT_SONG_ID, normalized.currentSongId ?: -1L)
                putInt(KEY_CURRENT_INDEX, normalized.currentIndex)
                putLong(KEY_POSITION_MS, normalized.positionMs)
                putBoolean(KEY_WAS_PLAYING, normalized.wasPlaying)
                putLong(KEY_SAVED_AT, clock.wallTimeMs())
            }
        }
        check(persisted) { "Unable to persist playback session." }
        if (pendingClear === committedPreferences) pendingClear = null
        lastSavedSession = comparable
        clearObsoletePreferencesIfNeeded()
    }

    private fun hasUnsupportedSession(): Boolean = try {
        committedPreferences.getInt(KEY_FORMAT_VERSION, CURRENT_FORMAT_VERSION) != CURRENT_FORMAT_VERSION ||
            structurePreferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION) > CURRENT_FORMAT_VERSION ||
            legacyPreferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION) > CURRENT_FORMAT_VERSION
    } catch (_: ClassCastException) {
        // An unreadable format marker cannot safely be downgraded or deleted.
        true
    }

    @Synchronized
    override fun clear() {
        if (hasUnsupportedSession()) return
        lastSavedSession = null
        if (clearStateKnown) return
        // Remove fallback files first so a partial clear cannot resurrect an older queue.
        clearObsoletePreferencesIfNeeded()
        clearPreferences(committedPreferences)
        clearStateKnown = true
    }

    private fun clearObsoletePreferencesIfNeeded() {
        if (legacyPreferencesCleared) return
        clearPreferences(legacyPreferences)
        clearPreferences(recoveryPreferences)
        clearPreferences(structurePreferences)
        legacyPreferencesCleared = true
    }

    private fun clearPreferences(preferences: SharedPreferences) {
        // A failed commit may already have emptied the in-memory map.
        if (pendingClear !== preferences && preferences.all.isEmpty()) return
        pendingClear = preferences
        check(preferences.edit().commitChanges { clear() }) { "Unable to clear playback session state." }
        pendingClear = null
    }

    private companion object {
        const val COMMITTED_FILE_NAME = "playback_session_committed"
        const val LEGACY_FILE_NAME = "playback_session"
        const val STRUCTURE_FILE_NAME = "playback_session_structure"
        const val RECOVERY_FILE_NAME = "playback_session_recovery"
        const val KEY_FORMAT_VERSION = "format_version"
        const val KEY_QUEUE_IDS = "queue_song_ids"
        const val KEY_NETWORK_SOURCE_SCOPES = "network_source_scopes"
        const val KEY_CURRENT_SONG_ID = "current_song_id"
        const val KEY_CURRENT_INDEX = "current_index"
        const val KEY_POSITION_MS = "position_ms"
        const val KEY_REPEAT_MODE = "repeat_mode"
        const val KEY_SHUFFLE = "shuffle_enabled"
        const val KEY_SOURCE_PLAYLIST_ID = "source_playlist_id"
        const val KEY_SOURCE_PLAYLIST_PRESENT = "source_playlist_present"
        const val KEY_WAS_PLAYING = "was_playing"
        const val KEY_SAVED_AT = "saved_at_wall_time_ms"
        const val KEY_GENERATION = "generation"
    }
}

internal fun serializePlaybackQueue(ids: List<Long>): String = buildString {
    for (id in ids) {
        if (isNotEmpty()) append(',')
        append(id)
    }
}

internal fun serializePlaybackSourceScopes(scopes: Map<Long, String>): String = buildString {
    for ((id, scope) in scopes) {
        if (isNotEmpty()) append(',')
        append(id).append(':').append(scope)
    }
}

private inline fun String.forEachPlaybackEntry(action: (Int, Int) -> Unit) {
    var start = 0
    while (start < length) {
        val comma = indexOf(',', start)
        if (comma < 0) {
            action(start, length)
            return
        }
        action(start, comma)
        start = comma + 1
    }
}

internal fun parsePlaybackSourceScopes(serialized: String?, queueIds: List<Long>): Map<Long, String> {
    if (serialized.isNullOrEmpty()) return emptyMap()
    val validIds = queueIds.filterTo(hashSetOf()) { it < 0 }
    if (validIds.isEmpty()) return emptyMap()
    val ambiguousIds = hashSetOf<Long>()
    return buildMap {
        var entriesRead = 0
        serialized.forEachPlaybackEntry { start, end ->
            // An unexamined suffix could contradict a source already accepted.
            if (++entriesRead > MAX_QUEUE_SIZE) return emptyMap()
            // A valid record ends with a colon and exactly 64 lowercase hex characters.
            val separator = end - 65
            if (separator - start !in 1..20 || serialized[separator] != ':') return@forEachPlaybackEntry
            val id = serialized.substring(start, separator).toLongOrNull() ?: return@forEachPlaybackEntry
            if (id !in validIds || id in ambiguousIds) return@forEachPlaybackEntry
            val scope = serialized.substring(separator + 1, end)
            if (!scope.all { it in '0'..'9' || it in 'a'..'f' }) return@forEachPlaybackEntry
            val previous = putIfAbsent(id, scope)
            if (previous != null && previous != scope) {
                remove(id)
                ambiguousIds.add(id)
            }
        }
    }
}

internal fun parsePersistedPlaybackQueue(serialized: String?, maxQueueSize: Int): List<Long> =
    parseQueue(serialized, maxQueueSize) {}

private inline fun parseQueue(
    serialized: String?,
    maxQueueSize: Int,
    onInvalidEntry: (Int) -> Unit,
): List<Long> {
    require(maxQueueSize > 0)
    if (serialized.isNullOrEmpty()) return emptyList()
    var rawIndex = 0
    val ids = ArrayList<Long>()
    serialized.forEachPlaybackEntry { start, end ->
        val id = if (end - start in 1..20) serialized.decimalAt(start, end) else null
        if (id != null && isValidMediaId(id)) ids.add(id) else onInvalidEntry(rawIndex)
        rawIndex++
        if (ids.size == maxQueueSize) return ids
    }
    return ids
}

private const val MAX_QUEUE_SIZE = 10_000
private const val MAX_PLAYBACK_SESSION_AGE_MS = 7L * 24L * 60L * 60L * 1_000L

internal const val LEGACY_FORMAT_VERSION = 0
internal const val DUAL_FILE_FORMAT_VERSION = 2
internal const val CURRENT_FORMAT_VERSION = 3

internal fun isPlaybackSessionFresh(
    nowWallTimeMs: Long,
    savedAtWallTimeMs: Long,
): Boolean {
    if (savedAtWallTimeMs <= 0L) return false
    return if (nowWallTimeMs >= savedAtWallTimeMs) {
        nowWallTimeMs - savedAtWallTimeMs <= MAX_PLAYBACK_SESSION_AGE_MS
    } else {
        savedAtWallTimeMs - nowWallTimeMs <= MAX_PLAYBACK_SESSION_AGE_MS
    }
}

internal fun isSupportedPlaybackSessionVersion(version: Int): Boolean {
    return version in LEGACY_FORMAT_VERSION..CURRENT_FORMAT_VERSION
}

private fun PersistedPlaybackSession.withoutSavedAt(): PersistedPlaybackSession = copy(savedAtWallTimeMs = 0L)

internal enum class PlaybackSessionSavePlan(
    val saveStructure: Boolean,
    val saveRecovery: Boolean,
) {
    None(false, false),
    Recovery(false, true),
    StructureAndRecovery(true, true),
}

internal fun playbackSessionSavePlan(
    previous: PersistedPlaybackSession?,
    next: PersistedPlaybackSession,
): PlaybackSessionSavePlan {
    if (previous == next) return PlaybackSessionSavePlan.None
    if (previous == null || previous.structure() != next.structure()) {
        return PlaybackSessionSavePlan.StructureAndRecovery
    }
    return PlaybackSessionSavePlan.Recovery
}

private data class PlaybackSessionStructure(
    val queueSongIds: List<Long>,
    val repeatMode: PlaybackRepeatMode,
    val shuffleEnabled: Boolean,
    val sourcePlaylistId: Long?,
    val networkSourceScopes: Map<Long, String>,
)

private fun PersistedPlaybackSession.structure() = PlaybackSessionStructure(
    queueSongIds = queueSongIds,
    repeatMode = repeatMode,
    shuffleEnabled = shuffleEnabled,
    sourcePlaylistId = sourcePlaylistId,
    networkSourceScopes = networkSourceScopes,
)

/** Owned by the session writer. PlaybackManager publishes immutable occurrence lists. */
internal class PlaybackSessionPreparation {
    private var occurrences: List<Long>? = null
    private var scopes: Map<Long, String>? = null
    private var queue: ValidatedQueue? = null
    private var windowStart = 0

    fun prepare(session: PersistedPlaybackSession): PersistedPlaybackSession {
        val start = session.queueWindowStart()
        val prepared = queue?.takeIf {
            occurrences === session.queueSongIds && scopes === session.networkSourceScopes && start == windowStart
        } ?: ValidatedQueue(session.queueSongIds, session.networkSourceScopes, start).also {
            windowStart = start
            occurrences = session.queueSongIds
            scopes = session.networkSourceScopes
            queue = it
        }
        return session.copy(
            queueSongIds = prepared,
            networkSourceScopes = prepared.networkScopes,
            currentIndex = prepared.filteredIndex(session, start),
        )
    }
}

// Keep the active occurrence inside the bounded snapshot, including repeated song IDs.
private fun PersistedPlaybackSession.queueWindowStart(): Int {
    if (queueSongIds.size <= MAX_QUEUE_SIZE || currentIndex !in queueSongIds.indices) return 0
    return minOf(currentIndex / MAX_QUEUE_SIZE * MAX_QUEUE_SIZE, queueSongIds.size - MAX_QUEUE_SIZE)
}

/** Only this privately copied list may bypass validation on a later scalar checkpoint. */
private class ValidatedQueue(ids: List<Long>, scopes: Map<Long, String>, start: Int) : AbstractList<Long>() {
    private val occurrences = ArrayList<Long>(minOf(MAX_QUEUE_SIZE, ids.size - start))
    private var filtered = false

    init {
        for (id in ids.subList(start, ids.size)) {
            if (isValidMediaId(id)) {
                occurrences.add(id)
                if (occurrences.size == MAX_QUEUE_SIZE) break
            } else {
                filtered = true
            }
        }
    }

    fun filteredIndex(session: PersistedPlaybackSession, start: Int): Int {
        val index = session.currentIndex
        if (!filtered || index !in session.queueSongIds.indices) return index - start
        return session.queueSongIds.subList(start, index).count(::isValidMediaId)
    }

    override val size: Int get() = occurrences.size
    override fun get(index: Int): Long = occurrences[index]

    val networkScopes: Map<Long, String> = if (scopes.isEmpty()) emptyMap() else {
        val members = occurrences.toHashSet()
        java.util.Collections.unmodifiableMap(scopes.filter { (id, scope) ->
            id < 0 && id in members && scope.length == 64 && scope.all { it in '0'..'9' || it in 'a'..'f' }
        })
    }
}

internal fun normalizePersistedPlaybackSession(session: PersistedPlaybackSession): PersistedPlaybackSession {
    val start = session.queueWindowStart()
    val existing = session.queueSongIds as? ValidatedQueue
    val ids = existing?.takeIf { it.networkScopes === session.networkSourceScopes }
        ?: ValidatedQueue(session.queueSongIds, session.networkSourceScopes, start)
    if (ids.isEmpty()) return session.copy(queueSongIds = emptyList(), currentSongId = null, currentIndex = -1, positionMs = 0L)
    val index = if (existing == null) ids.filteredIndex(session, start) else session.currentIndex
    val resolvedIndex = index
        .takeIf { it in ids.indices && ids[it] == session.currentSongId }
        ?: session.currentSongId?.let(ids::indexOf)?.takeIf { it >= 0 }
        ?: index.coerceIn(ids.indices)
    return session.copy(
        queueSongIds = ids,
        currentSongId = ids[resolvedIndex],
        currentIndex = resolvedIndex,
        positionMs = if (ids[resolvedIndex] == session.currentSongId) session.positionMs.coerceAtLeast(0L) else 0L,
        sourcePlaylistId = session.sourcePlaylistId?.takeIf { it != 0L },
        networkSourceScopes = ids.networkScopes,
    )
}
