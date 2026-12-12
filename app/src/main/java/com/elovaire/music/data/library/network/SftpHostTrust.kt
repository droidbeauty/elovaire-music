package elovaire.music.droidbeauty.app.data.library.network

import java.io.Closeable
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Provider
import java.security.Security
import java.util.Base64
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import net.schmizz.sshj.DefaultSecurityProviderConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.SecurityUtils
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import org.bouncycastle.asn1.edec.EdECObjectIdentifiers
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo

internal data class SftpEndpoint(val host: String, val port: Int) {
    val identity: String get() = "${host.length}:$host:$port"
    companion object {
        fun parse(server: String): SftpEndpoint {
            val uri = try { URI("sftp://${server.trim()}") } catch (_: IllegalArgumentException) {
                throw IOException("Invalid SFTP server")
            } catch (_: java.net.URISyntaxException) {
                throw IOException("Invalid SFTP server")
            }
            val host = uri.host?.takeIf { it.isNotBlank() } ?: throw IOException("Invalid SFTP server")
            if (uri.rawUserInfo != null || !uri.rawPath.isNullOrEmpty() || uri.rawQuery != null || uri.rawFragment != null) {
                throw IOException("Invalid SFTP server")
            }
            if (uri.port == 0 || uri.port > 65535) throw IOException("Invalid SFTP server")
            return SftpEndpoint(host.lowercase(Locale.ROOT), if (uri.port < 0) 22 else uri.port)
        }
    }
}

/** A captured key is untrusted until the user explicitly approves its displayed fingerprint. */
internal object SftpHostTrust {
    private val sshProvider by lazy {
        // SSHJ also needs RSAPrivateCrtKey to derive a public key from PKCS#8.
        // Older Android RSA factories can return only RSAPrivateKey.
        // Append a provider without changing the existing order and delegate all
        // unrelated algorithms to the existing system providers.
        val provider = object : Provider("ElovaireSftp", 1.0, "Elovaire SSH provider") {
            override fun getService(type: String, algorithm: String): Provider.Service? {
                val keyFactory = type.equals("KeyFactory", true) &&
                    (algorithm.equals("Ed25519", true) || algorithm.equals("RSA", true))
                val xKey = algorithm.equals("X25519", true) &&
                    (type.equals("KeyFactory", true) || type.equals("KeyPairGenerator", true) ||
                        type.equals("KeyAgreement", true))
                if (keyFactory || xKey) return sftpEd25519Provider.getService(type, algorithm)
                return Security.getProviders().asSequence()
                    .filter { it !== this }.mapNotNull { it.getService(type, algorithm) }.firstOrNull()
            }
        }
        check(Security.addProvider(provider) > 0) { "SFTP security provider could not be registered" }
        SecurityUtils.setSecurityProvider(provider.name)
    }

    fun isValidFingerprint(value: String): Boolean = decodeFingerprint(value) != null

    fun inspect(endpoint: SftpEndpoint): String {
        val observed = AtomicReference<String?>()
        val client = newClient()
        client.addHostKeyVerifier(object : HostKeyVerifier {
            override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                if (hostname.equals(endpoint.host, ignoreCase = true) && port == endpoint.port) observed.set(fingerprint(key))
                return false
            }
            override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
        })
        try {
            try {
                client.connect(endpoint.host, endpoint.port)
            } catch (failure: IOException) {
                return observed.get() ?: throw IOException("Unable to inspect SFTP host key", failure)
            }
            throw IOException("SFTP host key inspection unexpectedly accepted a key")
        } finally {
            client.close()
        }
    }

    fun connectVerified(endpoint: SftpEndpoint, approvedFingerprint: String): SSHClient {
        val expected = decodeFingerprint(approvedFingerprint) ?: throw IOException("Invalid SFTP host fingerprint")
        val client = newClient()
        val rejected = AtomicBoolean(false)
        client.addHostKeyVerifier(object : HostKeyVerifier {
            override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                val accepted = hostname.equals(endpoint.host, ignoreCase = true) && port == endpoint.port &&
                    MessageDigest.isEqual(expected, keyDigest(key))
                if (!accepted) rejected.set(true)
                return accepted
            }
            override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
        })
        var handedOff = false
        return try {
            Closeable { if (!handedOff) client.close() }.use {
                client.connect(endpoint.host, endpoint.port)
                handedOff = true
                client
            }
        } catch (failure: IOException) {
            if (rejected.get()) throw SftpHostKeyException("SFTP host key does not match the approved fingerprint")
            throw failure
        }
    }

    private fun newClient(): SSHClient {
        sshProvider
        val config = DefaultSecurityProviderConfig().apply {
            keyAlgorithms = keyAlgorithms.map { if (it.name == "ssh-ed25519") SftpEd25519Algorithm else it }
        }
        return SSHClient(config).apply {
            connectTimeout = 15_000
            timeout = 30_000
        }
    }

    internal fun fingerprint(key: PublicKey): String = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(keyDigest(key))

    private fun keyDigest(key: PublicKey): ByteArray {
        val info = runCatching { SubjectPublicKeyInfo.getInstance(key.encoded) }.getOrNull()
        val blob = if (info != null && info.algorithm?.algorithm == EdECObjectIdentifiers.id_Ed25519) {
            val raw = info.publicKeyData.bytes
            require(raw.size == 32) { "Invalid Ed25519 host key" }
            Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(raw).compactData
        } else Buffer.PlainBuffer().putPublicKey(key).compactData
        return MessageDigest.getInstance("SHA-256").digest(blob)
    }

    private fun decodeFingerprint(value: String): ByteArray? {
        if (!value.startsWith("SHA256:") || value.length != 50) return null
        val raw = value.removePrefix("SHA256:")
        return try {
            Base64.getDecoder().decode(raw).takeIf { it.size == 32 && Base64.getEncoder().withoutPadding().encodeToString(it) == raw }
        } catch (_: IllegalArgumentException) { null }
    }
}

internal class SftpHostKeyException(message: String) : NetworkRemoteIoException(RemoteIoFailureKind.Authentication, message)
