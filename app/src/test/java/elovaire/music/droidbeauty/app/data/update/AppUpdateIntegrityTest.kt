package elovaire.music.droidbeauty.app.data.update

import java.nio.file.Files
import java.net.SocketTimeoutException
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class AppUpdateIntegrityTest {
    @Test
    fun interruptedInstallerHandoffsRequireACompleteStagedFile() {
        val file = Files.createTempFile("update-test", ".apk").toFile()
        try {
            assertFalse(AppUpdateIntegrity.matchesStagedSize(file, null))
            file.writeBytes(byteArrayOf(1, 2))
            assertTrue(AppUpdateIntegrity.matchesStagedSize(file, 2L))
            assertFalse(AppUpdateIntegrity.matchesStagedSize(file, 3L))
        } finally {
            file.delete()
        }
    }

    @Test
    fun similarlyNamedChecksumsDoNotHideTheActualReleaseAsset() {
        val names = listOf("other-app.apk.sha256", "app.apk.sha256sum")
        val prefix = "https://github.com/droidbeauty/elovaire-music/releases/download/v3.4.0/"
        assertEquals(names.last(), names.firstOrNull { isUpdateChecksumAsset("app.apk", it, "v3.4.0", prefix + it) })
    }

    @Test
    fun checksumNamesAreLiteralAndConflictsFailClosed() {
        val digest = "a".repeat(64)
        assertEquals(digest, AppUpdateIntegrity.expectedSha256("$digest *app#1.apk", "app#1.apk"))
        assertEquals(null, AppUpdateIntegrity.expectedSha256("$digest  #other.apk", "app.apk"))
        assertEquals(null, AppUpdateIntegrity.expectedSha256("$digest  app.apk\n${"b".repeat(64)}  app.apk", "app.apk"))
    }

    @Test
    fun parsesChecksumLinesForTheRequestedAsset() {
        val checksum = "a".repeat(64)
        assertEquals(checksum, AppUpdateIntegrity.expectedSha256("$checksum  elovaire.apk", "elovaire.apk"))
        assertEquals(null, AppUpdateIntegrity.expectedSha256("$checksum  other.apk", "elovaire.apk"))
        assertEquals(
            checksum,
            AppUpdateIntegrity.expectedSha256("${"b".repeat(64)}  other.apk\n$checksum  elovaire.apk", "elovaire.apk"),
        )
        assertEquals(null, AppUpdateIntegrity.expectedSha256("${"b".repeat(64)}\n$checksum", "elovaire.apk"))
    }

    @Test
    fun verifiesFileDigest() {
        val file = Files.createTempFile("elovaire-update", ".apk").toFile()
        try {
            file.writeText("update")
            val digest = AppUpdateIntegrity.sha256(file)
            assertTrue(AppUpdateIntegrity.verifySha256(file, digest))
            assertFalse(AppUpdateIntegrity.verifySha256(file, "b".repeat(64)))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsUnsafeStagingNames() {
        assertTrue(AppUpdateIntegrity.isSafeApkFileName("elovaire-github.apk"))
        assertFalse(AppUpdateIntegrity.isSafeApkFileName("../elovaire.apk"))
        assertFalse(AppUpdateIntegrity.isSafeApkFileName("nested/elovaire.apk"))
        assertFalse(AppUpdateIntegrity.isSafeApkFileName("elovaire.apk.part"))
    }

    @Test
    fun temporaryDownloadsAreUniqueAndOnlyExpiredUnreferencedFilesAreCleaned() {
        val directory = Files.createTempDirectory("elovaire-update-staging").toFile()
        try {
            val first = AppUpdateIntegrity.createTemporaryDownloadFile(directory)
            val second = AppUpdateIntegrity.createTemporaryDownloadFile(directory)
            assertTrue(first.isFile)
            assertTrue(second.isFile)
            assertFalse(first == second)

            val nowMs = System.currentTimeMillis()
            val maxAgeMs = 24L * 60L * 60L * 1_000L
            assertFalse(AppUpdateIntegrity.shouldDeleteStagedFile(first, null, nowMs, maxAgeMs))
            first.setLastModified(nowMs - maxAgeMs)
            assertFalse(AppUpdateIntegrity.shouldDeleteStagedFile(first, first.canonicalPath, nowMs, maxAgeMs))
            assertTrue(AppUpdateIntegrity.shouldDeleteStagedFile(first, null, nowMs, maxAgeMs))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun verifiedDownloadCommitUsesSameDirectoryRename() {
        val directory = Files.createTempDirectory("elovaire-update-commit").toFile()
        try {
            val part = AppUpdateIntegrity.createTemporaryDownloadFile(directory)
            val target = directory.resolve("elovaire.apk")
            part.writeText("verified update")
            target.writeText("old update")

            AppUpdateIntegrity.commitVerifiedDownload(part, target)

            assertFalse(part.exists())
            assertEquals("verified update", target.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun boundsDownloadsWithMissingOrDishonestLengths() {
        assertEquals(100L, AppUpdateIntegrity.downloadLimit(contentLengthBytes = null, assetSizeBytes = 100L))
        assertEquals(80L, AppUpdateIntegrity.downloadLimit(contentLengthBytes = 80L, assetSizeBytes = 100L))
        assertEquals(80L, AppUpdateIntegrity.checkedDownloadedByteCount(64L, 16, 80L))
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdateIntegrity.checkedDownloadedByteCount(80L, 1, 80L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdateIntegrity.downloadLimit(AppUpdateIntegrity.MAX_APK_BYTES + 1L, null)
        }
    }

    @Test
    fun remainingDownloadTimeoutNeverExceedsTheOverallDeadline() {
        assertEquals(12_000, minOf(12_000, remainingHttpTimeoutMs(60_000_000_000L, 0L)))
        assertEquals(1_501, remainingHttpTimeoutMs(1_500_000_001L, 0L))
        assertThrows(SocketTimeoutException::class.java) {
            remainingHttpTimeoutMs(1_000L, 1_000L)
        }
    }

    @Test
    fun updateUrlsAreScopedToRepositoryEndpointReleaseAndAsset() {
        val asset = "https://github.com/droidbeauty/elovaire-music/releases/download/v3.4.0/elovaire-github.apk"
        assertTrue(isTrustedUpdateMetadataUrl(URL("https://api.github.com/repos/droidbeauty/elovaire-music/releases/latest")))
        assertTrue(isTrustedUpdateMetadataUrl(URL("https://api.github.com/repos/droidbeauty/elovaire-music/releases?per_page=20")))
        assertFalse(isTrustedUpdateMetadataUrl(URL("https://api.github.com/repos/attacker/repository/releases/latest")))
        assertFalse(isTrustedUpdateMetadataUrl(URL("https://api.github.com/users/droidbeauty")))
        assertFalse(isTrustedUpdateMetadataUrl(URL("https://api.github.com:8443/repos/droidbeauty/elovaire-music/releases/latest")))
        assertFalse(isTrustedUpdateMetadataUrl(URL("https://user@api.github.com/repos/droidbeauty/elovaire-music/releases/latest")))

        assertTrue(isReleaseAssetUrl(asset, "v3.4.0", "elovaire-github.apk"))
        assertTrue(isReleaseAssetUrl("https://github.com/droidbeauty/elovaire-music/releases/download/v3.4.0/elovaire-github.apk.sha256", "v3.4.0", "elovaire-github.apk.sha256"))
        assertFalse(isReleaseAssetUrl(asset, "v3.3.0", "elovaire-github.apk"))
        assertFalse(isReleaseAssetUrl(asset, "v3.4.0", "other.apk"))
        assertFalse(isReleaseAssetUrl("https://github.com/attacker/elovaire-music/releases/download/v3.4.0/elovaire-github.apk", "v3.4.0", "elovaire-github.apk"))
        assertFalse(isReleaseAssetUrl("https://github.com/droidbeauty/elovaire-music/releases/download/v3.4.0/../other.apk", "v3.4.0", "elovaire-github.apk"))
        assertTrue(isTrustedReleasePageUrl("https://github.com/droidbeauty/elovaire-music/releases/tag/v3.4.0", "v3.4.0"))
        assertFalse(isTrustedReleasePageUrl("https://github.com/attacker/repository/releases/tag/v3.4.0", "v3.4.0"))
    }

    @Test
    fun updateSignerTrustAcceptsPlatformLineageAndRequiresExactMultiSignerSet() {
        assertTrue(
            isUpdateSignerTrusted(
                installedCurrentSigners = setOf("old"),
                candidateCurrentSigners = setOf("new"),
                candidateSigningHistory = setOf("old", "new"),
                installedHasMultipleSigners = false,
                candidateHasMultipleSigners = false,
            ),
        )
        assertFalse(
            isUpdateSignerTrusted(
                installedCurrentSigners = setOf("old"),
                candidateCurrentSigners = setOf("attacker"),
                candidateSigningHistory = setOf("attacker"),
                installedHasMultipleSigners = false,
                candidateHasMultipleSigners = false,
            ),
        )
        assertTrue(
            isUpdateSignerTrusted(
                installedCurrentSigners = setOf("a", "b"),
                candidateCurrentSigners = setOf("a", "b"),
                candidateSigningHistory = emptySet(),
                installedHasMultipleSigners = true,
                candidateHasMultipleSigners = true,
            ),
        )
        assertFalse(
            isUpdateSignerTrusted(
                installedCurrentSigners = setOf("a", "b"),
                candidateCurrentSigners = setOf("a"),
                candidateSigningHistory = setOf("a", "b"),
                installedHasMultipleSigners = true,
                candidateHasMultipleSigners = false,
            ),
        )
    }
}
