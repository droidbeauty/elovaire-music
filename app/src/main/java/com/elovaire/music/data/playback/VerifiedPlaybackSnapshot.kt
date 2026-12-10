package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.library.network.NetworkReadHandle
import elovaire.music.droidbeauty.app.data.library.network.NetworkRemoteIoException
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaFileStore
import elovaire.music.droidbeauty.app.data.library.network.OfflineStoredFile
import elovaire.music.droidbeauty.app.data.library.network.RemoteIoFailureKind
import java.io.IOException
import java.io.InterruptedIOException
import java.io.FilterInputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** Builds an original-byte snapshot only after two independent complete reads agree. */
internal class VerifiedPlaybackSnapshotBuilder(
    private val files: OfflineMediaFileStore,
    private val checkCurrent: () -> Unit,
    private val openFull: () -> NetworkReadHandle,
    private val onNetworkBytes: (Int) -> Unit = {},
    private val elapsedTimeMs: () -> Long = android.os.SystemClock::elapsedRealtime,
) {
    /** Takes ownership of [initial], including on failure. Call on the loader thread. */
    fun build(initial: NetworkReadHandle, maximumBytes: Long): OfflineStoredFile {
        var stage: String? = null
        var completed: OfflineStoredFile? = null
        var handedOff = false
        val startedAt = elapsedTimeMs()
        fun checkBuild() {
            check()
            if (elapsedTimeMs() - startedAt >= MAX_VERIFICATION_MS) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Remote snapshot verification timed out")
            }
        }
        try {
            val total = initial.length?.takeIf { it > 0L && it <= maximumBytes }
                ?: throw IOException("Remote snapshot length is unavailable or exceeds its budget")
            checkBuild()
            stage = files.createStage()
            val firstDigest = MessageDigest.getInstance("SHA-256")
            initial.use { handle ->
                files.append(stage, 0L, total, DigestInputStream(counted(handle.input), firstDigest), ::checkBuild)
            }
            checkBuild()
            val expected = firstDigest.digest()
            val secondDigest = MessageDigest.getInstance("SHA-256")
            openFull().use { verification ->
                if (verification.length != total) throw changed()
                val buffer = ByteArray(64 * 1024)
                var remaining = total
                while (remaining > 0L) {
                    checkBuild()
                    val wanted = minOf(remaining, buffer.size.toLong()).toInt()
                    val count = verification.input.read(buffer, 0, wanted)
                    if (count <= 0 || count > wanted) throw changed()
                    onNetworkBytes(count)
                    secondDigest.update(buffer, 0, count)
                    remaining -= count
                }
            }
            if (!MessageDigest.isEqual(expected, secondDigest.digest())) throw changed()
            checkBuild()
            completed = files.commit(stage, total, ::checkBuild)
            stage = null
            if (!MessageDigest.isEqual(expected, completed.sha256)) throw IOException("Remote snapshot failed local verification")
            checkBuild()
            handedOff = true
            return completed
        } finally {
            // The first handle may already have been closed after copying; its close is idempotent.
            initial.close()
            if (!handedOff) {
                stage?.let { name ->
                    files.discardStage(name)
                    val publishedName = files.mediaNameForStage(name)
                    files.deleteLease(publishedName)?.use { files.discardMedia(publishedName) }
                }
                completed?.let { stored ->
                    files.deleteLease(stored.name)?.use { files.discardMedia(stored.name) }
                }
            }
        }
    }

    private fun check() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Remote snapshot interrupted")
        checkCurrent()
    }

    private fun changed() = NetworkRemoteIoException(RemoteIoFailureKind.Protocol, "Remote media changed during verification")

    private fun counted(input: InputStream): InputStream = object : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) onNetworkBytes(1) }
        override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
            input.read(bytes, offset, length).also { if (it > 0) onNetworkBytes(it) }
    }

    private companion object {
        const val MAX_VERIFICATION_MS = 60_000L
    }
}
