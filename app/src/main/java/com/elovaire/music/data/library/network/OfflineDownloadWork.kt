package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select

internal suspend fun runOfflineWorker(
    onFailure: (Exception) -> ListenableWorker.Result,
    cleanup: () -> Unit,
    work: suspend () -> ListenableWorker.Result,
): ListenableWorker.Result = try {
    networkOperationResult(attempt = { work() }, onFailure = onFailure)
} finally {
    cleanup()
}

/** Stop optional transfers after a confirmed integrity failure, allowing their durable cleanup to finish. */
internal suspend fun runOfflineWorkUntilRevoked(
    decisions: StateFlow<IntegrityDecision>,
    work: suspend () -> ListenableWorker.Result,
): ListenableWorker.Result = coroutineScope {
    val transfer = async { work() }
    val revocation = async {
        decisions.first {
            it == IntegrityDecision.DisallowedTool || it == IntegrityDecision.UnauthorizedSignature ||
                it == IntegrityDecision.VerificationUnavailable
        }
    }
    try {
        select {
            revocation.onAwait {
                transfer.cancelAndJoin()
                ListenableWorker.Result.success()
            }
            transfer.onAwait { it }
        }
    } finally {
        revocation.cancel()
    }
}

/** A transient admission race retries; a confirmed block relies on authorized startup recovery. */
internal fun offlineWorkWhenNotAdmitted(decision: IntegrityDecision): ListenableWorker.Result =
    when (decision) {
        IntegrityDecision.Checking, IntegrityDecision.Allowed -> ListenableWorker.Result.retry()
        IntegrityDecision.DisallowedTool, IntegrityDecision.UnauthorizedSignature,
        IntegrityDecision.VerificationUnavailable -> ListenableWorker.Result.success()
    }

/** A bounded attempt: WorkManager can resume the durable checkpoint in another attempt. */
class OfflineDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val itemKey = inputData.getString(KEY_ITEM) ?: return Result.failure()
        val requestId = inputData.getString(KEY_REQUEST) ?: return Result.failure()
        if (!validOfflineWorkIdentity(itemKey, requestId)) return Result.failure()
        val app = applicationContext as ElovaireApp
        if (app.integrityCoordinator.ensureEvaluated() != IntegrityDecision.Allowed ||
            !app.integrityCoordinator.allowsAccess()
        ) return offlineWorkWhenNotAdmitted(app.integrityCoordinator.decision.value)
        var database: ElovaireDatabase? = null
        var transferStarted = false
        var transferFinished = false
        return runOfflineWorkUntilRevoked(app.integrityCoordinator.decision) {
            runOfflineWorker(
                onFailure = { failure ->
                    app.diagnosticsRuntime.recordWorkerFailure("offline-download", failure)
                    if (!transferStarted || transferFinished || classifyOfflineTransferFailure(failure).state == OfflineDownloadState.RetryableFailure) {
                        Result.retry()
                    } else {
                        Result.failure()
                    }
                },
                cleanup = { database?.close() },
            ) {
                // AppContainer owns the single registry and therefore shares admission with playback.
                val registry = withContext(Dispatchers.Main.immediate) {
                    app.integrityCoordinator.ifAllowed { app.container.offlineNetworkRegistry() }
                } ?: return@runOfflineWorker offlineWorkWhenNotAdmitted(app.integrityCoordinator.decision.value)
                val openedDatabase = ElovaireDatabase.create(applicationContext)
                database = openedDatabase
                val engine = OfflineTransferEngine(
                    openedDatabase.offlineDownloadDao(),
                    OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1")),
                    registry,
                    OFFLINE_FREE_SPACE_RESERVE_BYTES,
                )
                transferStarted = true
                val completed = withTimeoutOrNull(OFFLINE_ATTEMPT_TIMEOUT_MS) {
                    engine.transfer(itemKey, requestId)
                    transferFinished = true
                    enqueueOfflineFileReconciliation(applicationContext).result.get()
                    true
                } ?: false
                if (completed) Result.success() else Result.retry()
            }
        }
    }

}

private const val OFFLINE_ATTEMPT_TIMEOUT_MS = 8L * 60L * 1_000L
private const val OFFLINE_FREE_SPACE_RESERVE_BYTES = 256L * 1024L * 1024L

