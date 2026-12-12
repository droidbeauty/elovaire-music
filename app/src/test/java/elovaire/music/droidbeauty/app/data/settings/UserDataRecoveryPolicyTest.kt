package elovaire.music.droidbeauty.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class UserDataRecoveryPolicyTest {
    @Test
    fun semanticallyIdenticalStateDoesNotRewriteRecoverySnapshot() {
        val persisted = UserDataSnapshot(favoriteSongIds = listOf(1L, 2L))

        assertEquals(RecoverySnapshotChange.None, recoverySnapshotChange(persisted, persisted.copy()))
        assertEquals(RecoverySnapshotChange.Structural, recoverySnapshotChange(null, persisted))
    }

    @Test
    fun highChurnHistoryIsClassifiedSeparatelyFromStructuralUserData() {
        val persisted = UserDataSnapshot(favoriteSongIds = listOf(1L))

        assertEquals(
            RecoverySnapshotChange.HighChurn,
            recoverySnapshotChange(persisted, persisted.copy(recentSongIds = listOf(2L))),
        )
        assertEquals(
            RecoverySnapshotChange.Structural,
            recoverySnapshotChange(persisted, persisted.copy(favoriteSongIds = listOf(2L))),
        )
    }
}
