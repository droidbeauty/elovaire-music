package elovaire.music.droidbeauty.app.core

import android.content.Context
import android.net.ConnectivityManager
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceIdentity
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.domain.model.Song
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses only a test-build trust anchor and the explicitly started loopback fixture. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class AppServicesTlsNasFixtureInstrumentedTest {
    @Test fun collectionWorkerKeepsSharedPinsAndDoesNotDeleteNasFiles(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexTlsFixture") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        grantLocalNetworkPermission(app)
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assumeTrue("Collection downloads require an unmetered connection", !connectivity.isActiveNetworkMetered)
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture NAS", NetworkLibraryProtocol.WebDav,
            "https://127.0.0.1:28443", "Music", "test", "fixture-$id")
        val container = withContext(Dispatchers.Main) { app.container.also { it.start() } }
        val library = container.libraryActionDependencies
        val db = ElovaireDatabase.create(app)
        val firstPath = "Music/Album/song.wav"
        val secondPath = "Music/Album/song2.wav"
        fun song(path: String) = Song(id = NetworkSourceIdentity.songId(id, path), title = path.substringAfterLast('/'),
            isExplicit = false, artist = "Fixture", album = "Fixture", releaseYear = null, genre = "",
            audioFormat = "WAV", audioQuality = null, fileName = path.substringAfterLast('/'), albumId = 42,
            durationMs = 12000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
            uri = NetworkResourceUri.create(id, path), artUri = null)
        var firstKey: String? = null
        try {
            withContext(Dispatchers.Main) { library.saveNetworkSource(source, NetworkCredentials("test", "fixture")) }
            withTimeout(30_000) { library.networkSources.first { values -> values.any { it.id == id } } }
            withTimeout(30_000) { library.networkProbeResults.first { it[id]?.availability == NetworkAvailability.Available } }
            val saved = library.networkSources.value.single { it.id == id }
            val registry = container.offlineNetworkRegistry()
            withTimeout(30_000) { registry.recoveryGeneration.first { it > 0L } }
            val first = OfflineMediaIdentity.itemKey(saved, firstPath)
            val second = OfflineMediaIdentity.itemKey(saved, secondPath)
            assertEquals(2, container.queueOfflineCollection("album", 42, listOf(song(firstPath), song(secondPath))))
            withTimeout(90_000) { db.offlineDownloadDao().observeTrack(first).first { it?.downloadState == "Complete" } }
            withTimeout(90_000) { db.offlineDownloadDao().observeTrack(second).first { it?.downloadState == "Complete" } }
            for (key in listOf(first, second)) {
                val media = requireNotNull(db.offlineDownloadDao().media(key))
                assertArrayEquals(fixtureWav(), File(app.filesDir, "remote-offline-v1/${requireNotNull(media.fileName)}").readBytes())
            }
            firstKey = container.queueOfflineDownload(id, firstPath, song(firstPath).id, "track", "explicit")
            assertEquals(first, firstKey)
            assertEquals(2, db.offlineDownloadDao().pinCount(first))
            assertEquals(2, library.offlineCollectionActions.remove("album", 42))
            assertEquals(1, db.offlineDownloadDao().pinCount(first))
            requireNotNull(db.offlineDownloadDao().playableMedia(first))
            val listing = registry.listBlocking(saved, NetworkCredentials("test", "fixture"))
            assertTrue(listing.entries.any { it.path == firstPath })
            assertTrue(listing.entries.any { it.path == secondPath })
        } finally {
            firstKey?.let { container.removeOfflinePin(it, "track", "explicit") }
            library.offlineCollectionActions.remove("album", 42)
            withContext(Dispatchers.Main) { library.removeNetworkSource(source) }
            withTimeout(30_000) { library.networkSources.first { values -> values.none { it.id == id } } }
            db.close()
        }
    }

    @Test fun configuredSourceDownloadsThroughWorkerAndPreparesOffline(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexTlsFixture") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        grantLocalNetworkPermission(app)
        val cert = InstrumentationRegistry.getInstrumentation().context.assets.open("nas_fixture_cert.pem").use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("fixture", cert) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }.trustManagers.filterIsInstance<X509TrustManager>().single()
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        val client = OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trust).build()
        fun control(path: String) = client.newCall(Request.Builder().url("https://127.0.0.1:28443/__fixture/$path")
            .header("Authorization", Credentials.basic("test", "fixture")).build()).execute().use { assertEquals(204, it.code) }
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture NAS", NetworkLibraryProtocol.WebDav,
            "https://127.0.0.1:28443", "Music", "test", "fixture-$id")
        val container = withContext(Dispatchers.Main) { app.container.also { it.start() } }
        val library = container.libraryActionDependencies
        val database = ElovaireDatabase.create(app)
        val path = "Music/Album/song.wav"
        val uri = NetworkResourceUri.create(id, path)
        var key: String? = null
        try {
            control("online")
            withContext(Dispatchers.Main) { library.saveNetworkSource(source, NetworkCredentials("test", "fixture")) }
            withTimeout(30_000) { library.networkSources.first { values -> values.any { it.id == id } } }
            withTimeout(30_000) { library.networkProbeResults.first { it[id]?.availability == NetworkAvailability.Available } }
            val saved = library.networkSources.value.single { it.id == id }
            val registry = container.offlineNetworkRegistry()
            withTimeout(30_000) { registry.recoveryGeneration.first { it > 0L } }
            val listing = registry.listBlocking(saved, NetworkCredentials("test", "fixture"))
            assertTrue(listing.entries.any { it.path == path && !it.isDirectory })
            control("fail-next")
            val itemKey = container.queueOfflineDownload(id, path, NetworkSourceIdentity.songId(id, path), "track", "explicit")
            key = itemKey
            val interrupted = withTimeout(30_000) {
                database.offlineDownloadDao().observeTrack(itemKey).first { it?.downloadState == "RetryableFailure" }
            }
            assertEquals(512L * 1024, interrupted?.transferBytes)
            withTimeout(120_000) { database.offlineDownloadDao().observeTrack(itemKey).first { it?.downloadState == "Complete" } }
            val media = requireNotNull(database.offlineDownloadDao().media(itemKey))
            assertArrayEquals(fixtureWav(), File(app.filesDir, "remote-offline-v1/${requireNotNull(media.fileName)}").readBytes())
            val stats = client.newCall(Request.Builder().url("https://127.0.0.1:28443/__fixture/stats")
                .header("Authorization", Credentials.basic("test", "fixture")).build()).execute().use {
                JSONArray(requireNotNull(it.body).string())
            }
            assertTrue((0 until stats.length()).any { stats.getString(it).startsWith("bytes=524288-") })
            control("offline")
            val ready = CompletableDeferred<Unit>()
            withContext(Dispatchers.Main) {
                container.playbackRuntime.playerInstance.apply {
                    playWhenReady = false
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) ready.complete(Unit)
                        }
                        override fun onPlayerError(error: PlaybackException) { ready.completeExceptionally(error) }
                    })
                    setMediaItem(MediaItem.fromUri(uri))
                    prepare()
                }
            }
            withTimeout(20_000) { ready.await() }
            withContext(Dispatchers.Main) { container.playbackRuntime.playerInstance.seekTo(500) }
        } finally {
            control("online")
            withContext(Dispatchers.Main) { container.playbackRuntime.playerInstance.stop() }
            key?.let { container.removeOfflinePin(it, "track", "explicit") }
            withContext(Dispatchers.Main) { library.removeNetworkSource(source) }
            withTimeout(30_000) { library.networkSources.first { values -> values.none { it.id == id } } }
            database.close()
        }
    }

    private fun grantLocalNetworkPermission(context: Context) {
        if (!context.hasLocalNetworkPermission()) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                AndroidCapabilities.LOCAL_NETWORK_PERMISSION,
            )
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
