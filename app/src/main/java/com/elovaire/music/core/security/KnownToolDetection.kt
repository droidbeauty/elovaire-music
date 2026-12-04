package elovaire.music.droidbeauty.app.core.security

import android.content.pm.PackageManager
import android.os.Build
import elovaire.music.droidbeauty.app.BuildConfig

/** Queries only explicitly reviewed package identities in the current Android profile. */
internal class KnownToolDetection(
    private val packageNames: List<String> = PACKAGE_NAMES,
    private val lookup: (String) -> Observation,
) {
    internal enum class Result { Detected, NotObserved, Inconclusive }
    internal enum class Observation { Installed, NotVisible, Unavailable }

    constructor(packageManager: PackageManager, packageNames: List<String> = PACKAGE_NAMES) : this(packageNames, { packageName ->
        try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                packageManager.getPackageInfo(packageName, 0)
            }
            if (info.packageName == packageName && info.applicationInfo != null) {
                Observation.Installed
            } else {
                Observation.Unavailable
            }
        } catch (_: PackageManager.NameNotFoundException) {
            Observation.NotVisible
        } catch (_: SecurityException) {
            Observation.Unavailable
        } catch (_: RuntimeException) {
            Observation.Unavailable
        }
    })

    fun evaluate(): Result {
        var inconclusive = false
        for (packageName in packageNames) {
            when (lookup(packageName)) {
                Observation.Installed -> return Result.Detected
                Observation.NotVisible -> Unit
                Observation.Unavailable -> inconclusive = true
            }
        }
        return if (inconclusive) Result.Inconclusive else Result.NotObserved
    }

    internal companion object {
        // Reviewed 2026-12-04: Ping Identity identifies this exact package as Lucky Patcher;
        // confidence is high for the package identity. No reliable signer fingerprint is pinned.
        // https://developer.pingidentity.com/reference/sdks/android/unified/api-reference-2-1-0/foundation/device/device-root/com.pingidentity.device.root.detector/-root-required-app-detector/index.html
        val PACKAGE_NAMES = listOf(BuildConfig.INTEGRITY_TOOL_PACKAGE)
    }
}
