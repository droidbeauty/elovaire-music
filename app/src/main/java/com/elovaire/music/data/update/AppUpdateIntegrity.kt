package elovaire.music.droidbeauty.app.data.update

import java.io.File
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

internal object AppUpdateIntegrity {
    const val MAX_APK_BYTES = 512L * 1024L * 1024L

    fun createTemporaryDownloadFile(directory: File): File {
        require(directory.isDirectory || directory.mkdirs()) { "Update directory is unavailable" }
        return File.createTempFile("update-", ".part", directory)
    }

    fun commitVerifiedDownload(part: File, target: File) {
        require(part.isFile && target.parentFile?.canonicalFile == part.parentFile?.canonicalFile) {
            "Update staging file is invalid"
        }
        Files.move(
            part.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    fun matchesStagedSize(file: File, expectedSize: Long?): Boolean {
        if (!file.isFile) return false
        val bytes = file.length()
        return bytes in 1..MAX_APK_BYTES && (expectedSize == null || expectedSize == bytes)
    }

    fun shouldDeleteStagedFile(
        file: File,
        keepPath: String?,
        nowMs: Long,
        maxAgeMs: Long,
    ): Boolean {
        val canonicalPath = runCatching { file.canonicalPath }.getOrNull() ?: return false
        if (canonicalPath == keepPath || file.extension.lowercase(Locale.ROOT) !in STAGED_FILE_EXTENSIONS) {
            return false
        }
        val modifiedAtMs = file.lastModified()
        return modifiedAtMs > 0L && nowMs >= modifiedAtMs && nowMs - modifiedAtMs >= maxAgeMs
    }

    fun isSafeApkFileName(fileName: String): Boolean {
        return fileName.isNotBlank() &&
            fileName.length <= MAX_FILE_NAME_LENGTH &&
            fileName == fileName.trim() &&
            fileName.endsWith(".apk", ignoreCase = true) &&
            File(fileName).name == fileName &&
            '/' !in fileName &&
            '\\' !in fileName &&
            '\u0000' !in fileName
    }

    fun downloadLimit(
        contentLengthBytes: Long?,
        assetSizeBytes: Long?,
    ): Long {
        val declared = listOfNotNull(contentLengthBytes, assetSizeBytes)
        require(declared.all { it in 1L..MAX_APK_BYTES }) { "Update download is too large" }
        return declared.minOrNull() ?: MAX_APK_BYTES
    }

    fun checkedDownloadedByteCount(
        copiedBytes: Long,
        readBytes: Int,
        limitBytes: Long,
    ): Long {
        require(copiedBytes >= 0L && readBytes >= 0 && limitBytes > 0L)
        val next = copiedBytes + readBytes
        require(next >= copiedBytes && next <= limitBytes) { "Update download exceeded its byte limit" }
        return next
    }

    fun expectedSha256(checksumText: String, apkFileName: String): String? {
        val normalizedName = apkFileName.trim()
        var named: String? = null
        var bare: String? = null
        var count = 0
        for (raw in checksumText.lineSequence()) {
            val line = raw.trim()
            if (line.length < 64 || (line.length > 64 && !line[64].isWhitespace())) continue
            if ((0 until 64).any { line[it] !in '0'..'9' && line[it] !in 'a'..'f' && line[it] !in 'A'..'F' }) continue
            val digest = line.substring(0, 64)
            count++
            val name = line.substring(64).trimStart().removePrefix("*")
            if (name.isEmpty()) {
                bare = digest.lowercase(Locale.ROOT)
            } else if (name.substringAfterLast('/') == normalizedName) {
                if (named != null && !named.equals(digest, ignoreCase = true)) return null
                named = digest.lowercase(Locale.ROOT)
            }
        }
        return named ?: bare.takeIf { count == 1 }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    fun verifySha256(file: File, expectedSha256: String): Boolean {
        val normalized = expectedSha256.trim().lowercase(Locale.ROOT)
        return SHA_256_REGEX.matches(normalized) && sha256(file).equals(normalized, ignoreCase = true)
    }

    private val SHA_256_REGEX = Regex("""(?i)\b[a-f0-9]{64}\b""")
    private const val MAX_FILE_NAME_LENGTH = 255
    private val STAGED_FILE_EXTENSIONS = setOf("apk", "part")
}

internal fun isUpdateSignerTrusted(
    installedCurrentSigners: Set<String>,
    candidateCurrentSigners: Set<String>,
    candidateSigningHistory: Set<String>,
    installedHasMultipleSigners: Boolean,
    candidateHasMultipleSigners: Boolean,
): Boolean {
    if (installedCurrentSigners.isEmpty() || candidateCurrentSigners.isEmpty()) return false
    if (installedHasMultipleSigners || candidateHasMultipleSigners) {
        return installedHasMultipleSigners &&
            candidateHasMultipleSigners &&
            installedCurrentSigners == candidateCurrentSigners
    }
    if (installedCurrentSigners.size != 1 || candidateCurrentSigners.size != 1) return false
    return installedCurrentSigners.single() in candidateSigningHistory
}

internal fun remainingHttpTimeoutMs(deadlineNanos: Long, nowNanos: Long): Int {
    val remainingNanos = deadlineNanos - nowNanos
    if (remainingNanos <= 0L) throw SocketTimeoutException("Update download deadline expired")
    val nanosPerMillisecond = 1_000_000L
    val remainingMs = remainingNanos / nanosPerMillisecond +
        if (remainingNanos % nanosPerMillisecond == 0L) 0L else 1L
    return remainingMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(1)
}