internal object OfflineDownloadWork {
    fun enqueue(context: Context, itemKey: String, requestId: String): Operation =
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueName(itemKey, requestId), ExistingWorkPolicy.KEEP, request(itemKey, requestId),
        )

    fun cancel(context: Context, itemKey: String, requestId: String): Operation =
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName(itemKey, requestId))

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
private const val KEY_OWNER_KIND = "offline_owner_kind"
private const val KEY_OWNER_ID = "offline_owner_id"

private fun validOfflineWorkIdentity(itemKey: String, requestId: String): Boolean =
    itemKey.length == 64 && itemKey.all { it in '0'..'9' || it in 'a'..'f' } &&
        requestId.length in 1..128 && requestId.all { it.isLetterOrDigit() || it == '-' || it == '_' }

private fun validOfflineCollectionIdentity(kind: String, id: String): Boolean =
    kind in setOf("album", "playlist") && id.toLongOrNull()?.toString() == id

/** Processes one collection in bounded pages without creating a WorkManager request per track. */
class OfflineCollectionWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val kind = inputData.getString(KEY_OWNER_KIND) ?: return Result.failure()
        val id = inputData.getString(KEY_OWNER_ID) ?: return Result.failure()
        if (!validOfflineCollectionIdentity(kind, id)) return Result.failure()
        val app = applicationContext as ElovaireApp
        if (app.integrityCoordinator.ensureEvaluated() != IntegrityDecision.Allowed ||
            !app.integrityCoordinator.allowsAccess()
        ) return offlineWorkWhenNotAdmitted(app.integrityCoordinator.decision.value)
        var database: ElovaireDatabase? = null
        return runOfflineWorkUntilRevoked(app.integrityCoordinator.decision) {
            runOfflineWorker(
                onFailure = { failure ->
                    app.diagnosticsRuntime.recordWorkerFailure("offline-collection-worker", failure)
                    Result.retry()
                },
                cleanup = { database?.close() },
            ) {
                val registry = withContext(Dispatchers.Main.immediate) {
                    app.integrityCoordinator.ifAllowed { app.container.offlineNetworkRegistry() }
                } ?: return@runOfflineWorker offlineWorkWhenNotAdmitted(app.integrityCoordinator.decision.value)
                val openedDatabase = ElovaireDatabase.create(applicationContext)
                database = openedDatabase
                val dao = openedDatabase.offlineDownloadDao()
                val engine = OfflineTransferEngine(dao,
                    OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1")),
                    registry, OFFLINE_FREE_SPACE_RESERVE_BYTES)
                val finished = withTimeoutOrNull(OFFLINE_ATTEMPT_TIMEOUT_MS) {
                    val complete = processOfflineCollection(dao, kind, id,
                        transfer = { engine.transfer(it.itemKey, it.requestId) },
                        recordFailure = { app.diagnosticsRuntime.recordWorkerFailure("offline-collection-download", it) })
                    enqueueOfflineFileReconciliation(applicationContext).result.get()
                    complete
                }
                if (finished == true) Result.success() else Result.retry()
            }
        }
    }
}

/** Processes fresh items before retryable failures, with bounded database pages. */
internal suspend fun processOfflineCollection(
    dao: OfflineDownloadDao,
    kind: String,
    id: String,
    transfer: suspend (OfflineDownloadEntity) -> Unit,
    recordFailure: (Exception) -> Unit,
): Boolean {
    var after = ""
    var processedFresh = false
    var needsRetry = false
    suspend fun processPage(retryable: Boolean): Boolean {
        val page = dao.pendingCollectionDownloads(kind, id, after, retryable)
        if (page.isEmpty()) return false
        for (download in page) {
            currentCoroutineContext().ensureActive()
            if (!retryable) processedFresh = true
            networkOperationResult(
                attempt = { transfer(download) },
                onFailure = { failure ->
                    recordFailure(failure)
                    val state = dao.download(download.itemKey)?.state
                    if (state in setOf(OfflineDownloadState.Queued.name, OfflineDownloadState.Downloading.name,
                            OfflineDownloadState.RetryableFailure.name)) needsRetry = true
                },
            )
        }
        after = page.last().itemKey
        return true
    }
    while (processPage(retryable = false)) { }
    if (!processedFresh) {
        after = ""
        while (processPage(retryable = true)) { }
    } else if (dao.pendingCollectionDownloads(kind, id, "", retryable = true).isNotEmpty()) {
        needsRetry = true
    }
    return !needsRetry
}

