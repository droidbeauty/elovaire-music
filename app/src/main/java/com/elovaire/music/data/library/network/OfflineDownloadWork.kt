package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A bounded attempt: WorkManager can resume the durable checkpoint in another attempt. */
class OfflineDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val itemKey = inputData.getString(KEY_ITEM) ?: return Result.failure()
        val requestId = inputData.getString(KEY_REQUEST) ?: return Result.failure()
        if (!validOfflineWorkIdentity(itemKey, requestId)) return Result.failure()
        val app = applicationContext as ElovaireApp
        var database: ElovaireDatabase? = null
        var transferStarted = false
        return try {
            // AppContainer owns the single registry and therefore shares admission with playback.
            val registry = withContext(Dispatchers.Main.immediate) { app.container.offlineNetworkRegistry() }
            database = ElovaireDatabase.create(applicationContext)
            val engine = OfflineTransferEngine(
                database.offlineDownloadDao(),
                OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1")),
                registry,
                FREE_SPACE_RESERVE_BYTES,
            )
            transferStarted = true
            val completed = withTimeoutOrNull(ATTEMPT_TIMEOUT_MS) {
                engine.transfer(itemKey, requestId)
                true
            } ?: false
            if (completed) Result.success() else Result.retry()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            app.diagnosticsRuntime.recordWorkerFailure("offline-download", failure)
            if (!transferStarted || classifyOfflineTransferFailure(failure).state == OfflineDownloadState.RetryableFailure) {
                Result.retry()
            } else {
                Result.failure()
            }
        } finally {
            database?.close()
        }
    }

    private companion object {
        const val ATTEMPT_TIMEOUT_MS = 8L * 60L * 1_000L
        const val FREE_SPACE_RESERVE_BYTES = 256L * 1024L * 1024L
    }
}

internal object OfflineDownloadWork {
    fun enqueue(context: Context, itemKey: String, requestId: String): Operation =
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueName(itemKey, requestId), ExistingWorkPolicy.KEEP, request(itemKey, requestId),
        )

    internal fun request(itemKey: String, requestId: String): OneTimeWorkRequest {
        require(validOfflineWorkIdentity(itemKey, requestId))
        return OneTimeWorkRequestBuilder<OfflineDownloadWorker>()
            .setInputData(workDataOf(KEY_ITEM to itemKey, KEY_REQUEST to requestId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build()
    }

    internal fun uniqueName(itemKey: String, requestId: String): String {
        require(validOfflineWorkIdentity(itemKey, requestId))
        return "offline-download-$itemKey-$requestId"
    }
}

private const val KEY_ITEM = "offline_item"
private const val KEY_REQUEST = "offline_request"

private fun validOfflineWorkIdentity(itemKey: String, requestId: String): Boolean =
    itemKey.length == 64 && itemKey.all { it in '0'..'9' || it in 'a'..'f' } &&
        requestId.length in 1..128 && requestId.all { it.isLetterOrDigit() || it == '-' || it == '_' }

/** Retries without network constraints when a snapshot is still open or storage is unavailable. */
class OfflineRemovalWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val itemKey = inputData.getString(KEY_ITEM) ?: return Result.failure()
        val requestId = inputData.getString(KEY_REQUEST) ?: return Result.failure()
        if (!validOfflineWorkIdentity(itemKey, requestId)) return Result.failure()
        var database: ElovaireDatabase? = null
        return try {
            database = ElovaireDatabase.create(applicationContext)
            val removed = withContext(Dispatchers.IO) {
                OfflineRemovalEngine(database.offlineDownloadDao(),
                    OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1"))).remove(itemKey, requestId)
            }
            if (removed) Result.success() else Result.retry()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            (applicationContext as ElovaireApp).diagnosticsRuntime.recordWorkerFailure("offline-removal", failure)
            Result.retry()
        } finally {
            database?.close()
        }
    }
}

internal object OfflineRemovalWork {
    fun enqueue(context: Context, itemKey: String, requestId: String): Operation {
        require(validOfflineWorkIdentity(itemKey, requestId))
        val request = OneTimeWorkRequestBuilder<OfflineRemovalWorker>()
            .setInputData(workDataOf(KEY_ITEM to itemKey, KEY_REQUEST to requestId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build()
        return WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("offline-removal-$itemKey-$requestId", ExistingWorkPolicy.KEEP, request)
    }
}
