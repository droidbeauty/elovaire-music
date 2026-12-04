package elovaire.music.droidbeauty.app.data.library.network

import com.hierynomus.sshj.sftp.RemoteResourceSelector
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.io.StringWriter
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.CharBuffer
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.atomic.AtomicBoolean
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.userauth.password.PasswordUtils
import net.schmizz.sshj.userauth.UserAuthException
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import org.bouncycastle.asn1.DEROctetString
import org.bouncycastle.asn1.edec.EdECObjectIdentifiers
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo
import org.bouncycastle.util.io.pem.PemReader
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter

/** Read-only SFTP; no size/mtime pair is treated as a strong media revision. */
internal class SftpNetworkFileSystem : NetworkFileSystem {
    override val supportsDirectoryListing: Boolean get() = true
    private val released = AtomicBoolean(false)

    override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials): NetworkProbeResult =
        networkOperationResult(attempt = {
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
                if (name.isBlank() || name == "." || name == ".." || name.length > 255) {
                    throw IOException("Invalid SFTP directory entry")
                }
                if (name.any { it == '/' || it == '\\' || it.isISOControl() }) {
                    throw IOException("Invalid SFTP directory entry")
                }
                val attrs = entry.attributes
                val type = if (attrs.has(FileAttributes.Flag.MODE)) attrs.type else FileMode.Type.UNKNOWN
                if (type == FileMode.Type.UNKNOWN) throw IOException("SFTP directory entry type is unavailable")
                if (type != FileMode.Type.DIRECTORY && type != FileMode.Type.REGULAR) return@mapNotNull null
                val relative = listOf(directory.trim('/'), name).filter(String::isNotEmpty).joinToString("/")
                val size = if (attrs.has(FileAttributes.Flag.SIZE)) attrs.size.takeIf { it >= 0L } else null
                // SFTP size and timestamp cannot establish that metadata is unchanged.
                NetworkDirectoryChild(NetworkFileEntry(relative, type == FileMode.Type.DIRECTORY, size),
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
        var sessionHandedOff = false
        return Closeable { if (!sessionHandedOff) session.close() }.use {
            val before = session.requireSafePath(root, absolute, directory = false)
            val file = session.sftp.open(absolute)
            var fileHandedOff = false
            Closeable { if (!fileHandedOff) file.close() }.use {
                val attrs = file.fetchAttributes()
                if (!attrs.has(FileAttributes.Flag.MODE) || attrs.type != FileMode.Type.REGULAR || !attrs.has(FileAttributes.Flag.SIZE)) {
                    throw IOException("SFTP file attributes are unavailable")
                }
                val after = session.requireSafePath(root, absolute, directory = false)
                if (!sameSftpObservation(before, attrs) || !sameSftpObservation(attrs, after)) {
                    throw IOException("SFTP file changed while opening")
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
                        if (count < 0) throw IOException("SFTP file ended before its advertised size")
                        if (count == 0) throw IOException("SFTP read made no progress")
                        offset += count
                        remaining -= count
                        return count
                    }
                    override fun close() = file.close()
                }
                val handle = NetworkReadHandle(input, available, closeHandle = session::close)
                fileHandedOff = true
                sessionHandedOff = true
                handle
            }
        }
    }

    override fun release() { released.set(true) }

    private fun connect(source: NetworkLibrarySource, credentials: NetworkCredentials): SftpSession {
        if (released.get()) throw IOException("SFTP source is released")
        val endpoint = SftpEndpoint.parse(source.server)
        if (source.sftpTrustEndpoint != endpoint.identity || source.sftpHostKeyFingerprint.isNullOrBlank()) {
            throw SftpHostKeyException("SFTP host key has not been approved")
        }
        val client = SftpHostTrust.connectVerified(endpoint, source.sftpHostKeyFingerprint)
        var handedOff = false
        return try {
            Closeable { if (!handedOff) client.close() }.use {
                authenticateSftp(client, credentials)
                val session = SftpSession(client, client.newSFTPClient())
                handedOff = true
                session
            }
        } catch (failure: UserAuthException) {
            throw sanitizedSftpAuthenticationFailure(failure)
        }
    }

    private fun authenticateSftp(client: SSHClient, credentials: NetworkCredentials) {
        val key = credentials.privateKey
        if (key.isNullOrBlank()) {
            client.authPassword(credentials.username, credentials.password)
        } else {
            val passphrase = credentials.privateKeyPassphrase?.toCharArray()
            try {
                val pemType = sftpPemType(key)
                val encryptedPkcs8 = pemType == "ENCRYPTED PRIVATE KEY"
                val usableKey = if (encryptedPkcs8) decryptSftpPkcs8(key, passphrase) else key
                val opensshEd25519 = if (pemType == "OPENSSH PRIVATE KEY") {
                    loadOpenSshEd25519(key, passphrase)
                } else null
                val provider = opensshEd25519 ?: client.loadKeys(usableKey, null,
                    if (encryptedPkcs8) null else passphrase?.let(PasswordUtils::createOneOff))
                client.authPublickey(credentials.username, provider)
            } finally {
                passphrase?.fill('\u0000')
            }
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
        fun requireSafePath(root: String, path: String, directory: Boolean): FileAttributes {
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
            return attrs
        }
        override fun close() { try { sftp.close() } finally { client.close() } }
    }

    private companion object { const val MAX_DIRECTORY_ENTRIES = 50_000 }
}

private fun loadOpenSshEd25519(key: String, passphrase: CharArray?): KeyProvider? {
    val pem = try { PemReader(StringReader(key)).use { it.readPemObject() } } catch (_: IOException) { null }
        ?: throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "Invalid SFTP key")
    val passwordBuffer = passphrase?.let { Charsets.UTF_8.encode(CharBuffer.wrap(it)) }
    val password = passwordBuffer?.let { buffer -> ByteArray(buffer.remaining()).also(buffer::get) }
    return try {
        if (!isOpenSshEd25519(pem.content)) return null
        val parsed = OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(pem.content, password)
        if (parsed !is Ed25519PrivateKeyParameters) throw IOException("Invalid OpenSSH key type")
        val privateInfo = PrivateKeyInfo(AlgorithmIdentifier(EdECObjectIdentifiers.id_Ed25519), DEROctetString(parsed.encoded))
        val publicInfo = SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(parsed.generatePublicKey())
        val factory = KeyFactory.getInstance("Ed25519", sftpEd25519Provider)
        val decodedPublicKey = factory.generatePublic(X509EncodedKeySpec(publicInfo.encoded))
        val publicKey = SftpEd25519PublicKey(decodedPublicKey)
        val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(privateInfo.encoded))
        object : KeyProvider {
            override fun getType(): KeyType = KeyType.ED25519
            override fun getPublic() = publicKey
            override fun getPrivate() = privateKey
        }
    } catch (_: Exception) {
        throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "Unable to read SFTP key")
    } finally {
        pem.content.fill(0)
        password?.fill(0)
        passwordBuffer?.let { buffer -> if (buffer.hasArray()) buffer.array().fill(0) }
    }
}