internal object OfflineCollectionWork {
    fun enqueue(context: Context, ownerKind: String, ownerId: String): Operation {
        return WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(uniqueName(ownerKind, ownerId), ExistingWorkPolicy.APPEND_OR_REPLACE,
                request(ownerKind, ownerId))
    }

    internal fun request(ownerKind: String, ownerId: String): OneTimeWorkRequest {
        require(validOfflineCollectionIdentity(ownerKind, ownerId))
        return OneTimeWorkRequestBuilder<OfflineCollectionWorker>()
            .setInputData(workDataOf(KEY_OWNER_KIND to ownerKind, KEY_OWNER_ID to ownerId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build()
    }

    internal fun uniqueName(ownerKind: String, ownerId: String): String {
        require(validOfflineCollectionIdentity(ownerKind, ownerId))
        return "offline-collection-${networkFingerprint("$ownerKind:$ownerId")}"
    }
}

/** Retries without network constraints when a snapshot is still open or storage is unavailable. */
class OfflineRemovalWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val itemKey = inputData.getString(KEY_ITEM) ?: return Result.failure()
        val requestId = inputData.getString(KEY_REQUEST) ?: return Result.failure()
        if (!validOfflineWorkIdentity(itemKey, requestId)) return Result.failure()
        var database: ElovaireDatabase? = null
        return runOfflineWorker(
            onFailure = { failure ->
                (applicationContext as ElovaireApp).diagnosticsRuntime.recordWorkerFailure("offline-removal", failure)
                Result.retry()
            },
            cleanup = { database?.close() },
        ) {
            val openedDatabase = ElovaireDatabase.create(applicationContext)
            database = openedDatabase
            val removed = withContext(Dispatchers.IO) {
                OfflineRemovalEngine(openedDatabase.offlineDownloadDao(),
                    OfflineMediaFileStore(File(applicationContext.filesDir, "remote-offline-v1"))).remove(itemKey, requestId)
            }
            if (removed) Result.success() else Result.retry()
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

/** Durable, bounded dispatcher for removals marked during source mutations. */
class OfflineRemovalSweepWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        var database: ElovaireDatabase? = null
        return runOfflineWorker(
            onFailure = { failure ->
                (applicationContext as ElovaireApp).diagnosticsRuntime.recordWorkerFailure("offline-removal-sweep", failure)
                Result.retry()
            },
            cleanup = { database?.close() },
        ) {
            val openedDatabase = ElovaireDatabase.create(applicationContext)
            database = openedDatabase
            withContext(Dispatchers.IO) {
                var after = ""
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val page = openedDatabase.offlineDownloadDao().pendingRemovals(after)
                    if (page.isEmpty()) break
                    page.forEach { removal ->
                        currentCoroutineContext().ensureActive()
                        OfflineRemovalWork.enqueue(applicationContext, removal.itemKey, removal.requestId).result.get()
                    }
                    after = page.last().itemKey
                }
            }
            Result.success()
        }
    }
}

internal fun enqueueOfflineRemovalSweep(context: Context): Operation =
    WorkManager.getInstance(context.applicationContext)
        .enqueue(OneTimeWorkRequestBuilder<OfflineRemovalSweepWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build())

/** Retries if a superseded snapshot is still held by a playback reader. */
class OfflineFileReconciliationWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        var database: ElovaireDatabase? = null
        return runOfflineWorker(
            onFailure = { failure ->
                (applicationContext as ElovaireApp).diagnosticsRuntime.recordWorkerFailure("offline-file-reconciliation", failure)
                Result.retry()
            },
            cleanup = { database?.close() },
        ) {
            val openedDatabase = ElovaireDatabase.create(applicationContext)
            database = openedDatabase
            val complete = withContext(Dispatchers.IO) {
                OfflineFileReconciler(openedDatabase.offlineDownloadDao(), File(applicationContext.filesDir, "remote-offline-v1"))
                    .reconcile()
            }
            if (complete) Result.success() else Result.retry()
        }
    }
}

internal fun enqueueOfflineFileReconciliation(context: Context): Operation =
    WorkManager.getInstance(context.applicationContext)
        .enqueue(OneTimeWorkRequestBuilder<OfflineFileReconciliationWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build())
