package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.database.SQLException
import android.util.Log
import androidx.core.content.edit
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.core.backend.BackendResourceKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.data.library.db.AlbumPlayCountEntity
import elovaire.music.droidbeauty.app.data.library.db.AudiobookProgressEntity
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.FavoriteSongEntity
import elovaire.music.droidbeauty.app.data.library.db.PlaybackCollectionStateEntity
import elovaire.music.droidbeauty.app.data.library.db.RecentPlaybackEntity
import elovaire.music.droidbeauty.app.data.library.db.SearchHistoryEntity
import elovaire.music.droidbeauty.app.data.library.db.SongPlayCountEntity
import elovaire.music.droidbeauty.app.data.library.db.UserDataDao
import elovaire.music.droidbeauty.app.data.library.db.UserDataMigrationEntity
import elovaire.music.droidbeauty.app.data.library.db.UserDataRepairer
import elovaire.music.droidbeauty.app.data.library.db.LibraryCommitRelocationEntity
import elovaire.music.droidbeauty.app.data.library.db.UserPlaylistEntity
import elovaire.music.droidbeauty.app.data.library.db.UserPlaylistEntryEntity
import elovaire.music.droidbeauty.app.data.library.db.UserSmartPlaylistEntity
import elovaire.music.droidbeauty.app.data.library.canonicalizeMediaIdRelocations
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgress
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgressRepository
import elovaire.music.droidbeauty.app.data.playback.AudiobookProgressStore
import elovaire.music.droidbeauty.app.data.playlists.addSongsToPlaylistEntries
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_COUNT
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_NAME_CHARS
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_SONG_COUNT
import elovaire.music.droidbeauty.app.data.playlists.createPlaylistEntries
import elovaire.music.droidbeauty.app.data.playlists.deletePlaylistEntries
import elovaire.music.droidbeauty.app.data.playlists.deserializePlaylists
import elovaire.music.droidbeauty.app.data.playlists.distinctImportedPlaylists
import elovaire.music.droidbeauty.app.data.playlists.generatePlaylistId
import elovaire.music.droidbeauty.app.data.playlists.normalizePlaylistName
import elovaire.music.droidbeauty.app.data.playlists.removeSongReferencesFromPlaylists
import elovaire.music.droidbeauty.app.data.playlists.renamePlaylistEntry
import elovaire.music.droidbeauty.app.data.playlists.updatePlaylistSongIdsEntry
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistDefaults
import elovaire.music.droidbeauty.app.data.smartplaylists.createSmartPlaylistEntry
import elovaire.music.droidbeauty.app.data.smartplaylists.deleteSmartPlaylistEntries
import elovaire.music.droidbeauty.app.data.smartplaylists.deserializeSmartPlaylists
import elovaire.music.droidbeauty.app.data.smartplaylists.serializeSmartPlaylists
import elovaire.music.droidbeauty.app.data.smartplaylists.updateSmartPlaylistEntry
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.Song
import androidx.room.withTransaction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentHashMap
import java.util.LinkedHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.EmptyCoroutineContext

