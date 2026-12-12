package elovaire.music.droidbeauty.app.data.library.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.mutation.MediaFileMutationRunner
import java.io.IOException
import java.io.ByteArrayInputStream
import java.io.StringWriter
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Security
import java.util.UUID
import javax.crypto.SecretKeyFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.openssl.PKCS8Generator
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter
import org.bouncycastle.jcajce.spec.ScryptKeySpec
import net.schmizz.sshj.DefaultSecurityProviderConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer

@RunWith(AndroidJUnit4::class)
class SftpHostTrustInstrumentedTest {
    @Test
    fun initializingSftpPreservesDefaultCryptoProviders() {
        fun defaults() = listOf(
            java.security.MessageDigest.getInstance("SHA-256").provider.name,
            java.security.KeyFactory.getInstance("RSA").provider.name,
            java.security.Signature.getInstance("SHA256withRSA").provider.name,
            javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").provider.name,
        )
        val before = defaults()
        val existing = Security.getProviders().map { it.name }
        assertThrows(IOException::class.java) { SftpHostTrust.inspect(SftpEndpoint.parse("127.0.0.1:9")) }
        assertEquals(before, defaults())
        assertEquals(existing, Security.getProviders().map { it.name }.filter { it in existing })
    }

    @Test
    fun sshjCanDeriveThePublicKeyFromAndroidRsaPkcs8() {
        assertThrows(IOException::class.java) { SftpHostTrust.inspect(SftpEndpoint.parse("127.0.0.1:9")) }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = sftpPrivateKeyPem(pair.private.encoded)
        SSHClient(DefaultSecurityProviderConfig()).use { client ->
            val loaded = client.loadKeys(pem, null, null)
            assertArrayEquals(pair.public.encoded, loaded.public.encoded)
        }
    }

    @Test
    fun privateKeyProviderSupportsScryptDerivation() {
        val password = "fixture-pass"
        val salt = ByteArray(16) { it.toByte() }
        val actual = SecretKeyFactory.getInstance("SCRYPT", sftpEd25519Provider)
            .generateSecret(ScryptKeySpec(password.toCharArray(), salt, 16, 1, 1, 128)).encoded
        assertArrayEquals(SCrypt.generate(password.toByteArray(), salt, 16, 1, 1, 16), actual)
    }

    @Test
    fun ed25519SignatureRejectsChangedMessages() {
        val providers = Security.getProviders().toList()
        val pair = KeyPairGenerator.getInstance("Ed25519", sftpEd25519Provider).generateKeyPair()
        val algorithm = SftpEd25519Algorithm.create()
        val signer = algorithm.newSignature()
        signer.initSign(pair.private)
        signer.update("original".toByteArray())
        val signature = Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(signer.sign()).compactData
        val verifier = algorithm.newSignature()
        verifier.initVerify(SftpEd25519PublicKey(pair.public))
        verifier.update("original".toByteArray())
        assertTrue(verifier.verify(signature))
        val changed = algorithm.newSignature()
        changed.initVerify(SftpEd25519PublicKey(pair.public))
        changed.update("changed".toByteArray())
        assertFalse(changed.verify(signature))
        assertEquals(providers, Security.getProviders().toList())
    }

    @Test
    fun rejectsCredentialsPathsAndInvalidPortsInServerAddresses() {
        assertEquals(SftpEndpoint("nas.example", 22), SftpEndpoint.parse("NAS.Example"))
        assertEquals(SftpEndpoint("nas.example", 2222), SftpEndpoint.parse("nas.example:2222"))
        for (invalid in listOf("user@nas.example", "nas.example/path", "nas.example:0", "nas.example:65536", "nas.example?query=1")) {
            assertThrows(IOException::class.java) { SftpEndpoint.parse(invalid) }
        }
    }

    @Test
    fun unknownHostIsInspectedWithoutTrustAndChangedFingerprintIsRejected() {
        val expected = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", expected != null)
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        assertEquals(expected, SftpHostTrust.inspect(endpoint))
        assertThrows(IOException::class.java) { SftpHostTrust.connectVerified(endpoint, "SHA256:" + "A".repeat(43)) }
        SftpHostTrust.connectVerified(endpoint, checkNotNull(expected)).use { client ->
            client.authPassword("test", "fixture")
            client.newSFTPClient().use { sftp ->
                assertTrue(sftp.ls("/Music/Album").any { it.name == "song.wav" })
            }
        }
    }

