package elovaire.music.droidbeauty.app.data.update

import androidx.core.content.edit
import androidx.core.net.toUri
import elovaire.music.droidbeauty.app.data.settings.commitChanges
import elovaire.music.droidbeauty.app.platform.readWithProgress

import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.provider.Settings
import androidx.core.content.FileProvider
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppBackgroundWorkPolicy
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.AppWorkKind
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRegistry
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.data.settings.UpdatePreferencesStore
import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class GitHubUpdateController(
    context: Context,
    private val scope: CoroutineScope,
    private val preferences: UpdatePreferencesStore,
    private val backgroundWorkPolicy: AppBackgroundWorkPolicy,
    private val clock: AppClock = AndroidAppClock,
    resourceTracker: BackendResourceTracker = BackendResourceRegistry,
) : UpdateController {
    private val appContext = context.applicationContext
    private val boundedHttpTransport = BoundedHttpTransport(
        connectTimeoutMs = 12_000,
        readTimeoutMs = 12_000,
        resourceTracker = resourceTracker,
    )
    private val _uiState = MutableStateFlow(AppUpdateUiState())
    override val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()
    override val isSupported: Boolean = true
    private val started = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val updateDownloadLock = Any()
    private var updateDownloadGeneration = 0L
    private var foregroundJob: Job? = null
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var startupJob: Job? = null
    private var cleanupJob: Job? = null
    private var installHandoffRestoreJob: Job? = null
    private var pendingInstallApk: File? = null
    private var installHandoff: InstallHandoff? = null
    private var resumeInstallAfterPermission = false
    private var pendingAutomaticCheck = false
    private var lastAutomaticFailureElapsedMs: Long? = null
    private val handoffPreferences = allowStrictModeDiskReads {
        appContext.getSharedPreferences(INSTALL_HANDOFF_PREFERENCES, Context.MODE_PRIVATE)
    }

    override fun start() {
        if (released.get() || !started.compareAndSet(false, true)) return
        installHandoffRestoreJob = scope.launch {
            withContext(Dispatchers.IO) { restoreInstallHandoff() }
        }
        foregroundJob = scope.launch {
            backgroundWorkPolicy.isForeground.collect { foreground ->
                if (released.get()) return@collect
                if (foreground) {
                    installHandoffRestoreJob?.join()
                    if (reconcileInstallHandoff()) return@collect
                    if (launchPendingInstallIfAllowed()) return@collect
                    if (pendingAutomaticCheck) {
                        pendingAutomaticCheck = false
                        checkForUpdates()
                    }
                } else {
                    checkJob?.cancel()
                    checkJob = null
                    if (_uiState.value.isDownloading) cancelDownload()
                }
            }
        }
    }

    override fun checkForUpdates(force: Boolean) {
        if (released.get()) return
        if (!backgroundWorkPolicy.canStart(AppWorkKind.ForegroundOnlyMaintenance, userInitiated = force)) {
            if (!force) pendingAutomaticCheck = true
            return
        }
        if (checkJob?.isActive == true || downloadJob?.isActive == true) return
        val automaticStart = if (force) null else {
            val now = clock.wallTimeMs()
            if (!shouldRunAutomaticUpdateCheck(
                    lastSuccessfulWallTimeMs = preferences.lastAutomaticUpdateCheckAtMs(),
                    nowWallTimeMs = now,
                    lastFailureElapsedTimeMs = lastAutomaticFailureElapsedMs,
                    nowElapsedTimeMs = clock.elapsedTimeMs(),
                    successIntervalMs = AUTOMATIC_CHECK_INTERVAL_MS,
                    failureBackoffMs = AUTOMATIC_FAILURE_BACKOFF_MS,
                )
            ) return
            now
        }
        checkJob = scope.launch {
            _uiState.update { it.copy(isChecking = true, errorMessage = null, transientStatus = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    ElovaireTrace.section("update_release_fetch") {
                        GitHubReleaseClient.fetchNewerRelease(BuildConfig.VERSION_NAME, boundedHttpTransport)
                    }
                }
            }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            if (automaticStart != null) {
                if (result.isSuccess) {
                    lastAutomaticFailureElapsedMs = null
                    preferences.setLastAutomaticUpdateCheckAtMs(automaticStart)
                } else {
                    lastAutomaticFailureElapsedMs = clock.elapsedTimeMs()
                }
            }
            val release = result.getOrNull()
            val dismissed = preferences.dismissedUpdateVersion.value
            if (dismissed != null && !AppVersionPolicy.isNewer(dismissed, BuildConfig.VERSION_NAME)) {
                preferences.setDismissedUpdateVersion(null)
            }
            val shouldShow = release != null && (force || dismissed == null || !AppVersionPolicy.isSame(dismissed, release.versionName))
            _uiState.update {
                it.copy(
                    availableRelease = release.takeIf { shouldShow },
                    isChecking = false,
                    errorMessage = result.exceptionOrNull()?.let { updateUserMessage(it, "Unable to check for updates") },
                    transientStatus = if (force && release == null && result.isSuccess) {
                        AppUpdateTransientStatus.UpToDate
                    } else null,
                )
            }
        }.also { job ->
            job.invokeOnCompletion { cause ->
                if (checkJob === job) checkJob = null
                if (!released.get() && cause is CancellationException) {
                    _uiState.update { it.copy(isChecking = false) }
                }
            }
        }
    }

    override fun dismissAvailableUpdate() {
        val version = _uiState.value.availableRelease?.versionName ?: return
        preferences.setDismissedUpdateVersion(version)
        _uiState.update { it.copy(availableRelease = null, errorMessage = null) }
    }

    override fun startUpdate() {
        if (released.get() || downloadJob?.isActive == true) return
        if (!backgroundWorkPolicy.canStart(AppWorkKind.UserInitiatedLongTransfer, userInitiated = true)) return
        val release = _uiState.value.availableRelease ?: return
        val downloadGeneration = synchronized(updateDownloadLock) { ++updateDownloadGeneration }
        downloadJob = scope.launch {
            val existing = pendingInstallApk?.takeIf { it.isFile && it.name == release.assetFileName }
            val apk = if (existing != null) {
                if (!verifyDownloadedApkOrReport(existing, release)) return@launch
                existing
            } else {
                _uiState.update { it.copy(isDownloading = true, isInstalling = false, installPermissionRequired = false, downloadProgress = 0f, errorMessage = null) }
                runCatching {
                    withContext(Dispatchers.IO) { downloadReleaseApk(release, downloadGeneration) }
                }.getOrElse { failure ->
                    if (failure is CancellationException) throw failure
                    reportFailure(failure, "Update download failed")
                    return@launch
                }
            }
            pendingInstallApk = apk
            _uiState.update { it.copy(isDownloading = false, isInstalling = true, installPermissionRequired = false, downloadProgress = 1f, errorMessage = null) }
            if (!ensureInstallerPermission(apk)) return@launch
            if (!launchInstallerOrReport(apk, release)) return@launch
        }.also { job ->
            job.invokeOnCompletion { cause ->
                if (downloadJob === job) downloadJob = null
                if (!released.get() && cause is CancellationException) {
                    _uiState.update { it.copy(isDownloading = false, isInstalling = false, installPermissionRequired = false, downloadProgress = null) }
                }
            }
        }
    }

    override fun clearInstallState() {
        pendingInstallApk = null
        resumeInstallAfterPermission = false
        clearPersistedHandoff()
        _uiState.update {
            it.copy(
                isDownloading = false,
                isInstalling = false,
                installPermissionRequired = false,
                downloadProgress = null,
                installState = AppUpdateInstallState.None,
            )
        }
    }

    override fun clearTransientStatus() {
        _uiState.update { it.copy(transientStatus = null) }
    }

    override fun scheduleStartupMaintenance() {
        if (released.get() || startupJob != null) return
        startupJob = scope.launch {
            delay(STARTUP_UPDATE_CHECK_DELAY_MS)
            if (!backgroundWorkPolicy.isForeground.value) {
                pendingAutomaticCheck = true
                return@launch
            }
            checkForUpdates()
        }
        cleanupJob = scope.launch(Dispatchers.IO) {
            delay(STARTUP_CLEANUP_DELAY_MS)
            cleanupStagedFiles()
        }
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        invalidateDownloadGeneration()
        foregroundJob?.cancel()
        checkJob?.cancel()
        downloadJob?.cancel()
        startupJob?.cancel()
        cleanupJob?.cancel()
        installHandoffRestoreJob?.cancel()
    }

    private fun cancelDownload() {
        invalidateDownloadGeneration()
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(isDownloading = false, downloadProgress = null) }
    }

    private suspend fun downloadReleaseApk(release: AppReleaseInfo, generation: Long): File {
        val directory = updatesDirectory().apply { mkdirs() }
        require(AppUpdateIntegrity.isSafeApkFileName(release.assetFileName)) { "Update asset name is invalid" }
        val target = File(directory, release.assetFileName)
        val part = AppUpdateIntegrity.createTemporaryDownloadFile(directory)
        var completed = false
        var committed = false
        try {
            withTrustedConnection(
                release.downloadUrl,
                "application/vnd.android.package-archive",
                urlPolicy = { url -> isTrustedReleaseAssetUrl(url, release.tagName, release.assetFileName) },
            ) { connection, deadlineNanos ->
                if (connection.responseCode !in 200..299) error("Update download failed")
                val expectedLength = connection.contentLengthLong.takeIf { it > 0L }
                val downloadLimit = AppUpdateIntegrity.downloadLimit(expectedLength, release.assetSizeBytes)
                var copied = 0L
                val throttler = UpdateDownloadProgressThrottler()
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.readWithProgress(buffer) {
                                connection.readTimeout = minOf(
                                    UPDATE_READ_TIMEOUT_MS,
                                    remainingHttpTimeoutMs(deadlineNanos, System.nanoTime()),
                                )
                            }
                            if (count < 0) break
                            copied = AppUpdateIntegrity.checkedDownloadedByteCount(copied, count, downloadLimit)
                            output.write(buffer, 0, count)
                            val progress = expectedLength?.let { (copied.toFloat() / it).coerceIn(0f, 1f) }
                            if (progress != null && throttler.shouldEmit(progress, clock.elapsedTimeMs())) {
                                _uiState.update { it.copy(downloadProgress = progress) }
                            }
                        }
                    }
                }
                if (copied <= 0L || (expectedLength != null && copied != expectedLength)) error("Downloaded update is incomplete")
            }
            val verifiedLength = part.length()
            release.assetSizeBytes?.let { require(verifiedLength == it) { "Downloaded update is incomplete" } }
            verifyDownloadedApk(part, release)
            val coroutineContext = currentCoroutineContext()
            synchronized(updateDownloadLock) {
                coroutineContext.ensureActive()
                if (generation != updateDownloadGeneration) {
                    throw CancellationException("Update download was superseded")
                }
                AppUpdateIntegrity.commitVerifiedDownload(part, target)
                committed = true
            }
            require(target.length() == verifiedLength) { "Downloaded update is incomplete" }
            completed = true
            return target
        } finally {
            if (!completed) {
                part.delete()
                if (committed) target.delete()
            }
        }
    }

    private suspend fun verifyDownloadedApkOrReport(file: File, release: AppReleaseInfo): Boolean {
        val result = runCatching { withContext(Dispatchers.IO) { verifyDownloadedApk(file, release) } }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        if (result.isSuccess) return true
        file.delete()
        pendingInstallApk = null
        reportFailure(result.exceptionOrNull() ?: IllegalStateException("Downloaded update is invalid"), "Unable to verify update")
        return false
    }

    private suspend fun verifyDownloadedApk(file: File, release: AppReleaseInfo) {
        require(file.isFile && file.length() > 0L) { "Downloaded update is invalid" }
        val checksum = release.checksumSha256 ?: release.checksumUrl?.let { url ->
            val response = boundedHttpTransport.get(
                rawUrl = url,
                headers = mapOf(
                    "Accept" to "text/plain",
                    "User-Agent" to "Elovaire/${BuildConfig.VERSION_NAME}",
                ),
                maxBytes = MAX_CHECKSUM_TEXT_CHARS,
                allowCrossOriginRedirect = true,
                urlPolicy = { candidate ->
                    isTrustedReleaseAssetUrl(candidate, release.tagName, "${release.assetFileName}.sha256") ||
                        isTrustedReleaseAssetUrl(candidate, release.tagName, "${release.assetFileName}.sha256sum")
                },
            )
            if (response.statusCode !in 200..299) error("Unable to verify update")
            AppUpdateIntegrity.expectedSha256(
                response.body.toString(Charsets.UTF_8),
                release.assetFileName,
            )
        } ?: error("Unable to verify update")
        require(AppUpdateIntegrity.verifySha256(file, checksum)) { "Update verification failed" }
        val packageInfo = appContext.packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: error("Downloaded update is not a valid app")
        require(packageInfo.packageName == BuildConfig.APPLICATION_ID) { "Downloaded update targets another app" }
        val expectedVersion = AppVersionPolicy.normalize(release.versionName)
        require(AppVersionPolicy.normalize(packageInfo.versionName.orEmpty()) == expectedVersion) { "Downloaded update version is invalid" }
        require(packageInfo.longVersionCode > BuildConfig.VERSION_CODE) { "Downloaded update is not newer" }
        val installed = appContext.packageManager.getPackageInfo(
            BuildConfig.APPLICATION_ID,
            PackageManager.GET_SIGNING_CERTIFICATES,
        )
        val installedSigning = installed.signingInfo ?: error("Installed app signing information is unavailable")
        val candidateSigning = packageInfo.signingInfo ?: error("Downloaded app signing information is unavailable")
        require(
            isUpdateSignerTrusted(
                installedCurrentSigners = signatureDigests(installedSigning.apkContentsSigners),
                candidateCurrentSigners = signatureDigests(candidateSigning.apkContentsSigners),
                candidateSigningHistory = signatureDigests(candidateSigning.signingCertificateHistory),
                installedHasMultipleSigners = installedSigning.hasMultipleSigners(),
                candidateHasMultipleSigners = candidateSigning.hasMultipleSigners(),
            ),
        ) {
            "Downloaded update is signed by an unknown certificate"
        }
    }

    private fun signatureDigests(signatures: Array<android.content.pm.Signature>?): Set<String> {
        return signatures.orEmpty().map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { byte -> "%02x".format(byte) }
        }.toSet()
    }

    private fun ensureInstallerPermission(file: File): Boolean {
        if (appContext.packageManager.canRequestPackageInstalls()) return true
        pendingInstallApk = file
        resumeInstallAfterPermission = true
        _uiState.update {
            it.copy(
                isDownloading = false,
                isInstalling = false,
                installPermissionRequired = true,
                downloadProgress = null,
                installState = AppUpdateInstallState.AwaitingPermission,
                errorMessage = "Allow installing updates from this source first",
            )
        }
        val opened = runCatching {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${appContext.packageName}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) reportFailure(IllegalStateException("Unable to open install permission settings"), "Unable to open install permission settings")
        return false
    }

    private suspend fun launchPendingInstallIfAllowed(): Boolean {
        val file = pendingInstallApk ?: return false
        if (!resumeInstallAfterPermission || !appContext.packageManager.canRequestPackageInstalls()) return false
        val release = _uiState.value.availableRelease ?: return false
        if (!verifyDownloadedApkOrReport(file, release)) return false
        resumeInstallAfterPermission = false
        _uiState.update { it.copy(isInstalling = true, installPermissionRequired = false, errorMessage = null) }
        return launchInstallerOrReport(file, release)
    }

    private suspend fun launchInstallerOrReport(file: File, release: AppReleaseInfo): Boolean {
        val handoff = InstallHandoff(
            fileName = file.name,
            expectedVersion = release.versionName,
            expectedSizeBytes = release.assetSizeBytes,
            timestampMs = clock.wallTimeMs(),
        )
        val persisted = withContext(Dispatchers.IO) {
            handoffPreferences.edit().commitChanges {
                putString(KEY_HANDOFF_FILE_NAME, handoff.fileName)
                putString(KEY_HANDOFF_VERSION, handoff.expectedVersion)
                putLong(KEY_HANDOFF_SIZE, handoff.expectedSizeBytes ?: -1L)
                putLong(KEY_HANDOFF_TIMESTAMP, handoff.timestampMs)
            }
        }
        if (!persisted) {
            reportFailure(IllegalStateException("Unable to persist update installer handoff"), "Unable to persist update installer handoff")
            return false
        }
        val result = runCatching {
            val uri = FileProvider.getUriForFile(appContext, "${BuildConfig.APPLICATION_ID}.update.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(intent)
        }
        result.exceptionOrNull()?.let {
            clearPersistedHandoff()
            reportFailure(it, "The update was not installed")
            return false
        }
        installHandoff = handoff
        _uiState.update {
            it.copy(
                isDownloading = false,
                isInstalling = true,
                installPermissionRequired = false,
                downloadProgress = null,
                errorMessage = null,
                installState = AppUpdateInstallState.InstallerHandoffPending,
            )
        }
        return true
    }

    private fun restoreInstallHandoff() {
        val fileName = handoffPreferences.getString(KEY_HANDOFF_FILE_NAME, null)
        val expectedVersion = handoffPreferences.getString(KEY_HANDOFF_VERSION, null)
        val timestampMs = handoffPreferences.getLong(KEY_HANDOFF_TIMESTAMP, 0L)
        val handoff = InstallHandoff(
            fileName = fileName.orEmpty(),
            expectedVersion = expectedVersion.orEmpty(),
            expectedSizeBytes = handoffPreferences.getLong(KEY_HANDOFF_SIZE, -1L)
                .takeIf { it > 0L },
            timestampMs = timestampMs,
        )
        val file = File(updatesDirectory(), handoff.fileName)
        if (!isValidInstallHandoff(handoff, file, clock.wallTimeMs())) {
            clearPersistedHandoff()
            if (fileName != null && AppUpdateIntegrity.isSafeApkFileName(fileName)) file.delete()
            return
        }
        installHandoff = handoff
        pendingInstallApk = file
        _uiState.update {
            it.copy(
                isInstalling = true,
                installState = AppUpdateInstallState.InstallerHandoffPending,
            )
        }
    }

    private fun isValidInstallHandoff(handoff: InstallHandoff, file: File, nowMs: Long): Boolean {
        return handoff.fileName.isNotBlank() &&
            handoff.expectedVersion.isNotBlank() &&
            AppUpdateIntegrity.isSafeApkFileName(handoff.fileName) &&
            handoff.timestampMs > 0L &&
            nowMs - handoff.timestampMs in 0..INSTALL_HANDOFF_MAX_AGE_MS &&
            file.isFile
    }

    private fun reconcileInstallHandoff(): Boolean {
        val handoff = installHandoff ?: return false
        val file = pendingInstallApk ?: File(updatesDirectory(), handoff.fileName)
        if (!file.isFile) {
            clearPersistedHandoff()
            pendingInstallApk = null
            _uiState.update {
                it.copy(
                    isInstalling = false,
                    installState = AppUpdateInstallState.None,
                    errorMessage = "The staged update is no longer available",
                )
            }
            return true
        }
        val installedVersion = runCatching {
            appContext.packageManager.getPackageInfo(BuildConfig.APPLICATION_ID, 0).versionName.orEmpty()
        }.getOrNull()
        val installed = installedVersion != null && (
            AppVersionPolicy.installerHandoffCompleted(
                installedVersion = installedVersion,
                expectedVersion = handoff.expectedVersion,
                versionBeforeHandoff = BuildConfig.VERSION_NAME,
            )
            )
        clearPersistedHandoff()
        installHandoff = null
        if (installed) {
            pendingInstallApk = null
            file.delete()
            _uiState.update {
                it.copy(
                    isInstalling = false,
                    installPermissionRequired = false,
                    downloadProgress = null,
                    errorMessage = null,
                    installState = AppUpdateInstallState.Installed,
                )
            }
        } else {
            pendingInstallApk = file
            _uiState.update {
                it.copy(
                    isInstalling = false,
                    installPermissionRequired = false,
                    downloadProgress = null,
                    errorMessage = "The update was not installed",
                    installState = AppUpdateInstallState.InstallationNotCompleted,
                )
            }
        }
        return true
    }

    private fun clearPersistedHandoff() {
        handoffPreferences.edit {
            remove(KEY_HANDOFF_FILE_NAME)
            remove(KEY_HANDOFF_VERSION)
            remove(KEY_HANDOFF_SIZE)
            remove(KEY_HANDOFF_TIMESTAMP)
        }
    }

    private fun reportFailure(failure: Throwable, fallback: String) {
        _uiState.update {
            it.copy(
                isChecking = false,
                isDownloading = false,
                isInstalling = false,
                installPermissionRequired = false,
                downloadProgress = null,
                installState = AppUpdateInstallState.None,
                errorMessage = updateUserMessage(failure, fallback),
            )
        }
    }

    private fun cleanupStagedFiles() {
        val keep = pendingInstallApk?.canonicalFile
            ?: installHandoff?.let { File(updatesDirectory(), it.fileName).canonicalFile }
        val nowMs = clock.wallTimeMs()
        updatesDirectory().listFiles().orEmpty().forEach { file ->
            if (AppUpdateIntegrity.shouldDeleteStagedFile(
                    file = file,
                    keepPath = keep?.canonicalPath,
                    nowMs = nowMs,
                    maxAgeMs = INSTALL_HANDOFF_MAX_AGE_MS,
                )
            ) {
                file.delete()
            }
        }
    }

    private fun invalidateDownloadGeneration() {
        synchronized(updateDownloadLock) { updateDownloadGeneration++ }
    }

    private fun updatesDirectory(): File = File(appContext.filesDir, "updates")

    private data class InstallHandoff(
        val fileName: String,
        val expectedVersion: String,
        val expectedSizeBytes: Long?,
        val timestampMs: Long,
    )

    private companion object {
        const val AUTOMATIC_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1_000L
        const val AUTOMATIC_FAILURE_BACKOFF_MS = 30L * 60L * 1_000L
        const val STARTUP_UPDATE_CHECK_DELAY_MS = 4_500L
        const val STARTUP_CLEANUP_DELAY_MS = 8_000L
        const val MAX_CHECKSUM_TEXT_CHARS = 64 * 1024
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val INSTALL_HANDOFF_PREFERENCES = "update_install_handoff"
        const val KEY_HANDOFF_FILE_NAME = "file_name"
        const val KEY_HANDOFF_VERSION = "expected_version"
        const val KEY_HANDOFF_SIZE = "expected_size_bytes"
        const val KEY_HANDOFF_TIMESTAMP = "timestamp_ms"
        const val INSTALL_HANDOFF_MAX_AGE_MS = 24L * 60L * 60L * 1_000L
    }
}

