package elovaire.music.droidbeauty.app.core

import android.database.sqlite.SQLiteException
import android.util.Log
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkInventoryStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceMutationJournal
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceMutationMarker
import elovaire.music.droidbeauty.app.data.library.network.recover
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationJournal
import elovaire.music.droidbeauty.app.data.mutation.MediaMutationRecoveryResult
import java.security.GeneralSecurityException
import java.io.Closeable
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

internal data class DurableRecoveryResult(
    val mediaMutationRecoverySucceeded: Boolean,
    val networkRecoverySucceeded: Boolean,
    val blockedSourceIds: Set<String>,
)

/** Owns the bounded, journal-backed recovery work required before durable startup is ready. */
internal class DurableRecoveryRuntime(
    private val mediaMutationJournal: MediaMutationJournal,
    private val networkSourceMutationJournal: NetworkSourceMutationJournal,
    private val networkSourceStore: NetworkLibrarySourceStore,
    private val networkCredentialStoreProvider: () -> NetworkCredentialStore,
    private val networkInventoryStore: NetworkInventoryStore,
    private val invalidateNetworkSourceRuntime: ((sourceId: String) -> Unit)?,
    private val beginNetworkCacheMutation: ((sourceId: String) -> Closeable)? = null,
    private val reconcileOfflineOwnership: (suspend (String, NetworkLibrarySource?) -> Unit)? = null,
    private val purgeServerArtwork: (suspend (String) -> Unit)? = null,
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun recover(): DurableRecoveryResult {
        val mediaMutationRecoverySucceeded = recoverCriticalMediaMutations()
        var networkRecoverySucceeded = true
        val blockedSourceIds = try {
            networkSourceMutationJournal.recover(
                sourceStore = networkSourceStore,
                credentialStore = networkCredentialStoreProvider(),
                inventoryStore = networkInventoryStore,
                invalidateRuntime = invalidateNetworkSourceRuntime,
                perMarkerTimeoutMs = NETWORK_RECOVERY_PER_MARKER_TIMEOUT_MS,
                beginCacheMutation = beginNetworkCacheMutation,
                reconcileOfflineOwnership = reconcileOfflineOwnership,
                purgeServerArtwork = purgeServerArtwork,
            )
            emptySet()
        } catch (_: TimeoutCancellationException) {
            networkRecoverySucceeded = false
            pendingNetworkSourceIds()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            networkRecoverySucceeded = false
            Log.w(TAG, safePrivacyFailureMessage("Network source mutation recovery deferred", failure))
            pendingNetworkSourceIds()
        } catch (failure: SQLiteException) {
            networkRecoverySucceeded = false
            Log.w(TAG, safePrivacyFailureMessage("Network source mutation recovery deferred", failure))
            pendingNetworkSourceIds()
        } catch (failure: IllegalStateException) {
            networkRecoverySucceeded = false
            Log.w(TAG, safePrivacyFailureMessage("Network source mutation recovery deferred", failure))
            pendingNetworkSourceIds()
        } catch (failure: SecurityException) {
            networkRecoverySucceeded = false
            Log.w(TAG, safePrivacyFailureMessage("Network source mutation recovery deferred", failure))
            pendingNetworkSourceIds()
        } catch (failure: GeneralSecurityException) {
            networkRecoverySucceeded = false
            Log.w(TAG, safePrivacyFailureMessage("Network source credential recovery deferred", failure))
            pendingNetworkSourceIds()
        } catch (failure: RuntimeException) {
            networkRecoverySucceeded = false
            Log.e(TAG, safePrivacyFailureMessage("Network source mutation recovery failed", failure))
            pendingNetworkSourceIds()
        }
        return DurableRecoveryResult(
            mediaMutationRecoverySucceeded = mediaMutationRecoverySucceeded,
            networkRecoverySucceeded = networkRecoverySucceeded,
            blockedSourceIds = blockedSourceIds,
        )
    }

    private fun pendingNetworkSourceIds(): Set<String> = networkSourceMutationJournal.pending()
        .mapTo(linkedSetOf(), NetworkSourceMutationMarker::sourceId)

    @Suppress("TooGenericExceptionCaught")
    private suspend fun recoverCriticalMediaMutations(): Boolean {
        return try {
            when (val result = mediaMutationJournal.recoverIncomplete()) {
                is MediaMutationRecoveryResult.Success -> result.remainingCount == 0
                is MediaMutationRecoveryResult.Failure -> false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: SQLiteException) {
            Log.w(TAG, safePrivacyFailureMessage("Media mutation recovery deferred", failure))
            false
        } catch (failure: IllegalStateException) {
            Log.w(TAG, safePrivacyFailureMessage("Media mutation recovery deferred", failure))
            false
        } catch (failure: RuntimeException) {
            Log.e(TAG, safePrivacyFailureMessage("Media mutation recovery failed", failure))
            false
        }
    }

    private companion object {
        const val NETWORK_RECOVERY_PER_MARKER_TIMEOUT_MS = 15_000L
        const val TAG = "DurableRecovery"
    }
}