private fun isOpenSshEd25519(encoded: ByteArray): Boolean = DataInputStream(ByteArrayInputStream(encoded)).use { input ->
    val magic = "openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII)
    val actual = ByteArray(magic.size)
    input.readFully(actual)
    if (!actual.contentEquals(magic)) throw IOException("Invalid OpenSSH key")
    fun DataInputStream.field(): ByteArray {
        val length = readInt()
        if (length < 0 || length > available()) throw IOException("Invalid OpenSSH key")
        return ByteArray(length).also(::readFully)
    }
    input.field() // cipher
    input.field() // key derivation
    input.field() // key derivation parameters
    if (input.readInt() != 1) throw IOException("Invalid OpenSSH key count")
    val publicPart = input.field()
    DataInputStream(ByteArrayInputStream(publicPart)).use { publicKey ->
        publicKey.field().contentEquals("ssh-ed25519".toByteArray(Charsets.US_ASCII))
    }
}

private fun decryptSftpPkcs8(key: String, passphrase: CharArray?): String {
    if (passphrase == null) throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "SFTP key passphrase is required")
    val encoded = try {
        PEMParser(StringReader(key)).use { parser ->
            val encrypted = parser.readObject() as? PKCS8EncryptedPrivateKeyInfo
                ?: throw IOException("Invalid encrypted SFTP key")
            if (parser.readObject() != null) throw IOException("Invalid encrypted SFTP key")
            val decryptor = JceOpenSSLPKCS8DecryptorProviderBuilder()
                .setProvider(sftpEd25519Provider).build(passphrase)
            encrypted.decryptPrivateKeyInfo(decryptor).encoded
        }
    } catch (_: Exception) {
        throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "Unable to decrypt SFTP key")
    }
    return try {
        sftpPrivateKeyPem(encoded)
    } finally {
        encoded.fill(0)
    }
}

private val SFTP_PEM_HEADER = Regex("^-----BEGIN ([A-Z0-9 ]+)-----")

internal fun sftpPemType(key: String): String? = SFTP_PEM_HEADER.find(key.trimStart())?.groupValues?.get(1)

internal fun sftpPrivateKeyPem(encoded: ByteArray): String = StringWriter().also { output ->
    PemWriter(output).use { it.writeObject(PemObject("PRIVATE KEY", encoded)) }
}.toString()

private fun sameSftpObservation(first: FileAttributes, second: FileAttributes): Boolean =
    first.has(FileAttributes.Flag.MODE) && second.has(FileAttributes.Flag.MODE) && first.type == second.type &&
        first.has(FileAttributes.Flag.SIZE) && second.has(FileAttributes.Flag.SIZE) && first.size == second.size &&
        (!first.has(FileAttributes.Flag.ACMODTIME) || !second.has(FileAttributes.Flag.ACMODTIME) || first.mtime == second.mtime)

private fun sanitizedSftpAuthenticationFailure(failure: UserAuthException): NetworkRemoteIoException =
    NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "SFTP authentication failed").apply {
        stackTrace = failure.stackTrace
    }
