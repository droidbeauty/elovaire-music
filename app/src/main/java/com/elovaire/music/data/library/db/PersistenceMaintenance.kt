package elovaire.music.droidbeauty.app.data.library.db

import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationJournal
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationRecoveryResult
import androidx.room.Dao
import androidx.room.RawQuery
import androidx.room.Query
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

// Both ordering tables have a unique position index, so these bounds prove
// there are no gaps without counting the predecessors of every row.
internal const val DENSE_FAVORITES =
    "SELECT COUNT(*) = 0 OR (MIN(position) = 0 AND MAX(position) = COUNT(*) - 1) FROM favorite_songs"

internal data class PlaylistPosition(val playlistId: Long, val position: Long, val orphan: Boolean)

@Dao
internal interface PersistenceMaintenanceDao {
    @Query("SELECT COUNT(*) FROM pragma_foreign_key_check")
    suspend fun foreignKeyViolationCount(): Int

    @RawQuery
    suspend fun quickCheck(query: SupportSQLiteQuery): List<String>

    @Query("DELETE FROM media_mutations WHERE recoveryBackupPath IS NULL AND status IN ('Completed', 'Cancelled', 'Failed') AND updatedAtMs < :cutoffMs")
    suspend fun deleteTerminalMutationsBefore(cutoffMs: Long): Int

    @Query("SELECT COUNT(*) FROM media_mutations WHERE status = 'NeedsRepair'")
    suspend fun repairRequiredMutationCount(): Int

    // Positions are unique per playlist. A range of 0..count-1 is therefore
    // gapless. Read individual positions only for suspect or orphaned groups.
    @Query(
        "SELECT e.playlistId, e.position, p.playlistId IS NULL AS orphan " +
            "FROM user_playlist_entries e LEFT JOIN user_playlists p ON p.playlistId = e.playlistId " +
            "WHERE e.playlistId IN (" +
            "SELECT playlistId FROM user_playlist_entries GROUP BY playlistId " +
            "HAVING MIN(position) != 0 OR MAX(position) != COUNT(*) - 1 " +
            "OR playlistId NOT IN (SELECT playlistId FROM user_playlists)) " +
            "ORDER BY e.playlistId, e.position",
    )
    suspend fun suspectPlaylistPositions(): List<PlaylistPosition>

    suspend fun invalidPlaylistEntryCount(): Int {
        var playlistId: Long? = null
        var expected = 0L
        var invalid = 0
        for (row in suspectPlaylistPositions()) {
            if (row.playlistId != playlistId) {
                playlistId = row.playlistId
                expected = 0L
            }
            if (row.orphan || row.position != expected) invalid++
            expected++
        }
        return invalid
    }

    @Query("SELECT position FROM favorite_songs WHERE NOT (" + DENSE_FAVORITES + ") ORDER BY position")
    suspend fun suspectFavoritePositions(): LongArray

    suspend fun invalidFavoritePositionCount(): Int {
        val positions = suspectFavoritePositions()
        return positions.indices.count { positions[it] != it.toLong() }
    }

    @Query("SELECT COUNT(*) FROM song_play_counts WHERE playCount < 0")
    suspend fun invalidSongPlayCountCount(): Int

    @Query("SELECT COUNT(*) FROM album_play_counts WHERE playCount < 0")
    suspend fun invalidAlbumPlayCountCount(): Int

    @Query(
        "SELECT CASE WHEN EXISTS (SELECT kind FROM recent_playback GROUP BY kind " +
            "HAVING MIN(position) != 0 OR MAX(position) != COUNT(*) - 1) THEN " +
            "(SELECT COUNT(*) FROM recent_playback AS recent WHERE recent.position != " +
            "(SELECT COUNT(*) FROM recent_playback AS prior WHERE prior.kind = recent.kind " +
            "AND prior.position < recent.position)) ELSE 0 END",
    )
    suspend fun invalidRecentPositionCount(): Int

    @Query("SELECT COUNT(*) FROM user_smart_playlists WHERE trim(payload) = ''")
    suspend fun invalidSmartPlaylistCount(): Int

}

internal enum class PersistenceHealthStatus {
    Healthy,
    RepairableUserState,
    AmbiguousUserState,
    FatalStorageFailure,
}

