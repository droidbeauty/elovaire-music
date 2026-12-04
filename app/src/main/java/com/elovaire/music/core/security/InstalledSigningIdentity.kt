package elovaire.music.droidbeauty.app.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import elovaire.music.droidbeauty.app.BuildConfig

/** Reads the current APK signers; unavailable platform data is never treated as approval. */
internal class InstalledSigningIdentity(private val context: Context) {
    fun evaluate(): SigningIdentityPolicy.Result = try {
        if (context.packageName != BuildConfig.APPLICATION_ID) {
            SigningIdentityPolicy.Result.Unauthorized
        } else {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            val signingInfo = packageInfo.signingInfo
            if (packageInfo.packageName != context.packageName || signingInfo == null) {
                SigningIdentityPolicy.Result.Inconclusive
            } else {
                val multipleSigners = signingInfo.hasMultipleSigners()
                val signatures = if (multipleSigners) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
                SigningIdentityPolicy.evaluate(
                    signatures?.map { it.toByteArray() },
                    verifiedLineage = !multipleSigners,
                )
            }
        }
    } catch (_: PackageManager.NameNotFoundException) {
        SigningIdentityPolicy.Result.Inconclusive
    } catch (_: SecurityException) {
        SigningIdentityPolicy.Result.Inconclusive
    } catch (_: RuntimeException) {
        SigningIdentityPolicy.Result.Inconclusive
    }
}
