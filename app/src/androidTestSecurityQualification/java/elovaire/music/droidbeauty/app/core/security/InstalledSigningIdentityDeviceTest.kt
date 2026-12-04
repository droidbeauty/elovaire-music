package elovaire.music.droidbeauty.app.core.security

import android.content.pm.PackageManager
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstalledSigningIdentityDeviceTest {
    @Test fun unexpectedApplicationIdentityIsRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val mismatchedContext = object : ContextWrapper(context) {
            override fun getPackageName(): String = "elovaire.security.fixture.other"
        }
        assertEquals(SigningIdentityPolicy.Result.Unauthorized, InstalledSigningIdentity(mismatchedContext).evaluate())
    }

    @Suppress("DEPRECATION")
    @Test fun installedTestSignerIsAuthorizedOnlyByItsProvisionedPolicy() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(SigningIdentityPolicy.Result.Authorized, InstalledSigningIdentity(context).evaluate())
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = requireNotNull(info.signingInfo)
        val certificates = requireNotNull(signing.apkContentsSigners).map { it.toByteArray() }
        assertEquals(
            SigningIdentityPolicy.Result.Unauthorized,
            SigningIdentityPolicy.evaluateAgainst(
                certificates,
                verifiedLineage = false,
                trustedCertificate = "81c10f8f0c040d623fd62aaf35a1d9f9ab509901d1e9796766168201623b669a",
            ),
        )
    }
}