internal data class DatabaseHealth(
    val foreignKeysValid: Boolean,
    val orphanCount: Int,
    val recoveryRequired: Boolean,
    val userDataConsistent: Boolean = true,
    val status: PersistenceHealthStatus = PersistenceHealthStatus.Healthy,
    val physicalIntegrityValid: Boolean = true,
)

internal class PersistenceMaintenance(
    private val dao: PersistenceMaintenanceDao,
    private val mutationJournal: MediaMutationJournal,
    private val clock: AppClock = AndroidAppClock,
    private val userDataDao: UserDataDao? = null,
) {
    suspend fun recoverCritical(): Boolean {
        return recoverMutationBatches { mutationJournal.recoverIncomplete() }
    }

    suspend fun checkAndPrune(): DatabaseHealth {
        val physicalIntegrityValid = dao.quickCheck(SimpleSQLiteQuery("PRAGMA quick_check")) == listOf("ok")
        if (!physicalIntegrityValid) {
            return DatabaseHealth(
                foreignKeysValid = false,
                orphanCount = -1,
                recoveryRequired = true,
                status = PersistenceHealthStatus.FatalStorageFailure,
                physicalIntegrityValid = false,
            )
        }
        val foreignKeyViolationCount = dao.foreignKeyViolationCount()
        val repairRequired = dao.repairRequiredMutationCount() > 0
        val invalidSmartPlaylists = dao.invalidSmartPlaylistCount()
        val repairPlan = UserDataRepairer.plan(
            invalidPlaylistEntries = dao.invalidPlaylistEntryCount() > 0,
            invalidFavorites = dao.invalidFavoritePositionCount() > 0,
            invalidRecentPlayback = dao.invalidRecentPositionCount() > 0,
            invalidSongPlayCounts = dao.invalidSongPlayCountCount() > 0,
            invalidAlbumPlayCounts = dao.invalidAlbumPlayCountCount() > 0,
        )
        val userDataConsistent = when {
            repairPlan.isEmpty -> invalidSmartPlaylists == 0
            userDataDao == null -> false
            else -> {
                userDataDao.repairDeterministicUserData(repairPlan)
                dao.invalidPlaylistEntryCount() == 0 &&
                    dao.invalidFavoritePositionCount() == 0 &&
                    dao.invalidSongPlayCountCount() == 0 &&
                    dao.invalidAlbumPlayCountCount() == 0 &&
                    dao.invalidRecentPositionCount() == 0 &&
                    dao.invalidSmartPlaylistCount() == 0
            }
        }
        dao.deleteTerminalMutationsBefore(terminalMutationCutoff(clock.wallTimeMs()))
        return DatabaseHealth(
            foreignKeysValid = foreignKeyViolationCount == 0,
            orphanCount = 0,
            recoveryRequired = repairRequired || !userDataConsistent,
            userDataConsistent = userDataConsistent,
            physicalIntegrityValid = physicalIntegrityValid,
            status = when {
                foreignKeyViolationCount > 0 -> PersistenceHealthStatus.FatalStorageFailure
                repairRequired -> PersistenceHealthStatus.AmbiguousUserState
                invalidSmartPlaylists > 0 -> PersistenceHealthStatus.AmbiguousUserState
                !userDataConsistent -> PersistenceHealthStatus.RepairableUserState
                else -> PersistenceHealthStatus.Healthy
            },
        )
    }

}

internal suspend fun recoverMutationBatches(
    recoverBatch: suspend () -> MediaMutationRecoveryResult,
): Boolean {
    while (true) {
        when (val result = recoverBatch()) {
            is MediaMutationRecoveryResult.Failure -> return false
            is MediaMutationRecoveryResult.Success -> {
                if (result.remainingCount == 0) return true
                if (result.recoveredCount == 0) return false
            }
        }
    }
}

internal fun terminalMutationCutoff(nowMs: Long): Long {
    return (nowMs - TERMINAL_MUTATION_RETENTION_MS).coerceAtLeast(0L)
}

private const val TERMINAL_MUTATION_RETENTION_MS = 30L * 24L * 60L * 60L * 1_000L
