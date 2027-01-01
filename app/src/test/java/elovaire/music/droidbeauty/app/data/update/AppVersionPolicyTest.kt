package elovaire.music.droidbeauty.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionPolicyTest {
    @Test
    fun intermediateVersionDoesNotConfirmTheRequestedUpdate() {
        assertFalse(AppVersionPolicy.installerHandoffCompleted("1.5", "2.0", "1.0"))
        assertFalse(AppVersionPolicy.isNewer("٣.0", "1.0"))
        assertTrue(AppVersionPolicy.isSame("1", "1.0.0"))
        for (invalid in listOf("", "v", "v.3", "V1..3", "1.2.", "1.2.3.4", "1.2-rc..4", "1.2+")) {
            assertFalse(AppVersionPolicy.isSame(invalid, invalid))
        }
    }

    @Test
    fun keepsPackageVersionAndSkipsBrokenCandidates() {
        assertEquals("2.0.0-rc.3", AppVersionPolicy.resolve("", "", "app-2.0.0-rc.3.APK"))
        assertEquals("2.0.0+build.5", AppVersionPolicy.resolve("v2.0.0+build.5", "", ""))
        for (invalid in listOf("1.2.3.4", "v2.0.0-rc..1", "3.2.1-", "4.5.6+")) {
            assertEquals("1.0", AppVersionPolicy.resolve(invalid, "Release 1.0", ""))
        }
    }

    @Test
    fun comparesNumericSegments() {
        assertTrue(AppVersionPolicy.isNewer("1.10.0", "1.9.9"))
        assertFalse(AppVersionPolicy.isNewer("1.2", "1.2.0"))
        assertEquals("2.4.1", AppVersionPolicy.resolve("release-2.4.1", "", "app.apk"))
    }

    @Test
    fun comparesPrereleaseIdentifiersWithoutOverflowOrNumericLoss() {
        assertTrue(AppVersionPolicy.isNewer("1.2.3", "1.2.3-rc1"))
        assertTrue(AppVersionPolicy.isNewer("1.2.3-beta", "1.2.3-alpha"))
        assertFalse(AppVersionPolicy.isNewer("1.2.3+build2", "1.2.3+build1"))
        assertTrue(AppVersionPolicy.isSame("v1.2", "1.2.0"))
        assertTrue(AppVersionPolicy.isNewer("999999999999999999999.0.0", "1.999.999"))
        assertFalse(AppVersionPolicy.isNewer("not-a-version", "1.0.0"))
        assertTrue(AppVersionPolicy.isNewer("1.0.0-01.3", "1.0.0-1.2"))
        assertTrue(AppVersionPolicy.isSame("1.0.0-01", "1.0.0-1"))
    }

    @Test
    fun resolveUsesTheReleaseTagBeforeNameOrAsset() {
        assertEquals("2.0.0", AppVersionPolicy.resolve("v2.0.0", "Release 1.9.0", "app-3.0.0.apk"))
    }

    @Test
    fun automaticChecksUseSuccessIntervalAndFailureBackoff() {
        assertFalse(shouldRunAutomaticUpdateCheck(100L, 200L, null, 0L, 1_000L, 500L))
        assertFalse(shouldRunAutomaticUpdateCheck(0L, 2_000L, 1_900L, 2_000L, 1_000L, 500L))
        assertTrue(shouldRunAutomaticUpdateCheck(0L, 2_000L, null, 2_000L, 1_000L, 500L))
    }

    @Test
    fun installerHandoffRequiresObservedInstalledVersionChangeOrExpectedVersion() {
        assertTrue(AppVersionPolicy.installerHandoffCompleted("2.0.0", "2.0.0", "1.0.0"))
        assertTrue(AppVersionPolicy.installerHandoffCompleted("2.1.0", "2.0.0", "1.0.0"))
        assertFalse(AppVersionPolicy.installerHandoffCompleted("1.0.0", "2.0.0", "1.0.0"))
    }
}
