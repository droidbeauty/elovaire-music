package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import elovaire.music.droidbeauty.app.data.library.LibraryRepository
import elovaire.music.droidbeauty.app.data.library.LibraryScanCoordinator
import elovaire.music.droidbeauty.app.data.library.MediaStoreScanner
import elovaire.music.droidbeauty.app.data.library.SafTreeLibraryScanner
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.core.AppBackgroundWorkPolicy
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Credentials
import okhttp3.Request
import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Requires the explicitly started loopback TLS fixture and adb reverse; never changes system trust. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NetworkTlsNasFixtureInstrumentedTest {
    @Test fun scansStreamsAndRetainsOriginalBytesFromTlsWebDav(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexTlsFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val certificate = InstrumentationRegistry.getInstrumentation().context.assets.open("nas_fixture_cert.pem").use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("fixture", certificate) }
        val trustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }.trustManagers.filterIsInstance<X509TrustManager>().single()
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
        val client = OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trustManager).build()
        val filesystem = WebDavNetworkFileSystem(propFindClient = client, connectionFactory = { url ->
            (url.openConnection() as HttpsURLConnection).apply { sslSocketFactory = tls.socketFactory }
        })
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture NAS", NetworkLibraryProtocol.WebDav,
            "https://127.0.0.1:28443", "Music", "test", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val directory = File(context.filesDir, "tls-nas-test-$id")
        val files = OfflineMediaFileStore(directory)
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to filesystem))
        val expected = fixtureWav()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("test", "fixture"))
            assertEquals(NetworkAvailability.Available, registry.probeBlocking(source, NetworkCredentials("test", "fixture")).availability)
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            val coordinator = LibraryScanCoordinator(MediaStoreScanner(context), SafTreeLibraryScanner(context), { scanner })
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val repository = LibraryRepository(context, coordinator, scope,
                AppBackgroundWorkPolicy(MutableStateFlow(true)), backendEventSink = NoOpBackendEventSink)
            try {
                coordinator.setNetworkSources(listOf(source))
                withContext(Dispatchers.Main) { repository.start(); repository.onPermissionChanged(true) }
                withTimeout(30_000) { repository.contentState.first { state ->
                    state.songs.any { NetworkResourceUri.sourceId(it.uri) == id && it.fileName == "song.wav" }
                } }
            } finally {
                withContext(Dispatchers.Main) { repository.release() }
                scope.cancel()
            }
            val scan = scanner.scanWithStatus(listOf(source), forceRefresh = true, enrichMetadata = false)
            assertTrue(scan.isComplete)
            assertEquals("song.wav", scan.songs.single().fileName)
            val path = "Music/Album/song.wav"
            registry.openBlocking(id, path, 123, 512, NetworkReadPurpose.Playback).use {
                assertArrayEquals(expected.copyOfRange(123, 635), it.input.readBytes())
            }
            val key = OfflineMediaIdentity.itemKey(source, path)
            db.offlineDownloadDao().enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), path,
                scan.songs.single().id), OfflinePinEntity(key, "track", "explicit"), "request")
            fun fixtureRequest(path: String) = Request.Builder().url("https://127.0.0.1:28443$path")
                .header("Authorization", Credentials.basic("test", "fixture")).build()
            client.newCall(fixtureRequest("/__fixture/fail-next")).execute().use { assertEquals(204, it.code) }
            val engine = OfflineTransferEngine(db.offlineDownloadDao(), files, registry, 0)
            val failure = runCatching { engine.transfer(key, "request") }.exceptionOrNull()
            assertTrue(failure is IOException)
            assertEquals(512L * 1024, db.offlineDownloadDao().download(key)?.downloadedBytes)
            val result = engine.transfer(key, "request")
            assertTrue("result=$result state=${db.offlineDownloadDao().download(key)?.state} " +
                "failure=${failure?.javaClass?.simpleName} cause=${failure?.cause?.javaClass?.simpleName} " +
                "detail=${failure?.cause?.message}",
                result is OfflineTransferResult.Published)
            val ranges = client.newCall(fixtureRequest("/__fixture/stats")).execute().use {
                JSONArray(requireNotNull(it.body).string())
            }
            assertTrue((0 until ranges.length()).any { ranges.getString(it).startsWith("bytes=524288-") })
            registry.release()
            val offline = OfflineMediaResolver(sources, credentials, db.offlineDownloadDao(), files)
            requireNotNull(offline.open(id, path, 0, -1)).use { assertArrayEquals(expected, it.input.readBytes()) }
            requireNotNull(offline.open(id, path, 123, 512)).use {
                assertArrayEquals(expected.copyOfRange(123, 635), it.input.readBytes())
            }
            val ready = CompletableDeferred<Unit>()
            var player: ExoPlayer? = null
            try {
                withContext(Dispatchers.Main) {
                    val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context),
                        offlineResolverProvider = { offline }, registryProvider = { error("Network was used for offline playback") })
                    player = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build().apply {
                        addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY) ready.complete(Unit)
                            }
                            override fun onPlayerError(error: PlaybackException) { ready.completeExceptionally(error) }
                        })
                        setMediaItem(MediaItem.fromUri(NetworkResourceUri.create(id, path)))
                        prepare()
                    }
                }
                withTimeout(15_000) { ready.await() }
                withContext(Dispatchers.Main) { requireNotNull(player).seekTo(500) }
            } finally {
                withContext(Dispatchers.Main) { player?.release() }
            }
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }

    private fun fixtureWav(): ByteArray {
        val data = ByteArray(1058400) { it.toByte() }
        return ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(data.size + 36).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(data.size).put(data)
        }.array()
    }
}