    @Test
    fun approvedSftpSourceListsAndReadsOnlyWithinItsRoot() {
        val expected = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", expected != null)
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        val source = NetworkLibrarySource("source", "Fixture", NetworkLibraryProtocol.Sftp,
            "127.0.0.1:22222", "Music", "test", "fixture-key",
            sftpHostKeyFingerprint = expected, sftpTrustEndpoint = endpoint.identity)
        val credentials = NetworkCredentials("test", "fixture")
        val fs = SftpNetworkFileSystem()
        try {
            assertEquals(NetworkAvailability.Available, fs.probeBlocking(source, credentials).availability)
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val key = StringWriter().also { output ->
                PemWriter(output).use { it.writeObject(PemObject("PRIVATE KEY", pair.private.encoded)) }
            }.toString()
            val keyCredentials = NetworkCredentials("test", "", privateKey = key)
            assertEquals(NetworkAvailability.Available, fs.probeBlocking(source, keyCredentials).availability)
            val encryptedKey = StringWriter().also { output ->
                val encryptor = JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC)
                    .setProvider(BouncyCastleProvider()).setPassword("fixture-pass".toCharArray()).build()
                JcaPEMWriter(output).use { it.writeObject(PKCS8Generator(PrivateKeyInfo.getInstance(pair.private.encoded), encryptor)) }
            }.toString()
            val encryptedCredentials = NetworkCredentials("test", "", privateKey = encryptedKey, privateKeyPassphrase = "fixture-pass")
            assertEquals(NetworkAvailability.Available, fs.probeBlocking(source, encryptedCredentials).availability)
            assertEquals(NetworkAvailability.AuthenticationRequired,
                fs.probeBlocking(source, encryptedCredentials.copy(privateKeyPassphrase = "wrong")).availability)
            for (algorithm in listOf(PKCS8Generator.AES_128_CBC, PKCS8Generator.AES_192_CBC,
                PKCS8Generator.DES3_CBC, PKCS8Generator.SM4_CBC, PKCS8Generator.PBE_SHA1_3DES,
                PKCS8Generator.PBE_SHA1_RC2_128, PKCS8Generator.PBE_SHA1_RC4_128)) {
                val alternateKey = StringWriter().also { output ->
                    val encryptor = JceOpenSSLPKCS8EncryptorBuilder(algorithm)
                        .setProvider(BouncyCastleProvider()).setPassword("fixture-pass".toCharArray()).build()
                    JcaPEMWriter(output).use { it.writeObject(PKCS8Generator(PrivateKeyInfo.getInstance(pair.private.encoded), encryptor)) }
                }.toString()
                assertEquals("Encrypted PKCS#8 algorithm $algorithm", NetworkAvailability.Available,
                    fs.probeBlocking(source, encryptedCredentials.copy(privateKey = alternateKey)).availability)
            }
            val opensshKey = StringWriter().also { output ->
                val privateKey = Ed25519PrivateKeyParameters(SecureRandom())
                JcaPEMWriter(output).use {
                    it.writeObject(PemObject("OPENSSH PRIVATE KEY", OpenSSHPrivateKeyUtil.encodePrivateKey(privateKey)))
                }
            }.toString()
            assertEquals(NetworkAvailability.Available,
                fs.probeBlocking(source, NetworkCredentials("test", "", privateKey = opensshKey)).availability)
            assertEquals(listOf("Music/Album/song.wav"), fs.listDirectoryBlocking(source, credentials, "Music/Album").map { it.entry.path })
            fs.openBlocking(source, credentials, "Music/Album/song.wav", 100, 16).use { read ->
                assertEquals(16L, read.length)
                assertEquals(null, read.readIdentity)
                assertArrayEquals(ByteArray(16) { (it + 56).toByte() }, read.input.readBytes())
            }
            assertThrows(IOException::class.java) { fs.openBlocking(source, credentials, "Other/song.wav", 0, -1) }
            assertThrows(IOException::class.java) { fs.openBlocking(source, credentials, "Music/Album/escape", 0, -1) }
            assertThrows(IOException::class.java) { fs.openBlocking(source.copy(sftpTrustEndpoint = "different"), credentials, "Music/Album/song.wav", 0, -1) }
            assertTrue(fs.listBlocking(source, credentials, 1, 10) is NetworkListingResult.Incomplete)
        } finally { fs.release() }
    }

    @Test
    fun truncatedSftpFileFailsBeforeItsAdvertisedEnd() {
        val fingerprint = InstrumentationRegistry.getArguments().getString("codexSftpTruncatedFingerprint")
        assumeTrue("Truncated SFTP fixture was not requested", fingerprint != null)
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        val source = NetworkLibrarySource("source", "Fixture", NetworkLibraryProtocol.Sftp,
            "127.0.0.1:22222", "Music", "test", "fixture-key",
            sftpHostKeyFingerprint = fingerprint, sftpTrustEndpoint = endpoint.identity)
        val fs = SftpNetworkFileSystem()
        try {
            fs.openBlocking(source, NetworkCredentials("test", "fixture"), "Music/Album/song.wav", 0, -1).use { read ->
                assertThrows(IOException::class.java) { read.input.readBytes() }
            }
        } finally { fs.release() }
    }

    @Test
    @androidx.annotation.OptIn(UnstableApi::class)
    fun approvedSftpSourceIndexesAndStreamsThroughTheLibrary(): Unit = runBlocking {
        val expected = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", expected != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val id = UUID.randomUUID().toString()
        val endpoint = SftpEndpoint.parse("127.0.0.1:22222")
        val source = NetworkLibrarySource(id, "Fixture", NetworkLibraryProtocol.Sftp, "127.0.0.1:22222", "Music", "test", "fixture-$id",
            sftpHostKeyFingerprint = expected, sftpTrustEndpoint = endpoint.identity)
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Sftp to SftpNetworkFileSystem()))
        val playback = NetworkDataSourceFactory(DefaultDataSource.Factory(context)) { registry }.createDataSource()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("test", "fixture"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, database.networkInventoryDao()))
            val result = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertTrue(result.isComplete)
            val song = result.songs.single()
            assertEquals("Music/Album/song.wav", NetworkResourceUri.path(song.uri))
            playback.open(DataSpec(song.uri))
            val prefix = ByteArray(4)
            assertEquals(4, playback.read(prefix, 0, prefix.size))
            assertArrayEquals("RIFF".toByteArray(), prefix)
            playback.close()
            assertThrows(DataSourceException::class.java) {
                playback.open(DataSpec.Builder().setUri(song.uri).setPosition(100).build())
            }
            val resource = NetworkResourceReference.FilePath("Music/Album/song.wav")
            val key = OfflineMediaIdentity.itemKey(source, resource)
            val dao = database.offlineDownloadDao()
            val directory = context.filesDir.resolve("sftp-offline-$id")
            val files = OfflineMediaFileStore(directory)
            try {
                dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), resource.path, song.id),
                    OfflinePinEntity(key, "track", "explicit"), "request")
                assertTrue(OfflineTransferEngine(dao, files, registry, 0).transfer(key, "request") is OfflineTransferResult.Published)
                registry.release()
                val resolver = OfflineMediaResolver(sources, credentials, dao, files)
                resolver.open(id, resource.path, 100, 16).use { local ->
                    assertArrayEquals(ByteArray(16) { (it + 56).toByte() }, checkNotNull(local).input.readBytes())
                }
            } finally { directory.deleteRecursively() }
        } finally {
            playback.close()
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun unverifiedSftpDownloadIsNotPublishedWhenIndependentReadsDiffer(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture", NetworkLibraryProtocol.Sftp, "fixture", "Music", "user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = context.filesDir.resolve("sftp-changing-$id")
        var opens = 0
        val fileSystem = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, maxEntries: Int, maxDepth: Int) =
                NetworkListingResult.Complete(emptyList())
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, path: String, position: Long, length: Long): NetworkReadHandle {
                val value = (++opens).toByte()
                val bytes = ByteArray(4096) { value }
                return NetworkReadHandle(ByteArrayInputStream(bytes), bytes.size.toLong()) { }
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Sftp to fileSystem))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val resource = NetworkResourceReference.FilePath("Music/song.wav")
            val key = OfflineMediaIdentity.itemKey(source, resource)
            val dao = database.offlineDownloadDao()
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), resource.path, 7),
                OfflinePinEntity(key, "track", "explicit"), "request")
            val engine = OfflineTransferEngine(dao, OfflineMediaFileStore(directory), registry, 0)
            assertThrows(IOException::class.java) { runBlocking { engine.transfer(key, "request") } }
            assertEquals(null, dao.playableMedia(key))
            assertEquals(2, opens)
        } finally {
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
        }
    }

    @Test
    fun sftpSourcesRejectTagWritesBeforeReadingAnyRemoteBytes(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture", NetworkLibraryProtocol.Sftp, "fixture", "Music", "user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        try {
            sources.upsert(source)
            val runner = MediaFileMutationRunner(context, networkRegistryProvider = { registry })
            assertThrows(IllegalStateException::class.java) { runner.requireWritable(NetworkResourceUri.create(id, "Music/song.wav")) }
        } finally {
            registry.release()
            sources.remove(id)
        }
    }
}