internal fun updateUserMessage(failure: Throwable, fallback: String): String {
    if (failure is IOException || failure is JSONException || failure is SecurityException || failure is ActivityNotFoundException) return fallback
    return when (val message = failure.message) {
        "HTTP request URL is not allowed" -> "Update source is invalid"
        "Too many HTTPS redirects" -> "Too many update redirects"
        "Redirect has no location" -> "Update source redirect is invalid"
        "Update download is too large", "Update download exceeded its byte limit",
        "The staged update is no longer available", "Allow installing updates from this source first",
        "Update download failed", "Downloaded update is incomplete", "Update verification failed",
        "Unable to verify update", "Downloaded update targets another app", "Downloaded update version is invalid",
        "Downloaded update is not newer", "Downloaded update is not a valid app", "Downloaded update is invalid",
        "Unable to check for updates", "GitHub update check failed", "Update source is invalid",
        "Update asset name is invalid", "Too many update redirects", "Update source redirect is invalid",
        "Unable to open install permission settings", "Unable to persist update installer handoff",
        "Downloaded update is signed by an unknown certificate", "The update was not installed" -> message
        else -> fallback
    }
}

private object GitHubReleaseClient {
    suspend fun fetchNewerRelease(
        installedVersion: String,
        transport: BoundedHttpTransport,
    ): AppReleaseInfo? {
        val latest = runNetworkCatching { parseRelease(JSONObject(getText(LATEST_RELEASE_URL, transport))) }.getOrNull()
        if (latest != null && AppVersionPolicy.isNewer(latest.versionName, installedVersion)) {
            return latest
        }
        val releases = runNetworkCatching { JSONArray(getText(RELEASES_URL, transport)) }.getOrNull() ?: return null
        return buildList {
            for (index in 0 until releases.length()) {
                parseRelease(releases.optJSONObject(index))?.let(::add)
            }
        }
            .filter { AppVersionPolicy.isNewer(it.versionName, installedVersion) }
            .maxWithOrNull { left, right -> AppVersionPolicy.compare(left.versionName, right.versionName) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> runNetworkCatching(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    private fun parseRelease(json: JSONObject?): AppReleaseInfo? {
        if (json == null || json.optBoolean("draft") || json.optBoolean("prerelease")) return null
        val tag = json.optString("tag_name")
        val name = json.optString("name")
        val assets = json.optJSONArray("assets") ?: return null
        val apkAssets = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            .filter { it.optString("name").lowercase(Locale.ROOT).endsWith(".apk") }
            .filterNot { it.optString("name").lowercase(Locale.ROOT).contains("play") || it.optString("name").lowercase(Locale.ROOT).contains("debug") }
        val asset = if (apkAssets.size == 1) {
            apkAssets.single()
        } else {
            apkAssets
                .filter { it.optString("name").lowercase(Locale.ROOT).contains("github") }
                .singleOrNull()
        } ?: return null
        val assetName = asset.optString("name").takeIf(AppUpdateIntegrity::isSafeApkFileName) ?: return null
        val assetSize = asset.optLong("size", -1L).takeIf { it > 0L }
        if (assetSize != null && assetSize > AppUpdateIntegrity.MAX_APK_BYTES) return null
        val version = AppVersionPolicy.resolve(tag, name, assetName).takeIf { it.isNotBlank() } ?: return null
        val downloadUrl = asset.optString("browser_download_url")
            .takeIf { isReleaseAssetUrl(it, tag, assetName) }
            ?: return null
        val checksumAsset = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            .firstOrNull { item ->
                val itemName = item.optString("name").lowercase(Locale.ROOT)
                (itemName.endsWith(".sha256") || itemName.endsWith(".sha256sum")) && itemName.contains(assetName.lowercase(Locale.ROOT))
            }
            ?.takeIf { item ->
                val checksumName = item.optString("name")
                (checksumName == "$assetName.sha256" || checksumName == "$assetName.sha256sum") &&
                    isReleaseAssetUrl(item.optString("browser_download_url"), tag, checksumName)
            }
        val digest = asset.optString("digest").removePrefix("sha256:").takeIf { AppUpdateIntegrity.verifyDigestShape(it) }
        val pageUrl = json.optString("html_url").takeIf { isTrustedReleasePageUrl(it, tag) } ?: return null
        return AppReleaseInfo(
            versionName = version,
            tagName = tag,
            downloadUrl = downloadUrl,
            checksumUrl = checksumAsset?.optString("browser_download_url"),
            checksumSha256 = digest,
            assetSizeBytes = assetSize,
            notes = json.optString("body").take(MAX_RELEASE_METADATA_BYTES),
            publishedAt = json.optString("published_at"),
            assetFileName = assetName,
            releasePageUrl = pageUrl,
        )
    }

    private suspend fun getText(
        url: String,
        transport: BoundedHttpTransport,
        accept: String = "application/vnd.github+json",
        maxBytes: Int = MAX_RELEASE_METADATA_BYTES,
    ): String {
        val response = transport.get(
            rawUrl = url,
            headers = mapOf(
                "Accept" to accept,
                "User-Agent" to "Elovaire/${BuildConfig.VERSION_NAME}",
                "X-GitHub-Api-Version" to "2026-03-10",
            ),
            maxBytes = maxBytes,
            urlPolicy = ::isTrustedUpdateMetadataUrl,
        )
        if (response.statusCode !in 200..299) error("GitHub update check failed")
        return response.body.toString(Charsets.UTF_8)
    }

    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/droidbeauty/elovaire-music/releases/latest"
    private const val RELEASES_URL = "https://api.github.com/repos/droidbeauty/elovaire-music/releases?per_page=20"
    private const val MAX_RELEASE_METADATA_BYTES = 1 * 1024 * 1024
}

private suspend fun <T> withTrustedConnection(
    rawUrl: String,
    accept: String,
    urlPolicy: (URL) -> Boolean,
    block: suspend (HttpURLConnection, Long) -> T,
): T {
    TrafficStats.setThreadStatsTag(UPDATE_NETWORK_TAG)
    try {
        val deadlineNanos = System.nanoTime() + APK_DOWNLOAD_TOTAL_TIMEOUT_MS * NANOS_PER_MILLISECOND
        var current = rawUrl
        repeat(4) { attempt ->
            val url = URL(current)
            require(urlPolicy(url)) { "Update source is invalid" }
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = minOf(
                    UPDATE_CONNECT_TIMEOUT_MS,
                    remainingHttpTimeoutMs(deadlineNanos, System.nanoTime()),
                )
                readTimeout = minOf(
                    UPDATE_READ_TIMEOUT_MS,
                    remainingHttpTimeoutMs(deadlineNanos, System.nanoTime()),
                )
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "Elovaire/${elovaire.music.droidbeauty.app.BuildConfig.VERSION_NAME}")
                setRequestProperty("X-GitHub-Api-Version", "2026-03-10")
            }
            try {
                connection.connect()
                connection.readTimeout = minOf(
                    UPDATE_READ_TIMEOUT_MS,
                    remainingHttpTimeoutMs(deadlineNanos, System.nanoTime()),
                )
                if (connection.responseCode in 300..399) {
                    val location = connection.getHeaderField("Location") ?: error("Update source redirect is invalid")
                    current = URL(url, location).toString()
                    if (attempt == 3) error("Too many update redirects")
                } else {
                    return block(connection, deadlineNanos)
                }
            } finally {
                connection.disconnect()
            }
        }
        error("Too many update redirects")
    } finally {
        TrafficStats.clearThreadStatsTag()
    }
}

internal fun isTrustedUpdateMetadataUrl(url: URL): Boolean {
    if (!isStrictGitHubUrl(url)) return false
    val path = decodedPath(url)
    return url.host.equals("api.github.com", ignoreCase = true) &&
        (path == RELEASE_LATEST_PATH || path == RELEASES_LIST_PATH)
}

internal fun isReleaseAssetUrl(raw: String, tag: String, fileName: String): Boolean = runCatching {
    isTrustedReleaseAssetUrl(URL(raw), tag, fileName)
}.getOrDefault(false)

internal fun isTrustedReleaseAssetUrl(url: URL, tag: String, fileName: String): Boolean {
    if (!isStrictGitHubUrl(url) || !isSafeReleasePathSegment(tag) || !isSafeReleasePathSegment(fileName)) return false
    val expectedPath = "$RELEASE_ASSET_PREFIX/$tag/$fileName"
    return if (url.host.equals("github.com", ignoreCase = true)) {
        decodedPath(url) == expectedPath
    } else {
        url.host.lowercase(Locale.ROOT) in RELEASE_ASSET_CDN_HOSTS &&
            decodedPath(url)?.let(::hasSafePathSegments) == true
    }
}

internal fun isTrustedReleasePageUrl(raw: String, expectedTag: String): Boolean = runCatching {
    val url = URL(raw)
    isStrictGitHubUrl(url) &&
        url.host.equals("github.com", ignoreCase = true) &&
        isSafeReleasePathSegment(expectedTag) &&
        decodedPath(url) == "$RELEASE_PAGE_PREFIX/$expectedTag"
}.getOrDefault(false)

private fun isStrictGitHubUrl(url: URL): Boolean = runCatching {
    val uri = java.net.URI(url.toExternalForm())
    url.protocol.equals("https", ignoreCase = true) &&
        uri.rawUserInfo == null && uri.rawFragment == null &&
        (url.port == -1 || url.port == 443) &&
        url.host.lowercase(Locale.ROOT) in TRUSTED_UPDATE_HOSTS &&
        url.toExternalForm().none { it.isISOControl() || it.isWhitespace() }
}.getOrDefault(false)

private fun decodedPath(url: URL): String? = runCatching { java.net.URI(url.toExternalForm()).path }.getOrNull()

private fun hasSafePathSegments(path: String): Boolean =
    path.startsWith("/") && path.split('/').none { it == "." || it == ".." || '\\' in it }

private fun isSafeReleasePathSegment(value: String): Boolean =
    value.matches(RELEASE_PATH_SEGMENT) && value != "." && value != ".."

private fun AppUpdateIntegrity.verifyDigestShape(value: String): Boolean = value.matches(Regex("(?i)[a-f0-9]{64}"))

private val TRUSTED_UPDATE_HOSTS = setOf(
    "api.github.com",
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
    "github-releases.githubusercontent.com",
)
private val RELEASE_ASSET_CDN_HOSTS = setOf(
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
    "github-releases.githubusercontent.com",
)
private const val RELEASE_LATEST_PATH = "/repos/droidbeauty/elovaire-music/releases/latest"
private const val RELEASES_LIST_PATH = "/repos/droidbeauty/elovaire-music/releases"
private const val RELEASE_ASSET_PREFIX = "/droidbeauty/elovaire-music/releases/download"
private const val RELEASE_PAGE_PREFIX = "/droidbeauty/elovaire-music/releases/tag"
private val RELEASE_PATH_SEGMENT = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,159}")

private const val UPDATE_NETWORK_TAG = 0x454C
private const val UPDATE_CONNECT_TIMEOUT_MS = 12_000
private const val UPDATE_READ_TIMEOUT_MS = 12_000
private const val APK_DOWNLOAD_TOTAL_TIMEOUT_MS = 10 * 60 * 1_000L
private const val NANOS_PER_MILLISECOND = 1_000_000L