@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
internal class RoomUserDataStore(
    context: Context,
    private val dao: UserDataDao,
    private val clock: AppClock = AndroidAppClock,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val recoverySnapshot: UserDataRecoverySnapshot? = null,
    ownerScope: CoroutineScope? = null,
    private val database: ElovaireDatabase? = null,
    private val resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
) : CollectionSettingsStore, MediaLibraryUserDataReader, PlaylistStore, FavoritesStore, PlaybackHistoryStore,
    SearchHistoryStore, AudiobookProgressRepository {
    private val preferences = allowStrictModeDiskReads {
        PreferenceStorage(context.applicationContext).preferences
    }
    private val legacyAudiobookProgress = AudiobookProgressStore(context.applicationContext)
    private val audiobookRevision = MutableStateFlow(0L)
    override val progressRevision = audiobookRevision.asStateFlow()
    private val audiobookProgressByBookKey = ConcurrentHashMap<String, AudiobookProgress>()
    private val audiobookStorageKeyCache = AtomicReference<Pair<String, String>?>(null)
    private val released = AtomicBoolean(false)
    private val releaseCompletion = CompletableDeferred<Unit>()
    private val lifecycle = AtomicReference(StoreLifecycle.Initializing)
    private val actorFailure = AtomicReference<Throwable?>(null)
    private val userDataRevision = AtomicLong(0L)
    private val recoveryWriteFailureReported = AtomicBoolean(false)
    private val lastRecoverySnapshot = AtomicReference<UserDataSnapshot?>(null)
    private val recoveryWriteMutex = Mutex()
    private val recoveryStateLock = Any()
    private var pendingRecoverySnapshot: UserDataSnapshot? = null
    private var recoveryCheckpointJob: Job? = null
    private var recoveryGeneration = 0L
    private val nextId = AtomicLong(clock.wallTimeMs().coerceAtLeast(1L))
    private var nextGap = 1L
    // Durable mutations are accepted only when they fit in the bounded channel. Coalescible
    // state uses one replaceable slot per semantic operation instead of suspended senders.
    private val operations = Channel<RoomOperation>(MAX_OPERATION_QUEUE_DEPTH)
    private val operationScope = CoroutineScope(
        (ownerScope?.coroutineContext ?: EmptyCoroutineContext) +
            SupervisorJob(ownerScope?.coroutineContext?.get(Job)) +
            ioDispatcher + CoroutineName("user-data-actor"),
    )
    private val queueDepth = AtomicInteger()
    private val maxQueueDepth = AtomicInteger()
    private val submissionLock = Any()
    private val coalescedOperations = LinkedHashMap<String, RoomOperation>()
    private val playbackHistoryStore = RoomPlaybackHistoryStore(
        database?.playbackHistoryDao() ?: dao,
        ::enqueueCoalesced,
    )
    private val searchHistoryStore = RoomSearchHistoryStore(
        database?.searchHistoryDao() ?: dao,
        ::enqueueCoalesced,
    )

    // Actor-owned working values. Expose changes only after the revision transaction commits.
    private var workingPlaylists = emptyList<Playlist>()
    private var workingSmartPlaylists = emptyList<SmartPlaylist>()
    private val _userPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    override val playlists: StateFlow<List<Playlist>> = _userPlaylists.asStateFlow()

    private val _smartPlaylists = MutableStateFlow(SmartPlaylistDefaults.builtIns())
    override val smartPlaylists: StateFlow<List<SmartPlaylist>> = _smartPlaylists.asStateFlow()

    private val favoriteStore = RoomFavoritesStore(dao, ::enqueueMutation)
    private val _favoriteSongIds = MutableStateFlow<List<Long>>(emptyList())
    override val favoriteSongIds: StateFlow<List<Long>> = _favoriteSongIds.asStateFlow()

    private val _userDataReadiness = MutableStateFlow(UserDataReadiness.Initializing)
    override val userDataReadiness: StateFlow<UserDataReadiness> = _userDataReadiness.asStateFlow()

    private val _userDataSnapshot = MutableStateFlow(UserDataSnapshot())
    override val userDataSnapshot: StateFlow<UserDataSnapshot> = _userDataSnapshot.asStateFlow()

    private val _revisionedUserDataSnapshot = MutableStateFlow(RevisionedUserDataSnapshot(0L, UserDataSnapshot()))
    override val revisionedUserDataSnapshot: StateFlow<RevisionedUserDataSnapshot> =
        _revisionedUserDataSnapshot.asStateFlow()

    override val albumPlayCounts get() = playbackHistoryStore.albumPlayCounts
    override val songPlayCounts get() = playbackHistoryStore.songPlayCounts
    override val recentSongIds get() = playbackHistoryStore.recentSongIds
    override val recentAlbumIds get() = playbackHistoryStore.recentAlbumIds
    override val lastPlayedCollectionKind get() = playbackHistoryStore.lastPlayedCollectionKind
    override val lastPlayedCollectionId get() = playbackHistoryStore.lastPlayedCollectionId
    override val searchHistory get() = searchHistoryStore.searchHistory

    override suspend fun awaitProgressLoaded() {
        userDataReadiness.first { it != UserDataReadiness.Initializing }
    }

    override fun load(bookKey: String): AudiobookProgress? {
        if (bookKey.isBlank() || audiobookProgressByBookKey.isEmpty()) return null
        return audiobookProgressByBookKey[storageKeyForBook(bookKey)]
    }

    override fun save(bookKey: String, progress: AudiobookProgress, force: Boolean) {
        if (bookKey.isBlank() || !isValidMediaId(progress.songId)) return
        val storageKey = storageKeyForBook(bookKey)
        val normalized = progress.copy(
            positionMs = progress.positionMs.coerceAtLeast(0L),
            updatedAtMs = progress.updatedAtMs.coerceAtLeast(0L),
            bookElapsedMs = progress.bookElapsedMs?.coerceAtLeast(0L),
            bookDurationMs = progress.bookDurationMs?.takeIf { it > 0L },
        )
        val entity = normalized.toEntity(storageKey)
        val accepted = enqueueCoalescedOperation(
            name = "audiobook-progress:$storageKey",
            advancesUserDataRevision = false,
            onCommitted = {
                if (audiobookProgressByBookKey.put(storageKey, normalized) != normalized) {
                    audiobookRevision.value++
                }
            },
        ) {
            if (dao.audiobookProgress(storageKey) == entity) {
                false
            } else {
                dao.upsertAudiobookProgress(entity)
                true
            }
        }
        if (!accepted) {
            Log.w(TAG, "Audiobook progress checkpoint could not be queued.")
        } else if (force || normalized.completed || normalized.positionMs == 0L) {
            schedulePendingCoalescedWrites()
        }
    }

    override fun remapBookKey(oldBookKey: String, newBookKey: String): Deferred<Unit> = operationScope.async {
        if (oldBookKey.isBlank() || newBookKey.isBlank() || oldBookKey == newBookKey) return@async
        val oldKey = storageKeyForBook(oldBookKey)
        val newKey = storageKeyForBook(newBookKey)
        val remappedProgress = AtomicReference<AudiobookProgress?>(null)
        when (
            val result = enqueueMutation(
                name = "audiobook_progress.rekey",
                advancesUserDataRevision = false,
                onCommitted = {
                    audiobookProgressByBookKey.remove(oldKey)
                    remappedProgress.get()?.let {
                        audiobookProgressByBookKey[newKey] = it
                        audiobookRevision.value++
                    }
                },
            ) {
                val oldRow = dao.audiobookProgress(oldKey)
                    ?: return@enqueueMutation PlaylistMutationResult.Success(changed = false)
                val newRow = dao.audiobookProgress(newKey)
                val selected = if (newRow != null && newRow.updatedAtMs >= oldRow.updatedAtMs) newRow else oldRow
                val rewritten = selected.copy(bookKey = newKey)
                dao.upsertAudiobookProgress(rewritten)
                dao.deleteAudiobookProgress(oldKey)
                remappedProgress.set(rewritten.toDomain())
                PlaylistMutationResult.Success(changed = oldKey != newKey)
            }.await()
        ) {
            is PlaylistMutationResult.Success -> Unit
            is PlaylistMutationResult.Failure -> throw result.cause ?: IllegalStateException(result.reason)
            else -> error("Audiobook progress could not be re-keyed.")
        }
    }

    // Start only after every state flow is initialized. The actor may run on another
    // thread immediately, so starting it during an earlier property initializer can
    // publish the startup snapshot into fields that do not exist yet.
    private val ownerJob: Job = operationScope.launch(start = CoroutineStart.LAZY) {
        try {
            initialize()
            if (!lifecycle.compareAndSet(StoreLifecycle.Initializing, StoreLifecycle.Ready)) {
                synchronized(submissionLock) {
                    rejectPendingOperationsLocked()
                }
                return@launch
            }
            _userDataReadiness.value = UserDataReadiness.Ready
            for (operation in operations) {
                synchronized(submissionLock) {
                    // Keep queue accounting atomic with the sender's trySend bookkeeping.
                    queueDepth.decrementAndGet()
                    updatePendingOperationResourceLocked()
                }
                runOperation(operation)
                promoteCoalescedOperation()
            }
            if (released.get()) flushPendingRecoverySnapshot()
        } catch (cancelled: CancellationException) {
            if (!released.get()) failActor(cancelled)
            throw cancelled
        } catch (failure: RuntimeException) {
            failActor(failure)
        } catch (failure: Error) {
            failActor(failure)
        } finally {
            synchronized(submissionLock) {
                operations.close()
                rejectPendingOperationsLocked()
            }
            if (released.get()) {
                lifecycle.set(StoreLifecycle.Released)
                _userDataReadiness.value = UserDataReadiness.Released
            }
        }
    }

    init {
        ownerJob.start()
    }

    override fun createPlaylist(name: String): Deferred<PlaylistMutationResult> {
        return enqueueMutation("playlist.create") {
            val id = newId()
            val result = createPlaylistEntries(workingPlaylists, name, id)
                ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            dao.insertPlaylistAndVerify(result.createdPlaylist.toEntity())
            workingPlaylists = result.playlists
            PlaylistMutationResult.Success(result.createdPlaylist.id)
        }
    }

    override fun addSongsToPlaylist(
        playlistId: Long,
        songIds: List<Long>,
    ): Deferred<PlaylistMutationResult> {
        val submitted = songIds.toList()
        return enqueueMutation("playlist.add_songs") {
            if (submitted.all { it == 0L }) return@enqueueMutation PlaylistMutationResult.InvalidInput
            val current = workingPlaylists.firstOrNull { it.id == playlistId }
                ?: return@enqueueMutation PlaylistMutationResult.NotFound
            if (current.isSystem) return@enqueueMutation PlaylistMutationResult.NotAllowed
            val updated = addSongsToPlaylistEntries(workingPlaylists, playlistId, submitted)
                ?: return@enqueueMutation PlaylistMutationResult.Success(playlistId, changed = false)
            val playlist = updated.first { it.id == playlistId }
            if (playlist.songIds.size > MAX_PLAYLIST_SONG_COUNT) return@enqueueMutation PlaylistMutationResult.InvalidInput
            dao.replacePlaylistEntriesAndVerify(playlistId, playlist.songIds)
            workingPlaylists = updated
            PlaylistMutationResult.Success(playlistId)
        }
    }

    override fun renamePlaylist(
        playlistId: Long,
        name: String,
    ): Deferred<PlaylistMutationResult> = enqueueMutation("playlist.rename") {
        val current = workingPlaylists.firstOrNull { it.id == playlistId }
            ?: return@enqueueMutation PlaylistMutationResult.NotFound
        if (current.isSystem) return@enqueueMutation PlaylistMutationResult.NotAllowed
        val updated = renamePlaylistEntry(workingPlaylists, playlistId, name)
        if (updated == null) {
            return@enqueueMutation if (normalizePlaylistName(name).length !in 1..MAX_PLAYLIST_NAME_CHARS) {
                PlaylistMutationResult.InvalidInput
            } else {
                PlaylistMutationResult.Success(playlistId, changed = false)
            }
        }
        val playlist = updated.first { it.id == playlistId }
        dao.renamePlaylistAndVerify(playlistId, playlist.name)
        workingPlaylists = updated
        PlaylistMutationResult.Success(playlistId)
    }

    override fun updatePlaylistSongIds(
        playlistId: Long,
        songIds: List<Long>,
    ): Deferred<PlaylistMutationResult> {
        val submitted = songIds.toList()
        return enqueueMutation("playlist.update_songs") {
            val current = workingPlaylists.firstOrNull { it.id == playlistId }
                ?: return@enqueueMutation PlaylistMutationResult.NotFound
            if (current.isSystem) return@enqueueMutation PlaylistMutationResult.NotAllowed
            val updated = updatePlaylistSongIdsEntry(workingPlaylists, playlistId, submitted)
                ?: return@enqueueMutation PlaylistMutationResult.Success(playlistId, changed = false)
            val playlist = updated.first { it.id == playlistId }
            if (playlist.songIds.size > MAX_PLAYLIST_SONG_COUNT) return@enqueueMutation PlaylistMutationResult.InvalidInput
            dao.replacePlaylistEntriesAndVerify(playlistId, playlist.songIds)
            workingPlaylists = updated
            PlaylistMutationResult.Success(playlistId)
        }
    }

    override fun importPlaylists(playlists: List<Playlist>): Deferred<PlaylistMutationResult> {
        val submitted = playlists.map { it.copy(songIds = it.songIds.toList()) }
        return enqueueMutation("playlist.import") {
            if (submitted.isEmpty()) return@enqueueMutation PlaylistMutationResult.InvalidInput
            val candidates = distinctImportedPlaylists(workingPlaylists, submitted)
            if (candidates.isEmpty()) return@enqueueMutation PlaylistMutationResult.Success(changed = false)
            if (candidates.size > MAX_PLAYLIST_COUNT - workingPlaylists.size ||
                candidates.any { it.name.length > MAX_PLAYLIST_NAME_CHARS || it.songIds.size > MAX_PLAYLIST_SONG_COUNT }
            ) return@enqueueMutation PlaylistMutationResult.InvalidInput
            val imported = candidates.map { it.copy(id = newId()) }
            dao.insertPlaylistsWithEntries(
                playlists = imported.map(Playlist::toEntity),
                entries = imported.flatMap(Playlist::toEntryEntities),
            )
            workingPlaylists = workingPlaylists + imported
            PlaylistMutationResult.Success(changed = true)
        }
    }

    override fun deletePlaylists(playlistIds: Set<Long>): Deferred<PlaylistMutationResult> {
        val requestedIds = playlistIds.toSet()
        return enqueueMutation("playlist.delete") {
            if (requestedIds.isEmpty()) return@enqueueMutation PlaylistMutationResult.InvalidInput
            val selected = workingPlaylists.filter { it.id in requestedIds }
            if (selected.isEmpty()) return@enqueueMutation PlaylistMutationResult.NotFound
            if (selected.any(Playlist::isSystem)) return@enqueueMutation PlaylistMutationResult.NotAllowed
            val updated = deletePlaylistEntries(workingPlaylists, requestedIds)
                ?: return@enqueueMutation PlaylistMutationResult.Success(changed = false)
            dao.deletePlaylistsAndVerify(requestedIds)
            workingPlaylists = updated
            PlaylistMutationResult.Success(changed = true)
        }
    }

    override fun createSmartPlaylist(name: String): Deferred<PlaylistMutationResult> {
        return enqueueMutation("smart_playlist.create") {
            val id = newId()
            val result = createSmartPlaylistEntry(
                playlists = workingSmartPlaylists,
                name = name,
                nextSmartPlaylistId = id,
                nowMs = clock.wallTimeMs(),
            ) ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            val entity = result.createdPlaylist.validatedEntity() ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            dao.upsertSmartPlaylistAndVerify(entity)
            workingSmartPlaylists = result.playlists
            PlaylistMutationResult.Success(result.createdPlaylist.id)
        }
    }

    override fun createSmartPlaylist(playlist: SmartPlaylist): Deferred<PlaylistMutationResult> {
        val rules = playlist.rules.toList()
        return enqueueMutation("smart_playlist.create_definition") {
            val id = newId()
            val nowMs = clock.wallTimeMs()
            val result = createSmartPlaylistEntry(
                playlists = workingSmartPlaylists,
                name = playlist.name,
                nextSmartPlaylistId = id,
                nowMs = nowMs,
            ) ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            val created = result.createdPlaylist.copy(
                matchMode = playlist.matchMode,
                rules = rules,
                sort = playlist.sort,
                limit = playlist.limit,
                createdAtMs = playlist.createdAtMs.takeIf { it > 0L } ?: nowMs,
                updatedAtMs = nowMs,
            )
            val updatedPlaylists = result.playlists.map { current ->
                if (current.id == created.id) created else current
            }
            val entity = created.validatedEntity() ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            dao.upsertSmartPlaylistAndVerify(entity)
            workingSmartPlaylists = updatedPlaylists
            PlaylistMutationResult.Success(created.id)
        }
    }

    override fun updateSmartPlaylist(playlist: SmartPlaylist): Deferred<PlaylistMutationResult> {
        val draft = playlist.copy(rules = playlist.rules.toList())
        return enqueueMutation("smart_playlist.update") {
            val current = workingSmartPlaylists.firstOrNull { it.id == playlist.id }
                ?: return@enqueueMutation PlaylistMutationResult.NotFound
            if (current.isBuiltIn) return@enqueueMutation PlaylistMutationResult.NotAllowed
            if (draft.copy(name = normalizePlaylistName(draft.name), updatedAtMs = current.updatedAtMs) == current) {
                return@enqueueMutation PlaylistMutationResult.Success(current.id, changed = false)
            }
            val updated = updateSmartPlaylistEntry(
                playlists = workingSmartPlaylists,
                playlist = draft,
                nowMs = clock.wallTimeMs(),
            ) ?: return@enqueueMutation if (playlist.name.trim().isBlank()) {
                PlaylistMutationResult.InvalidInput
            } else {
                PlaylistMutationResult.Success(playlist.id, changed = false)
            }
            val persisted = updated.first { it.id == playlist.id }
            val entity = persisted.validatedEntity() ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            dao.upsertSmartPlaylistAndVerify(entity)
            workingSmartPlaylists = updated
            PlaylistMutationResult.Success(playlist.id)
        }
    }

    override fun deleteSmartPlaylists(playlistIds: Set<Long>): Deferred<PlaylistMutationResult> {
        val requestedIds = playlistIds.toSet()
        return enqueueMutation("smart_playlist.delete") {
            if (requestedIds.isEmpty()) return@enqueueMutation PlaylistMutationResult.InvalidInput
            if (workingSmartPlaylists.any { it.id in requestedIds && it.isBuiltIn }) {
                return@enqueueMutation PlaylistMutationResult.NotAllowed
            }
            val updated = deleteSmartPlaylistEntries(workingSmartPlaylists, requestedIds)
                ?: return@enqueueMutation PlaylistMutationResult.NotFound
            dao.deleteSmartPlaylistsAndVerify(requestedIds)
            workingSmartPlaylists = updated
            PlaylistMutationResult.Success(changed = true)
        }
    }

    override fun toggleFavoriteSong(songId: Long): Deferred<PlaylistMutationResult> {
        return favoriteStore.toggleFavoriteSong(songId)
    }

    override fun setFavoriteSongs(songIds: List<Long>, favorite: Boolean): Deferred<PlaylistMutationResult> {
        return favoriteStore.setFavoriteSongs(songIds, favorite)
    }

    override fun removeSongReferences(songIds: Set<Long>): Deferred<PlaylistMutationResult> {
        val requestedIds = songIds.toSet()
        return enqueueMutation("playlist.remove_song_references") {
            if (requestedIds.isEmpty()) return@enqueueMutation PlaylistMutationResult.InvalidInput
            val updated = removeSongReferencesFromPlaylists(workingPlaylists, requestedIds)
            if (updated == null && favoriteStore.songIds.none(requestedIds::contains)) {
                return@enqueueMutation PlaylistMutationResult.Success(changed = false)
            }
            dao.removeSongReferences(requestedIds)
            if (updated != null) workingPlaylists = updated
            favoriteStore.removeSongIds(requestedIds)
            PlaylistMutationResult.Success(changed = true)
        }
    }

    /** Re-keys persisted media references after library reconciliation proves a relocation. */
    fun relocateSongReferences(
        commitId: String,
        replacements: Map<Long, Long>,
    ): Deferred<PlaylistMutationResult> {
        val normalized = canonicalizeMediaIdRelocations(replacements)
        if (commitId.isBlank() || normalized.isNullOrEmpty()) return CompletableDeferred(PlaylistMutationResult.InvalidInput)
        var applied = false
        return enqueueMutation(
            name = "library.relocate_song_references",
            advancesUserDataRevision = true,
            onCommitted = {
                if (applied) {
                    // Pending history writes cannot be rolled back by republishing a snapshot.
                    // Apply the already flattened mapping only after the Room commit succeeds.
                    var updated: MutableList<Playlist>? = null
                    workingPlaylists.forEachIndexed { index, playlist ->
                        if (playlist.songIds.none(normalized::containsKey)) return@forEachIndexed
                        val result = updated ?: workingPlaylists.toMutableList().also { updated = it }
                        result[index] = playlist.copy(songIds = playlist.songIds.map { normalized[it] ?: it })
                    }
                    updated?.let { workingPlaylists = it }
                    favoriteStore.relocate(normalized)
                    playbackHistoryStore.relocateSongIds(normalized)
                    var progressChanged = false
                    audiobookProgressByBookKey.forEach { (bookKey, progress) ->
                        val replacementSongId = normalized[progress.songId]
                        if (replacementSongId != null && replacementSongId != progress.songId) {
                            audiobookProgressByBookKey[bookKey] = progress.copy(songId = replacementSongId)
                            progressChanged = true
                        }
                    }
                    if (progressChanged) audiobookRevision.value++
                }
            },
        ) {
            if (dao.libraryCommitRelocationApplied(commitId)) {
                return@enqueueMutation PlaylistMutationResult.Success(changed = false)
            }
            check(
                dao.insertLibraryCommitRelocation(
                    LibraryCommitRelocationEntity(commitId, clock.wallTimeMs()),
                ) >= 0L,
            ) { "Unable to record library relocation commit." }

            dao.relocateSongReferences(normalized)
            dao.relocateAudiobookProgress(normalized)
            applied = true
            PlaylistMutationResult.Success(changed = true)
        }
    }

    /** Imports only validated, portable user data; unresolved media remains in the backup. */
    fun restorePortableUserData(
        bytes: ByteArray,
        songs: List<Song>,
    ): Deferred<PlaylistMutationResult> {
        if (!bytes.hasValidBackupSize()) return CompletableDeferred(PlaylistMutationResult.InvalidInput)
        val submitted = bytes.copyOf()
        val library = songs.toList()
        return enqueuePortableRestore { current ->
            decodePortableUserData(submitted)?.completeRestore(current, library)
        }
    }

    fun restorePreparedUserData(
        expected: RevisionedUserDataSnapshot,
        prepared: UserDataSnapshot,
    ): Deferred<PlaylistMutationResult> = enqueuePortableRestore { current ->
        // The user can edit and then delete data while the backup is being read.
        prepared.takeIf { userDataRevision.get() == expected.revision && current == expected.snapshot }
    }

    private fun enqueuePortableRestore(
        resolve: (UserDataSnapshot) -> UserDataSnapshot?,
    ): Deferred<PlaylistMutationResult> {
        var restored: UserDataSnapshot? = null
        return enqueueMutation(
            name = "user_data.restore_portable",
            advancesUserDataRevision = true,
            onCommitted = { restored?.let(::publishDomainState) },
        ) {
            val current = currentSnapshot()
            val imported = resolve(current) ?: return@enqueueMutation PlaylistMutationResult.InvalidInput
            if (imported == current) return@enqueueMutation PlaylistMutationResult.Success(changed = false)
            restoreSnapshot(imported)
            restored = imported
            PlaylistMutationResult.Success(changed = true)
        }
    }

    override fun recordPlaybackTransition(songId: Long?, albumId: Long?) {
        synchronized(submissionLock) {
            playbackHistoryStore.recordPlaybackTransition(songId, albumId)
        }
    }

    override fun setRecentPlaybackIds(
        songIds: List<Long>,
        albumIds: List<Long>,
        lastPlayedCollectionKind: PlaybackCollectionKind?,
        lastPlayedCollectionId: Long?,
    ) {
        synchronized(submissionLock) {
            playbackHistoryStore.setRecentPlaybackIds(
                songIds,
                albumIds,
                lastPlayedCollectionKind,
                lastPlayedCollectionId,
            )
        }
    }

    override fun addSearchHistoryEntry(entry: SearchHistoryEntry) {
        synchronized(submissionLock) {
            searchHistoryStore.addSearchHistoryEntry(entry)
        }
    }

    override fun clearSearchHistoryEntries() {
        synchronized(submissionLock) {
            searchHistoryStore.clearSearchHistoryEntries()
        }
    }

    fun release(onDrained: () -> Unit = {}): Deferred<Unit> {
        synchronized(submissionLock) {
            if (released.get()) return releaseCompletion
            schedulePendingCoalescedWrites()
            released.set(true)
            lifecycle.set(StoreLifecycle.Releasing)
            promoteCoalescedOperationLocked()
            closeOperationsIfDrainedLocked()
        }
        synchronized(recoveryStateLock) {
            recoveryCheckpointJob?.cancel()
            recoveryCheckpointJob = null
        }
        ownerJob.invokeOnCompletion {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "User-data queue drained maxDepth=${maxQueueDepth.get()}")
            }
            operationScope.cancel()
            _userDataReadiness.value = UserDataReadiness.Released
            try {
                onDrained()
                releaseCompletion.complete(Unit)
            } catch (failure: Throwable) {
                releaseCompletion.completeExceptionally(failure)
            }
        }
        return releaseCompletion
    }

    private suspend fun initialize() {
        migrateLegacyAudiobookProgress()
        var migrationRequired = false
        var legacy = UserDataSnapshot()
        try {
            migrationRequired = !dao.migrationComplete(MIGRATION_ID)
            legacy = if (migrationRequired) readLegacyUserData(preferences) else UserDataSnapshot()
            if (migrationRequired) {
                val rows = SnapshotRows(legacy)
                dao.migrateLegacy(
                    playlists = rows.playlists,
                    entries = rows.playlistEntries,
                    smartPlaylists = rows.smartPlaylists,
                    favorites = rows.favorites,
                    songCounts = rows.songCounts,
                    albumCounts = rows.albumCounts,
                    recents = rows.recentPlayback,
                    searchHistory = rows.searchHistory,
                    collectionState = rows.collectionState,
                    migration = UserDataMigrationEntity(MIGRATION_ID, clock.wallTimeMs()),
                )
            }
            check(dao.migrationComplete(MIGRATION_ID))
            clearLegacyUserData(preferences)
            repairDeterministicUserDataIfNeeded()
            val snapshot = loadSnapshot()
            establishUserDataRevision(legacy, snapshot)
            publishSnapshot(snapshot)
            persistRecoverySnapshot(snapshot)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: SQLException) {
            if (!migrationRequired && restoreFromRecoverySnapshot()) return
            onMigrationFailure(legacy, failure)
        } catch (failure: IllegalStateException) {
            if (!migrationRequired && restoreFromRecoverySnapshot()) return
            onMigrationFailure(legacy, failure)
        }
    }

    private suspend fun migrateLegacyAudiobookProgress() {
        if (!dao.migrationComplete(AUDIOBOOK_PROGRESS_MIGRATION_ID)) {
            val legacyRows = legacyAudiobookProgress.readLegacyRows()
            dao.migrateLegacyAudiobookProgress(
                rows = legacyRows.map { (key, progress) -> progress.toEntity(key) },
                migration = UserDataMigrationEntity(AUDIOBOOK_PROGRESS_MIGRATION_ID, clock.wallTimeMs()),
            )
            legacyAudiobookProgress.clearLegacyRows()
        }
        audiobookProgressByBookKey.putAll(
            dao.audiobookProgressRows().associate { row -> row.bookKey to row.toDomain() },
        )
        if (audiobookProgressByBookKey.isNotEmpty()) audiobookRevision.value++
    }

    private class SnapshotRows(snapshot: UserDataSnapshot) {
        val playlists = snapshot.playlists.map(Playlist::toEntity)
        val playlistEntries = snapshot.playlists.flatMap(Playlist::toEntryEntities)
        val smartPlaylists = snapshot.smartPlaylists.map(SmartPlaylist::toEntity)
        val favorites = snapshot.favoriteSongIds.mapIndexed { index, id -> FavoriteSongEntity(id, index) }
        val songCounts = snapshot.songPlayCounts.map { (id, count) -> SongPlayCountEntity(id, count) }
        val albumCounts = snapshot.albumPlayCounts.map { (id, count) -> AlbumPlayCountEntity(id, count) }
        val recentPlayback = snapshot.recentSongIds.toRecentEntities(RECENT_KIND_SONG) +
            snapshot.recentAlbumIds.toRecentEntities(RECENT_KIND_ALBUM)
        val searchHistory = snapshot.searchHistory.mapIndexed { index, entry -> entry.toEntity(index) }
        val collectionState = PlaybackCollectionStateEntity(
            kind = snapshot.lastPlayedCollectionKind?.name,
            collectionId = snapshot.lastPlayedCollectionId,
        )
    }

    private suspend fun restoreSnapshot(snapshot: UserDataSnapshot) {
        val rows = SnapshotRows(snapshot)
        dao.restoreUserData(
            playlists = rows.playlists,
            playlistEntries = rows.playlistEntries,
            smartPlaylists = rows.smartPlaylists,
            favorites = rows.favorites,
            songCounts = rows.songCounts,
            albumCounts = rows.albumCounts,
            recentPlayback = rows.recentPlayback,
            searchHistory = rows.searchHistory,
            collectionState = rows.collectionState,
        )
    }

    private suspend fun restoreFromRecoverySnapshot(): Boolean {
        val recovery = recoverySnapshot?.read() ?: return false
        return try {
            restoreSnapshot(recovery)
            repairDeterministicUserDataIfNeeded()
            val restored = loadSnapshot()
            establishUserDataRevision(UserDataSnapshot(), restored)
            publishSnapshot(restored)
            persistRecoverySnapshot(restored)
            true
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: SQLException) {
            Log.e(TAG, safePrivacyFailureMessage("User-data recovery snapshot could not be restored.", failure))
            false
        } catch (failure: IllegalStateException) {
            Log.e(TAG, safePrivacyFailureMessage("User-data recovery snapshot could not be restored.", failure))
            false
        }
    }

    private fun onMigrationFailure(legacy: UserDataSnapshot, failure: RuntimeException): Nothing {
        Log.e(TAG, safePrivacyFailureMessage("User-data migration failed; legacy data remains available for retry.", failure))
        publishSnapshot(legacy)
        throw failure
    }

    private suspend fun loadSnapshot(): UserDataSnapshot {
        val playlistEntries = dao.playlistEntries().groupBy(UserPlaylistEntryEntity::playlistId)
        val collectionState = dao.playbackCollectionState()
        val recents = dao.recentPlayback().groupBy(RecentPlaybackEntity::kind)
        return UserDataSnapshot(
            playlists = dao.playlists().map { entity ->
                Playlist(
                    id = entity.playlistId,
                    name = entity.name,
                    songIds = playlistEntries[entity.playlistId].orEmpty().map(UserPlaylistEntryEntity::songId),
                    isSystem = entity.isSystem,
                )
            },
            smartPlaylists = dao.smartPlaylists().mapNotNull { entity ->
                deserializeSmartPlaylists(entity.payload).singleOrNull()
            },
            favoriteSongIds = dao.favorites().map(FavoriteSongEntity::songId),
            songPlayCounts = dao.songPlayCounts().associate { it.songId to it.playCount },
            albumPlayCounts = dao.albumPlayCounts().associate { it.albumId to it.playCount },
            recentSongIds = recents[RECENT_KIND_SONG].orEmpty().map(RecentPlaybackEntity::itemId),
            recentAlbumIds = recents[RECENT_KIND_ALBUM].orEmpty().map(RecentPlaybackEntity::itemId),
            lastPlayedCollectionKind = collectionState?.kind?.let { stored ->
                PlaybackCollectionKind.entries.firstOrNull { it.name == stored }
            },
            lastPlayedCollectionId = collectionState?.collectionId,
            searchHistory = dao.searchHistory().mapNotNull(SearchHistoryEntity::toDomain),
        )
    }

    private suspend fun repairDeterministicUserDataIfNeeded() {
        val maintenanceDao = database?.persistenceMaintenanceDao() ?: return
        if (maintenanceDao.foreignKeyViolationCount() > 0) return
        val plan = UserDataRepairer.plan(
            invalidPlaylistEntries = maintenanceDao.invalidPlaylistEntryCount() > 0,
            invalidFavorites = maintenanceDao.invalidFavoritePositionCount() > 0,
            invalidRecentPlayback = maintenanceDao.invalidRecentPositionCount() > 0,
            invalidSongPlayCounts = maintenanceDao.invalidSongPlayCountCount() > 0,
            invalidAlbumPlayCounts = maintenanceDao.invalidAlbumPlayCountCount() > 0,
        )
        if (!plan.isEmpty) dao.repairDeterministicUserData(plan)
    }

    private fun publishSnapshot(snapshot: UserDataSnapshot) {
        publishDomainState(snapshot)
        publishCommittedSnapshot(snapshot, userDataRevision.get())
    }

    private fun publishDomainState(snapshot: UserDataSnapshot) {
        workingPlaylists = snapshot.playlists
        workingSmartPlaylists = snapshot.smartPlaylists
        favoriteStore.publish(snapshot.favoriteSongIds)
        playbackHistoryStore.publish(
            songCounts = snapshot.songPlayCounts,
            albumCounts = snapshot.albumPlayCounts,
            songIds = snapshot.recentSongIds,
            albumIds = snapshot.recentAlbumIds,
            collectionKind = snapshot.lastPlayedCollectionKind,
            collectionId = snapshot.lastPlayedCollectionId,
        )
        searchHistoryStore.publish(snapshot.searchHistory)
    }

    private fun publishCommittedSnapshot(snapshot: UserDataSnapshot, revision: Long) {
        val previous = _revisionedUserDataSnapshot.value
        val changed = previous.snapshot != snapshot
        if (!changed && previous.revision == revision) return
        _revisionedUserDataSnapshot.value = RevisionedUserDataSnapshot(revision, snapshot)
        if (!changed) return
        _userDataSnapshot.value = snapshot
        if (previous.snapshot.playlists !== snapshot.playlists) _userPlaylists.value = snapshot.playlists
        if (previous.snapshot.favoriteSongIds !== snapshot.favoriteSongIds) _favoriteSongIds.value = favoriteStore.songIds
        if (previous.snapshot.smartPlaylists != snapshot.smartPlaylists) {
            _smartPlaylists.value = SmartPlaylistDefaults.builtIns() + snapshot.smartPlaylists
        }
        if (previous.snapshot.playlists === snapshot.playlists &&
            previous.snapshot.smartPlaylists === snapshot.smartPlaylists
        ) return
        val maxId = sequenceOf(snapshot.playlists.maxOfOrNull(Playlist::id), snapshot.smartPlaylists.maxOfOrNull(SmartPlaylist::id))
            .filterNotNull()
            .maxOrNull()
            ?: 0L
        val nextAfterPersisted = if (maxId == Long.MAX_VALUE) Long.MAX_VALUE else maxId + 1L
        nextId.updateAndGet { current -> maxOf(current, nextAfterPersisted) }
    }

    private suspend fun persistRecoverySnapshot(snapshot: UserDataSnapshot) {
        val recovery = recoverySnapshot ?: return
        when (recoverySnapshotChange(lastRecoverySnapshot.get(), snapshot)) {
            RecoverySnapshotChange.None -> return
            RecoverySnapshotChange.Structural -> {
                synchronized(recoveryStateLock) {
                    recoveryGeneration += 1L
                    pendingRecoverySnapshot = null
                    recoveryCheckpointJob?.cancel()
                    recoveryCheckpointJob = null
                }
                writeRecoverySnapshot(recovery, snapshot)
            }
            RecoverySnapshotChange.HighChurn -> {
                val shouldSchedule = synchronized(recoveryStateLock) {
                    pendingRecoverySnapshot = snapshot
                    recoveryGeneration += 1L
                    recoveryCheckpointJob?.isActive != true
                }
                if (shouldSchedule) {
                    val job = operationScope.launch {
                        delay(RECOVERY_CHECKPOINT_COALESCE_DELAY_MS)
                        flushRecoveryCheckpoint(recovery)
                    }
                    synchronized(recoveryStateLock) {
                        if (recoveryCheckpointJob?.isActive != true) {
                            recoveryCheckpointJob = job
                        } else {
                            job.cancel()
                        }
                    }
                }
            }
        }
    }

    private suspend fun flushRecoveryCheckpoint(
        recovery: UserDataRecoverySnapshot,
    ) {
        val pending = synchronized(recoveryStateLock) {
            val next = pendingRecoverySnapshot
            pendingRecoverySnapshot = null
            recoveryCheckpointJob = null
            next to recoveryGeneration
        }
        val snapshot = pending.first ?: return
        writeRecoverySnapshot(recovery, snapshot, pending.second)
    }

    private suspend fun flushPendingRecoverySnapshot() {
        val recovery = recoverySnapshot ?: return
        val snapshot = synchronized(recoveryStateLock) {
            val next = pendingRecoverySnapshot
            pendingRecoverySnapshot = null
            recoveryCheckpointJob = null
            next
        } ?: return
        writeRecoverySnapshot(recovery, snapshot)
    }

    private suspend fun writeRecoverySnapshot(
        recovery: UserDataRecoverySnapshot,
        snapshot: UserDataSnapshot,
        generation: Long? = null,
    ) {
        recoveryWriteMutex.withLock {
            if (generation != null && synchronized(recoveryStateLock) { generation != recoveryGeneration }) return
            try {
                recovery.write(snapshot)
                lastRecoverySnapshot.set(snapshot)
                recoveryWriteFailureReported.set(false)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: java.io.IOException) {
                if (recoveryWriteFailureReported.compareAndSet(false, true)) {
                    Log.w(TAG, safePrivacyFailureMessage("User-data recovery snapshot write failed.", failure))
                }
            } catch (failure: RuntimeException) {
                if (recoveryWriteFailureReported.compareAndSet(false, true)) {
                    Log.w(TAG, safePrivacyFailureMessage("User-data recovery snapshot write failed.", failure))
                }
            }
        }
    }

    private fun enqueueCoalesced(name: String, operation: suspend () -> Boolean) {
        enqueueCoalescedOperation(name, operation = operation)
    }

    private fun enqueueCoalescedOperation(
        name: String,
        advancesUserDataRevision: Boolean = true,
        onCommitted: () -> Unit = {},
        operation: suspend () -> Boolean,
    ): Boolean {
        return tryEnqueue(
            RoomOperation(
                name = name,
                execute = { PlaylistMutationResult.Success(changed = operation()) },
                advancesUserDataRevision = advancesUserDataRevision,
                onCommitted = onCommitted,
            ),
            coalescible = true,
        )
    }

    private fun schedulePendingCoalescedWrites() {
        synchronized(submissionLock) {
            playbackHistoryStore.schedulePendingWrites()
            searchHistoryStore.schedulePendingWrite()
        }
    }

    private fun enqueueMutation(
        name: String,
        operation: suspend () -> PlaylistMutationResult,
    ): Deferred<PlaylistMutationResult> = enqueueMutation(
        name = name,
        advancesUserDataRevision = true,
        onCommitted = {},
        operation = operation,
    )

    private fun enqueueMutation(
        name: String,
        advancesUserDataRevision: Boolean,
        onCommitted: () -> Unit,
        operation: suspend () -> PlaylistMutationResult,
    ): Deferred<PlaylistMutationResult> {
        schedulePendingCoalescedWrites()
        val completion = CompletableDeferred<PlaylistMutationResult>()
        val accepted = tryEnqueue(
            RoomOperation(
                name = name,
                execute = operation,
                completion = completion,
                advancesUserDataRevision = advancesUserDataRevision,
                onCommitted = onCommitted,
            ),
        )
        if (!accepted) {
            completion.complete(submissionFailure("User-data queue is full."))
        }
        return completion
    }

    private fun submissionFailure(message: String = "User-data store is released."): PlaylistMutationResult {
        val failure = actorFailure.get()
        return if (failure != null) {
            PlaylistMutationResult.Failure("User-data store failed.", failure)
        } else {
            PlaylistMutationResult.Failure(message)
        }
    }

    private fun tryEnqueue(operation: RoomOperation, coalescible: Boolean = false): Boolean {
        synchronized(submissionLock) {
            if (released.get() || lifecycle.get() == StoreLifecycle.Failed) return false
            val accepted = offerRoomOperation(
                queue = operations,
                pending = coalescedOperations,
                name = operation.name,
                operation = operation,
                coalescible = coalescible,
            ) {
                val depth = queueDepth.incrementAndGet()
                maxQueueDepth.updateAndGet { current -> maxOf(current, depth) }
            }
            updatePendingOperationResourceLocked()
            return accepted
        }
    }

    private fun promoteCoalescedOperation() {
        synchronized(submissionLock) {
            promoteCoalescedOperationLocked()
            closeOperationsIfDrainedLocked()
        }
    }

    private fun promoteCoalescedOperationLocked() {
        if (coalescedOperations.isEmpty()) return
        val entry = coalescedOperations.entries.first()
        if (!operations.trySend(entry.value).isSuccess) return
        coalescedOperations.remove(entry.key)
        val depth = queueDepth.incrementAndGet()
        maxQueueDepth.updateAndGet { current -> maxOf(current, depth) }
        updatePendingOperationResourceLocked()
    }

    private fun closeOperationsIfDrainedLocked() {
        if (released.get() && queueDepth.get() == 0 && coalescedOperations.isEmpty()) {
            operations.close()
            updatePendingOperationResourceLocked()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun runOperation(operation: RoomOperation) {
        val previousSnapshot = _revisionedUserDataSnapshot.value.snapshot
        var committed = false
        try {
            var revisionToPublish: Long? = null
            var operationResult: PlaylistMutationResult? = null
            val execute = suspend {
                val result = operation.execute()
                operationResult = result
                if (operation.advancesUserDataRevision && shouldAdvanceRevision(result)) {
                    val nextRevision = nextUserDataRevision()
                    revisionToPublish = nextRevision
                    database?.userDataDao()?.writeUserDataRevision(nextRevision)
                }
            }
            if (database != null) {
                database.withTransaction { execute() }
            } else {
                execute()
                revisionToPublish?.let(::persistLegacyUserDataRevision)
            }
            committed = true
            playbackHistoryStore.finishWrite(operation.name, committed = true)
            if (operation.name == "search_history") searchHistoryStore.finishWrite(committed = true)
            operation.onCommitted()
            revisionToPublish?.let(userDataRevision::set)
            val snapshot = currentSnapshot()
            publishCommittedSnapshot(snapshot, userDataRevision.get())
            persistRecoverySnapshot(snapshot)
            operation.completion?.complete(
                operationResult
                    ?: PlaylistMutationResult.Failure("Mutation did not produce a result."),
            )
        } catch (failure: CancellationException) {
            if (!committed) publishSnapshot(previousSnapshot)
            operation.completion?.cancel(failure)
            throw failure
        } catch (failure: SQLException) {
            if (!committed) publishSnapshot(previousSnapshot)
            Log.e(TAG, safePrivacyFailureMessage("User-data operation failed: ${operation.name}.", failure))
            operation.completion?.complete(PlaylistMutationResult.Failure("Database operation failed.", failure))
        } catch (failure: RuntimeException) {
            if (!committed) publishSnapshot(previousSnapshot)
            Log.e(TAG, safePrivacyFailureMessage("User-data operation failed: ${operation.name}.", failure))
            operation.completion?.complete(PlaylistMutationResult.Failure("User-data operation failed.", failure))
        } catch (failure: Error) {
            if (!committed) publishSnapshot(previousSnapshot)
            Log.e(TAG, safePrivacyFailureMessage("User-data actor encountered an unrecoverable operation failure: ${operation.name}.", failure))
            operation.completion?.complete(PlaylistMutationResult.Failure("User-data actor failed.", failure))
            throw failure
        } finally {
            if (!committed) {
                playbackHistoryStore.finishWrite(operation.name, committed = false)
                if (operation.name == "search_history") searchHistoryStore.finishWrite(committed = false)
            }
        }
    }

    private fun currentSnapshot(): UserDataSnapshot = UserDataSnapshot(
        playlists = workingPlaylists,
        smartPlaylists = workingSmartPlaylists,
        favoriteSongIds = favoriteStore.songIds,
        songPlayCounts = playbackHistoryStore.songPlayCounts.value,
        albumPlayCounts = playbackHistoryStore.albumPlayCounts.value,
        recentSongIds = playbackHistoryStore.recentSongIds.value,
        recentAlbumIds = playbackHistoryStore.recentAlbumIds.value,
        lastPlayedCollectionKind = playbackHistoryStore.lastPlayedCollectionKind.value,
        lastPlayedCollectionId = playbackHistoryStore.lastPlayedCollectionId.value,
        searchHistory = searchHistoryStore.searchHistory.value,
    )

    private fun failActor(failure: Throwable) {
        if (released.get()) return
        actorFailure.compareAndSet(null, failure)
        lifecycle.set(StoreLifecycle.Failed)
        _userDataReadiness.value = UserDataReadiness.Degraded
        Log.e(TAG, safePrivacyFailureMessage("User-data actor stopped; rejecting future operations.", failure))
        synchronized(submissionLock) {
            operations.close()
            rejectPendingOperationsLocked()
        }
    }

    private fun rejectPendingOperationsLocked() {
        rejectQueuedOperations()
        coalescedOperations.values.forEach { operation ->
            operation.completion?.complete(submissionFailure())
        }
        coalescedOperations.clear()
        updatePendingOperationResourceLocked()
    }

    private fun rejectQueuedOperations() {
        while (true) {
            val operation = operations.tryReceive().getOrNull() ?: break
            queueDepth.decrementAndGet()
            operation.completion?.complete(submissionFailure())
        }
        updatePendingOperationResourceLocked()
    }

    private fun updatePendingOperationResourceLocked() {
        resourceTracker.set(
            BackendResourceKind.PendingRoomOperation,
            queueDepth.get() + coalescedOperations.size,
        )
    }

    private fun newId(): Long {
        if (nextId.get() != Long.MAX_VALUE) return nextId.getAndUpdate(::nextPersistentUserDataId)
        // Restored IDs may exhaust the high end. The single writer also reserves each gap
        // for the remainder of an import, before the batch is visible in the flows.
        val used = workingPlaylists.mapTo(hashSetOf(), Playlist::id)
        workingSmartPlaylists.mapTo(used, SmartPlaylist::id)
        val id = generatePlaylistId(used, nextGap)
        nextGap = if (id == Long.MAX_VALUE) 1L else id + 1L
        return id
    }

    private fun storageKeyForBook(bookKey: String): String {
        audiobookStorageKeyCache.get()?.takeIf { it.first == bookKey }?.let { return it.second }
        return AudiobookProgressStore.storageKey(bookKey).also { storageKey ->
            audiobookStorageKeyCache.set(bookKey to storageKey)
        }
    }

    private suspend fun establishUserDataRevision(
        legacy: UserDataSnapshot,
        snapshot: UserDataSnapshot,
    ) {
        val persisted = database?.userDataDao()?.userDataRevision()?.coerceAtLeast(0L)
        if (persisted != null) {
            userDataRevision.set(persisted)
            return
        }
        val legacyRevision = preferences.getLong(USER_DATA_REVISION_KEY, 0L).coerceAtLeast(0L)
        val recovery = recoverySnapshot?.read()
        val hasExistingData = legacy != UserDataSnapshot() || snapshot != UserDataSnapshot() ||
            recovery != null && recovery != UserDataSnapshot()
        val initialRevision = if (hasExistingData) maxOf(legacyRevision, 1L) else legacyRevision
        if (database != null) database.userDataDao().writeUserDataRevision(initialRevision)
        userDataRevision.set(initialRevision)
    }

    private fun nextUserDataRevision(): Long {
        val current = userDataRevision.get()
        check(current < Long.MAX_VALUE) { "User-data revision space is exhausted." }
        return current + 1L
    }

    private fun persistLegacyUserDataRevision(next: Long) {
        check(preferences.edit().commitChanges { putLong(USER_DATA_REVISION_KEY, next) }) {
            "Unable to persist user-data revision"
        }
    }

    private fun shouldAdvanceRevision(result: PlaylistMutationResult?): Boolean {
        return when (result) {
            null -> true
            is PlaylistMutationResult.Success -> result.changed
            else -> false
        }
    }

    private companion object {
        const val TAG = "RoomUserDataStore"
        const val MIGRATION_ID = "shared_preferences_domain_data_v1"
        const val AUDIOBOOK_PROGRESS_MIGRATION_ID = "audiobook_progress_shared_preferences_v1"
        const val RECENT_KIND_SONG = "song"
        const val RECENT_KIND_ALBUM = "album"
        const val MAX_OPERATION_QUEUE_DEPTH = 128
        const val RECOVERY_CHECKPOINT_COALESCE_DELAY_MS = 750L
        const val USER_DATA_REVISION_KEY = "user_data_revision"
    }
}

internal fun <T> offerRoomOperation(
    queue: Channel<T>,
    pending: LinkedHashMap<String, T>,
    name: String,
    operation: T,
    coalescible: Boolean,
    onQueued: () -> Unit,
): Boolean {
    if (pending.isNotEmpty() && coalescible) {
        pending.remove(name)
        pending[name] = operation
        return true
    }
    while (pending.isNotEmpty()) {
        val entry = pending.entries.first()
        if (!queue.trySend(entry.value).isSuccess) return false
        pending.remove(entry.key)
        onQueued()
    }
    if (queue.trySend(operation).isSuccess) {
        onQueued()
        return true
    }
    if (!coalescible) return false
    pending[name] = operation
    return true
}

private enum class StoreLifecycle {
    Initializing,
    Ready,
    Failed,
    Releasing,
    Released,
}

enum class UserDataReadiness {
    Initializing,
    Ready,
    Degraded,
    Released,
}

private data class RoomOperation(
    val name: String,
    val execute: suspend () -> PlaylistMutationResult,
    val completion: CompletableDeferred<PlaylistMutationResult>? = null,
    val advancesUserDataRevision: Boolean = false,
    val onCommitted: () -> Unit = {},
)

internal fun nextPersistentUserDataId(current: Long): Long {
    check(current in 1 until Long.MAX_VALUE) { "User-data ID space is exhausted." }
    return current + 1L
}

data class UserDataSnapshot(
    val playlists: List<Playlist> = emptyList(),
    val smartPlaylists: List<SmartPlaylist> = emptyList(),
    val favoriteSongIds: List<Long> = emptyList(),
    val songPlayCounts: Map<Long, Int> = emptyMap(),
    val albumPlayCounts: Map<Long, Int> = emptyMap(),
    val recentSongIds: List<Long> = emptyList(),
    val recentAlbumIds: List<Long> = emptyList(),
    val lastPlayedCollectionKind: PlaybackCollectionKind? = null,
    val lastPlayedCollectionId: Long? = null,
    val searchHistory: List<SearchHistoryEntry> = emptyList(),
)

internal enum class RecoverySnapshotChange {
    None,
    Structural,
    HighChurn,
}

internal fun recoverySnapshotChange(
    previous: UserDataSnapshot?,
    current: UserDataSnapshot,
): RecoverySnapshotChange {
    if (previous == current) return RecoverySnapshotChange.None
    if (previous == null) return RecoverySnapshotChange.Structural
    return if (
        previous.playlists != current.playlists ||
            previous.smartPlaylists != current.smartPlaylists ||
            previous.favoriteSongIds != current.favoriteSongIds
    ) {
        RecoverySnapshotChange.Structural
    } else {
        RecoverySnapshotChange.HighChurn
    }
}

private fun readLegacyUserData(preferences: SharedPreferences): UserDataSnapshot {
    return UserDataSnapshot(
        playlists = deserializePlaylists(preferences.stringOrNull(LegacyUserDataKeys.PLAYLISTS))
            .distinctBy(Playlist::id),
        smartPlaylists = deserializeSmartPlaylists(preferences.stringOrNull(LegacyUserDataKeys.SMART_PLAYLISTS))
            .distinctBy(SmartPlaylist::id),
        favoriteSongIds = preferences.idList(LegacyUserDataKeys.FAVORITES),
        songPlayCounts = preferences.playCounts(LegacyUserDataKeys.SONG_PLAY_COUNTS),
        albumPlayCounts = preferences.playCounts(LegacyUserDataKeys.ALBUM_PLAY_COUNTS),
        recentSongIds = preferences.idList(LegacyUserDataKeys.RECENT_SONG_IDS).take(24),
        recentAlbumIds = preferences.idList(LegacyUserDataKeys.RECENT_ALBUM_IDS).take(24),
        lastPlayedCollectionKind = preferences.stringOrNull(LegacyUserDataKeys.LAST_COLLECTION_KIND)
            ?.let { value -> PlaybackCollectionKind.entries.firstOrNull { it.name == value } },
        lastPlayedCollectionId = preferences.longOrNull(LegacyUserDataKeys.LAST_COLLECTION_ID)
            ?.takeIf { it != 0L },
        searchHistory = preferences.stringOrNull(LegacyUserDataKeys.SEARCH_HISTORY)
            ?.split(PreferenceCollectionCodec.RECORD_SEPARATOR)
            ?.mapNotNull(PreferenceCollectionCodec::deserializeSearchHistory)
            .orEmpty()
            .distinctBy(SearchHistoryEntry::key)
            .take(6),
    )
}

private fun clearLegacyUserData(preferences: SharedPreferences) {
    preferences.edit {
        LegacyUserDataKeys.ALL.forEach(::remove)
    }
}

private object LegacyUserDataKeys {
    const val SEARCH_HISTORY = "search_history"
    const val PLAYLISTS = "playlists"
    const val NEXT_PLAYLIST_ID = "next_playlist_id"
    const val SMART_PLAYLISTS = "smart_playlists"
    const val NEXT_SMART_PLAYLIST_ID = "next_smart_playlist_id"
    const val FAVORITES = "favorite_song_ids"
    const val ALBUM_PLAY_COUNTS = "album_play_counts"
    const val SONG_PLAY_COUNTS = "song_play_counts"
    const val RECENT_SONG_IDS = "recent_song_ids"
    const val RECENT_ALBUM_IDS = "recent_album_ids"
    const val LAST_COLLECTION_KIND = "last_played_collection_kind"
    const val LAST_COLLECTION_ID = "last_played_collection_id"
    val ALL = setOf(
        SEARCH_HISTORY,
        PLAYLISTS,
        NEXT_PLAYLIST_ID,
        SMART_PLAYLISTS,
        NEXT_SMART_PLAYLIST_ID,
        FAVORITES,
        ALBUM_PLAY_COUNTS,
        SONG_PLAY_COUNTS,
        RECENT_SONG_IDS,
        RECENT_ALBUM_IDS,
        LAST_COLLECTION_KIND,
        LAST_COLLECTION_ID,
    )
}

private fun SharedPreferences.idList(key: String): List<Long> = stringOrNull(key)
    ?.split(',')
    ?.mapNotNull(String::toLongOrNull)
    ?.let(::normalizeFavoriteSongIds)
    .orEmpty()

private fun SharedPreferences.playCounts(key: String): Map<Long, Int> = stringOrNull(key)
    ?.let(PreferenceCollectionCodec::deserializePlayCounts)
    .orEmpty()

private fun SharedPreferences.stringOrNull(key: String): String? = try {
    getString(key, null)
} catch (_: ClassCastException) {
    null
}

private fun SharedPreferences.longOrNull(key: String): Long? {
    if (!contains(key)) return null
    return try {
        getLong(key, 0L)
    } catch (_: ClassCastException) {
        null
    }
}

private fun Playlist.toEntity(): UserPlaylistEntity = UserPlaylistEntity(id, name, isSystem)

private fun AudiobookProgress.toEntity(bookKey: String): AudiobookProgressEntity = AudiobookProgressEntity(
    bookKey = bookKey,
    songId = songId,
    positionMs = positionMs,
    completed = completed,
    updatedAtMs = updatedAtMs,
    bookElapsedMs = bookElapsedMs,
    bookDurationMs = bookDurationMs,
)

private fun AudiobookProgressEntity.toDomain(): AudiobookProgress = AudiobookProgress(
    songId = songId,
    positionMs = positionMs.coerceAtLeast(0L),
    completed = completed,
    updatedAtMs = updatedAtMs.coerceAtLeast(0L),
    bookElapsedMs = bookElapsedMs?.coerceAtLeast(0L),
    bookDurationMs = bookDurationMs?.takeIf { it > 0L },
)


private fun Playlist.toEntryEntities(): List<UserPlaylistEntryEntity> = songIds.mapIndexed { index, songId ->
    UserPlaylistEntryEntity(id, songId, index)
}

// A successful Room write is not durable if reopening would discard the definition.
private fun SmartPlaylist.validatedEntity(): UserSmartPlaylistEntity? =
    toEntity().takeIf { deserializeSmartPlaylists(it.payload).singleOrNull() == this }

private fun SmartPlaylist.toEntity(): UserSmartPlaylistEntity = UserSmartPlaylistEntity(
    playlistId = id,
    payload = serializeSmartPlaylists(listOf(this)),
)

private fun List<Long>.toRecentEntities(kind: String): List<RecentPlaybackEntity> =
    mapIndexed { index, id -> RecentPlaybackEntity(kind, id, index) }
