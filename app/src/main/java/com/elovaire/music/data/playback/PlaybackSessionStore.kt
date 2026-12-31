package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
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
        structure: android.content.SharedPreferences,
        recovery: android.content.SharedPreferences,
    ): PersistedPlaybackSession? {
        val structureGeneration = structure.getLong(KEY_GENERATION, 0L)
        val recoveryGeneration = recovery.getLong(KEY_GENERATION, 0L)
        nextGeneration = maxOf(nextGeneration, structureGeneration, recoveryGeneration)
        val generationsCoherent = structureGeneration == recoveryGeneration
        val savedAtMs = if (generationsCoherent) recovery.getLong(KEY_SAVED_AT, 0L) else clock.wallTimeMs()
        if (!isPlaybackSessionFresh(clock.wallTimeMs(), savedAtMs)) {
            clear()
            return null
        }
        val ids = parsePersistedPlaybackQueue(structure.getString(KEY_QUEUE_IDS, null), MAX_QUEUE_SIZE)
        if (ids.isEmpty()) {
            clear()
            return null
        }
        return normalizePersistedPlaybackSession(
            PersistedPlaybackSession(
                queueSongIds = ids,
                currentSongId = recovery.getLong(KEY_CURRENT_SONG_ID, 0L)
                    .takeIf { generationsCoherent && isValidMediaId(it) },
                currentIndex = recovery.getInt(KEY_CURRENT_INDEX, -1).takeIf { generationsCoherent } ?: 0,
                positionMs = recovery.getLong(KEY_POSITION_MS, 0L).takeIf { generationsCoherent } ?: 0L,
                repeatMode = structure.getString(KEY_REPEAT_MODE, null)
                    ?.let { stored -> PlaybackRepeatMode.entries.firstOrNull { it.name == stored } }
                    ?: PlaybackRepeatMode.Off,
                shuffleEnabled = structure.getBoolean(KEY_SHUFFLE, false),
                sourcePlaylistId = if (structure.contains(KEY_SOURCE_PLAYLIST_PRESENT)) {
                    structure.getLong(KEY_SOURCE_PLAYLIST_ID, 0L)
                        .takeIf { structure.getBoolean(KEY_SOURCE_PLAYLIST_PRESENT, false) && it != 0L }
                } else {
                    structure.getLong(KEY_SOURCE_PLAYLIST_ID, -1L).takeIf { it > 0L }
                },
                wasPlaying = recovery.getBoolean(KEY_WAS_PLAYING, false) && generationsCoherent,
                savedAtWallTimeMs = savedAtMs,
                networkSourceScopes = parsePlaybackSourceScopes(structure.getString(KEY_NETWORK_SOURCE_SCOPES, null), ids),
            ),
        ).also { lastSavedSession = it.withoutSavedAt() }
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
        if (plan == PlaybackSessionSavePlan.None) return
        clearStateKnown = false
        val structureNeedsGeneration = committedPreferences.getLong(KEY_GENERATION, 0L) <= 0L
        val saveStructure = plan.saveStructure || structureNeedsGeneration
        nextGeneration = maxOf(
            nextGeneration + 1L,
            committedPreferences.getLong(KEY_GENERATION, 0L) + 1L,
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
        lastSavedSession = comparable
        clearObsoletePreferencesIfNeeded()
    }

    private fun hasUnsupportedSession(): Boolean {
        if (committedPreferences.contains(KEY_FORMAT_VERSION) &&
            committedPreferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION) != CURRENT_FORMAT_VERSION
        ) return true
        return listOf(structurePreferences, legacyPreferences).any { preferences ->
            preferences.contains(KEY_FORMAT_VERSION) &&
                preferences.getInt(KEY_FORMAT_VERSION, LEGACY_FORMAT_VERSION) > CURRENT_FORMAT_VERSION
        }
    }

    @Synchronized
    override fun clear() {
        if (hasUnsupportedSession()) return
        lastSavedSession = null
        if (clearStateKnown) return
        listOf(committedPreferences, structurePreferences, recoveryPreferences)
            .filter { it.all.isNotEmpty() }
            .forEach { preferences ->
                check(preferences.edit().commitChanges { clear() }) {
                    "Unable to clear playback session state."
                }
            }
        clearObsoletePreferencesIfNeeded()
        clearStateKnown = true
    }

    private fun clearObsoletePreferencesIfNeeded() {
        if (legacyPreferencesCleared) return
        listOf(structurePreferences, recoveryPreferences, legacyPreferences)
            .filter { it.all.isNotEmpty() }
            .forEach { preferences ->
                check(preferences.edit().commitChanges { clear() }) {
                    "Unable to clear obsolete playback session state."
                }
            }
        legacyPreferencesCleared = true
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
            if (++entriesRead > MAX_QUEUE_SIZE) return@buildMap
            // A valid record ends with a colon and exactly 64 lowercase hex characters.
            val separator = end - 65
            if (separator <= start || serialized[separator] != ':') return@forEachPlaybackEntry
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

internal fun parsePersistedPlaybackQueue(serialized: String?, maxQueueSize: Int): List<Long> {
    require(maxQueueSize > 0)
    if (serialized.isNullOrEmpty()) return emptyList()
    val ids = ArrayList<Long>()
    serialized.forEachPlaybackEntry { start, end ->
        val id = serialized.substring(start, end).toLongOrNull()
        if (id != null && isValidMediaId(id)) ids.add(id)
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
            currentIndex = session.currentIndex - start,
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
    private val occurrences = ids.subList(start, ids.size).asSequence().filter(::isValidMediaId).take(MAX_QUEUE_SIZE).toList()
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
    val index = session.currentIndex - start
    val existing = session.queueSongIds as? ValidatedQueue
    val ids = existing?.takeIf { it.networkScopes === session.networkSourceScopes }
        ?: ValidatedQueue(session.queueSongIds, session.networkSourceScopes, start)
    if (ids.isEmpty()) return session.copy(queueSongIds = emptyList(), currentSongId = null, currentIndex = -1, positionMs = 0L)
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
