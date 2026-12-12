package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.library.isValidMediaId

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
        val editor = committedPreferences.edit()
            .putInt(KEY_FORMAT_VERSION, CURRENT_FORMAT_VERSION)
            .putLong(KEY_GENERATION, nextGeneration)
        if (saveStructure) {
            editor
                .putString(KEY_QUEUE_IDS, normalized.queueSongIds.joinToString(","))
                .putString(KEY_NETWORK_SOURCE_SCOPES, normalized.networkSourceScopes.entries.joinToString(",") { "${it.key}:${it.value}" })
                .putString(KEY_REPEAT_MODE, normalized.repeatMode.name)
                .putBoolean(KEY_SHUFFLE, normalized.shuffleEnabled)
                .putBoolean(KEY_SOURCE_PLAYLIST_PRESENT, normalized.sourcePlaylistId != null)
                .putLong(KEY_SOURCE_PLAYLIST_ID, normalized.sourcePlaylistId ?: -1L)
        }
        if (plan.saveRecovery || saveStructure) {
            editor
                .putLong(KEY_CURRENT_SONG_ID, normalized.currentSongId ?: -1L)
                .putInt(KEY_CURRENT_INDEX, normalized.currentIndex)
                .putLong(KEY_POSITION_MS, normalized.positionMs)
                .putBoolean(KEY_WAS_PLAYING, normalized.wasPlaying)
                .putLong(KEY_SAVED_AT, clock.wallTimeMs())
        }
        check(editor.commit()) { "Unable to persist playback session." }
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
                check(preferences.edit().clear().commit()) {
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
                check(preferences.edit().clear().commit()) {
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
        const val MAX_QUEUE_SIZE = 10_000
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

internal fun parsePlaybackSourceScopes(serialized: String?, queueIds: List<Long>): Map<Long, String> {
    if (serialized.isNullOrEmpty()) return emptyMap()
    val validIds = queueIds.toHashSet()
    val ambiguousIds = hashSetOf<Long>()
    return buildMap {
        serialized.splitToSequence(',').take(10_000).forEach { entry ->
            val separator = entry.indexOf(':')
            if (separator <= 0) return@forEach
            val id = entry.substring(0, separator).toLongOrNull() ?: return@forEach
            val scope = entry.substring(separator + 1)
            val validScope = scope.length == 64 && scope.all { it in '0'..'9' || it in 'a'..'f' }
            if (id in validIds && id < 0 && id !in ambiguousIds && validScope) {
                val previous = putIfAbsent(id, scope)
                if (previous != null && previous != scope) {
                    remove(id)
                    ambiguousIds.add(id)
                }
            }
        }
    }
}

internal fun parsePersistedPlaybackQueue(serialized: String?, maxQueueSize: Int): List<Long> {
    require(maxQueueSize > 0)
    return serialized
        ?.splitToSequence(',')
        ?.mapNotNull(String::toLongOrNull)
        ?.filter(::isValidMediaId)
        ?.take(maxQueueSize)
        ?.toList()
        .orEmpty()
}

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

    fun prepare(session: PersistedPlaybackSession): PersistedPlaybackSession {
        val prepared = queue?.takeIf { occurrences === session.queueSongIds && scopes === session.networkSourceScopes }
            ?: ValidatedQueue(session.queueSongIds, session.networkSourceScopes).also {
                occurrences = session.queueSongIds
                scopes = session.networkSourceScopes
                queue = it
            }
        return session.copy(queueSongIds = prepared, networkSourceScopes = prepared.networkScopes)
    }
}

/** Only this privately copied list may bypass validation on a later scalar checkpoint. */
private class ValidatedQueue(ids: List<Long>, scopes: Map<Long, String>) : AbstractList<Long>() {
    private val occurrences = ids.asSequence().filter(::isValidMediaId).take(10_000).toList()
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
    val existing = session.queueSongIds as? ValidatedQueue
    val ids = existing?.takeIf { it.networkScopes === session.networkSourceScopes }
        ?: ValidatedQueue(session.queueSongIds, session.networkSourceScopes)
    if (ids.isEmpty()) return session.copy(queueSongIds = emptyList(), currentSongId = null, currentIndex = -1, positionMs = 0L)
    val resolvedIndex = session.currentIndex
        .takeIf { it in ids.indices && ids[it] == session.currentSongId }
        ?: session.currentSongId?.let(ids::indexOf)?.takeIf { it >= 0 }
        ?: session.currentIndex.coerceIn(ids.indices)
    return session.copy(
        queueSongIds = ids,
        currentSongId = ids[resolvedIndex],
        currentIndex = resolvedIndex,
        positionMs = session.positionMs.coerceAtLeast(0L),
        sourcePlaylistId = session.sourcePlaylistId?.takeIf { it != 0L },
        networkSourceScopes = ids.networkScopes,
    )
}
