package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The handles deny other writers and renames until they are closed. */
internal interface SmbEditHandle : Closeable {
    fun input(): InputStream
    fun output(): OutputStream
    fun flush()
    fun rename(path: String)
    fun deleteOnClose()
}

internal interface SmbEditStore {
    /** Returns null for an existing name. */
    fun create(path: String): SmbEditHandle?
    /** Returns null only when the path does not exist. */
    fun open(path: String): SmbEditHandle?
}

/** Keeps a server-side original until the staged replacement has been installed. */
internal class SmbConditionalWriter(private val store: SmbEditStore) {
    fun replace(
        target: String,
        expected: File,
        replacement: File,
        operationId: String,
        recordTemporary: (String) -> Unit,
        resolveTemporary: () -> Unit,
        onCommitStarting: () -> Unit,
    ) {
        val paths = paths(target, operationId)
        requireFile(expected)
        requireFile(replacement)
        recordTemporary(paths.temporary)
        val staged = store.create(paths.temporary)
        if (staged == null) {
            resolveTemporary()
            throw IOException("SMB temporary file already exists")
        }
        staged.use {
            replacement.inputStream().use { input ->
                staged.output().use { output -> input.copyTo(output, BUFFER_SIZE) }
            }
            staged.flush()
            if (!matches(staged, fingerprint(replacement))) throw IOException("SMB staged file does not match replacement")
            val original = store.open(paths.target) ?: throw IOException("SMB original file is unavailable")
            original.use {
                if (!matches(original, fingerprint(expected))) throw IOException("SMB file changed during editing")
                onCommitStarting()
                original.rename(paths.backup)
                staged.rename(paths.target)
                original.deleteOnClose()
            }
        }
        resolveTemporary()
    }

    fun cleanup(
        target: String,
        temporary: String,
        operationId: String,
        expectedFiles: List<File>,
        onDeleteStarting: () -> Unit,
    ) {
        val normal = paths(target, operationId)
        val rollback = paths(target, "rollback-$operationId")
        val paths = when (temporary) {
            normal.temporary -> normal
            rollback.temporary -> rollback
            else -> throw IOException("Invalid SMB recovery temporary path")
        }
        if (expectedFiles.isEmpty()) throw IOException("SMB recovery verification is unavailable")
        expectedFiles.forEach(::requireFile)
        val expected = expectedFiles.map { lazy(LazyThreadSafetyMode.NONE) { fingerprint(it) } }
        store.open(paths.target).use { targetHandle ->
            store.open(paths.backup).use { backupHandle ->
                store.open(paths.temporary).use { temporaryHandle ->
                    var current = targetHandle
                    if (current == null) {
                        val backup = backupHandle ?: throw IOException("SMB original is missing")
                        val expectedOriginal = if (paths == rollback) expected.last().value else expected.first().value
                        if (!matches(backup, expectedOriginal)) throw IOException("SMB backup does not match recovery data")
                        onDeleteStarting()
                        backup.rename(paths.target)
                        current = backup
                    }
                    if (backupHandle != null && backupHandle !== current) {
                        val before = if (paths == rollback) expected.last().value else expected.first().value
                        val after = if (paths == rollback) expected.first().value else expected.last().value
                        if (temporaryHandle != null || !matches(current, after) || !matches(backupHandle, before)) {
                            throw IOException("SMB file changed after interrupted editing")
                        }
                    }
                    if (temporaryHandle != null && !matchesAny(temporaryHandle, expected)) {
                        throw IOException("SMB temporary file does not match recovery data")
                    }
                    if (backupHandle != null && backupHandle !== current) {
                        onDeleteStarting()
                        backupHandle.deleteOnClose()
                    }
                    if (temporaryHandle != null) {
                        onDeleteStarting()
                        temporaryHandle.deleteOnClose()
                    }
                }
            }
        }
    }

    private fun matchesAny(handle: SmbEditHandle, expected: List<Lazy<BoundedDigest>>): Boolean {
        val candidates = expected.map { it.value }
        val actual = handle.input().use { it.sha256UpTo(candidates.maxOf(BoundedDigest::size)) } ?: return false
        return candidates.any(actual::matches)
    }

    private fun matches(handle: SmbEditHandle, candidate: BoundedDigest): Boolean {
        val actual = handle.input().use { it.sha256UpTo(candidate.size) } ?: return false
        return candidate.matches(actual)
    }

    private fun fingerprint(file: File): BoundedDigest {
        val size = file.length()
        return file.inputStream().use { it.sha256UpTo(size) }?.takeIf { it.size == size && size > 0L }
            ?: throw IOException("SMB recovery file changed during verification")
    }

    private fun requireFile(file: File) {
        if (!file.isFile || file.length() <= 0L) throw IOException("SMB recovery file is unavailable")
    }

    private fun paths(target: String, id: String): Paths {
        val safeTarget = NetworkPathPolicy.validateRelativePath(target)?.takeIf(String::isNotBlank)
            ?: throw IOException("Invalid SMB media path")
        if (!OPERATION_ID.matches(id)) throw IOException("Invalid SMB operation identifier")
        val directory = safeTarget.substringBeforeLast('/', "")
        return Paths(safeTarget, NetworkPathPolicy.join(directory, ".elovaire-$id.tmp"),
            NetworkPathPolicy.join(directory, ".elovaire-$id.bak"))
    }

    private data class Paths(val target: String, val temporary: String, val backup: String)

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        val OPERATION_ID = Regex("[A-Za-z0-9_-]{1,80}")
    }
}
