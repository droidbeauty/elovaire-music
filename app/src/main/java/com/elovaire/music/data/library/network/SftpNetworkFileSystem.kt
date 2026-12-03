package elovaire.music.droidbeauty.app.data.library.network

import com.hierynomus.sshj.sftp.RemoteResourceSelector
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.SFTPClient

/** Read-only SFTP; no size/mtime pair is treated as a strong media revision. */
internal class SftpNetworkFileSystem : NetworkFileSystem {
    override val supportsDirectoryListing: Boolean get() = true
    private val released = AtomicBoolean(false)

    override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials): NetworkProbeResult =
        networkProbeResult(attempt = {
            connect(source, credentials).use { session ->
                val root = validatedRoot(source)
                session.requireSafePath(root, root, directory = true)
            }
            NetworkProbeResult(NetworkAvailability.Available)
        }, onFailure = { NetworkProbeResult(it.remoteIoFailureKind().toNetworkAvailability(), it::class.simpleName) })

    override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, directory: String): List<NetworkDirectoryChild> {
        val root = validatedRoot(source)
        val path = checkedPath(root, directory)
        return connect(source, credentials).use { session ->
            session.requireSafePath(root, path, directory = true)
            var count = 0
            var truncated = false
            val entries = session.sftp.ls(path, RemoteResourceSelector {
                if (++count > MAX_DIRECTORY_ENTRIES) {
                    truncated = true
                    RemoteResourceSelector.Result.BREAK
                } else RemoteResourceSelector.Result.ACCEPT
            })
            if (truncated) throw IOException("SFTP directory exceeds the safe listing limit")
            entries.mapNotNull { entry ->
                val name = entry.name
                if (name.isBlank() || name == "." || name == ".." || name.length > 255 ||
                    name.any { it == '/' || it == '\\' || it.isISOControl() }
                ) throw IOException("Invalid SFTP directory entry")
                val attrs = entry.attributes
                val type = if (attrs.has(FileAttributes.Flag.MODE)) attrs.type else FileMode.Type.UNKNOWN
                if (type != FileMode.Type.DIRECTORY && type != FileMode.Type.REGULAR) return@mapNotNull null
                val relative = listOf(directory.trim('/'), name).filter(String::isNotEmpty).joinToString("/")
                val size = if (attrs.has(FileAttributes.Flag.SIZE)) attrs.size.takeIf { it >= 0L } else null
                val modified = if (attrs.has(FileAttributes.Flag.ACMODTIME)) attrs.mtime.takeIf { it in 0..Long.MAX_VALUE / 1000 }?.times(1000) else null
                NetworkDirectoryChild(NetworkFileEntry(relative, type == FileMode.Type.DIRECTORY, size, modified),
                    canDescend = type == FileMode.Type.DIRECTORY)
            }
        }
    }

    override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, maxEntries: Int, maxDepth: Int): NetworkListingResult {
        require(maxEntries > 0 && maxDepth >= 0)
        val root = NetworkPathPolicy.validateRelativePath(source.shareOrPath) ?: throw IOException("Invalid SFTP root")
        val queue = ArrayDeque<Pair<String, Int>>()
        val entries = ArrayList<NetworkFileEntry>()
        queue.add(root to 0)
        while (queue.isNotEmpty()) {
            val (path, depth) = queue.removeFirst()
            for (child in listDirectoryBlocking(source, credentials, path)) {
                if (entries.size >= maxEntries) return NetworkListingResult.Incomplete(entries, "entry-budget")
                entries += child.entry
                if (child.canDescend) {
                    if (depth >= maxDepth) return NetworkListingResult.Incomplete(entries, "depth-budget")
                    queue.add(child.entry.path to depth + 1)
                }
            }
        }
        return NetworkListingResult.Complete(entries)
    }

    override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, path: String, position: Long, length: Long): NetworkReadHandle {
        require(position >= 0 && (length == -1L || length >= 0L))
        if (length == 0L) return NetworkReadHandle.empty()
        val root = validatedRoot(source)
        val absolute = checkedPath(root, path)
        val session = connect(source, credentials)
        try {
            session.requireSafePath(root, absolute, directory = false)
            val file = session.sftp.open(absolute)
            try {
                val attrs = file.fetchAttributes()
                if (!attrs.has(FileAttributes.Flag.MODE) || attrs.type != FileMode.Type.REGULAR || !attrs.has(FileAttributes.Flag.SIZE)) {
                    throw IOException("SFTP file attributes are unavailable")
                }
                val size = attrs.size
                if (size < 0L || position > size) throw NetworkRangeException("SFTP position is outside the file")
                val available = minOf(size - position, if (length < 0L) Long.MAX_VALUE else length)
                val input = object : InputStream() {
                    var offset = position
                    var remaining = available
                    override fun read(): Int {
                        val byte = ByteArray(1)
                        return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 0xff
                    }
                    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                        if (len == 0) return 0
                        if (remaining == 0L) return -1
                        val count = file.read(offset, buffer, off, minOf(len.toLong(), remaining).toInt())
                        if (count < 0) return -1
                        if (count == 0) throw IOException("SFTP read made no progress")
                        offset += count
                        remaining -= count
                        return count
                    }
                    override fun close() = file.close()
                }
                return NetworkReadHandle(input, available, closeHandle = session::close)
            } catch (failure: Throwable) {
                try { file.close() } catch (closeFailure: IOException) { failure.addSuppressed(closeFailure) }
                throw failure
            }
        } catch (failure: Throwable) {
            try { session.close() } catch (closeFailure: IOException) { failure.addSuppressed(closeFailure) }
            throw failure
        }
    }

    override fun release() { released.set(true) }

    private fun connect(source: NetworkLibrarySource, credentials: NetworkCredentials): SftpSession {
        if (released.get()) throw IOException("SFTP source is released")
        val endpoint = SftpEndpoint.parse(source.server)
        if (source.sftpTrustEndpoint != endpoint.identity || source.sftpHostKeyFingerprint.isNullOrBlank()) {
            throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "SFTP host key has not been approved")
        }
        val client = SftpHostTrust.connectVerified(endpoint, source.sftpHostKeyFingerprint)
        try {
            client.authPassword(credentials.username, credentials.password)
            return SftpSession(client, client.newSFTPClient())
        } catch (failure: Throwable) {
            try { client.close() } catch (closeFailure: IOException) { failure.addSuppressed(closeFailure) }
            throw failure
        }
    }

    private fun validatedRoot(source: NetworkLibrarySource): String = "/" +
        (NetworkPathPolicy.validateRelativePath(source.shareOrPath) ?: throw IOException("Invalid SFTP root"))

    private fun checkedPath(root: String, relative: String): String {
        val path = "/" + (NetworkPathPolicy.validateRelativePath(relative) ?: throw IOException("Invalid SFTP path"))
        if (root != "/" && path != root && !path.startsWith("$root/")) throw IOException("SFTP path is outside the configured root")
        return path
    }

    private class SftpSession(val client: SSHClient, val sftp: SFTPClient) : java.io.Closeable {
        fun requireSafePath(root: String, path: String, directory: Boolean) {
            var current = ""
            for (part in path.split('/').filter(String::isNotEmpty)) {
                current += "/$part"
                val attrs = sftp.lstat(current)
                if (!attrs.has(FileAttributes.Flag.MODE) || attrs.type == FileMode.Type.SYMLINK || attrs.type == FileMode.Type.UNKNOWN) {
                    throw IOException("SFTP symbolic links and unknown file types are not supported")
                }
            }
            val canonical = sftp.canonicalize(path)
            if (canonical != path || (root != "/" && canonical != root && !canonical.startsWith("$root/"))) {
                throw IOException("SFTP path is outside the configured root")
            }
            val attrs = sftp.lstat(path)
            if (!attrs.has(FileAttributes.Flag.MODE) || attrs.type != if (directory) FileMode.Type.DIRECTORY else FileMode.Type.REGULAR) {
                throw IOException("Unexpected SFTP file type")
            }
        }
        override fun close() { try { sftp.close() } finally { client.close() } }
    }

    private companion object { const val MAX_DIRECTORY_ENTRIES = 50_000 }
}
