package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.PlaybackManager
import elovaire.music.droidbeauty.app.data.playback.PlaybackCommand
import elovaire.music.droidbeauty.app.data.playback.PlaybackCommandOrigin
import elovaire.music.droidbeauty.app.data.playback.snapshotRequired
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class VerifiedRemotePlaybackInstrumentedTest {
    @Test
    fun untrustedWebDavCertificateCannotProducePlaybackBytes() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexWebDavRejectUntrusted") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture NAS", NetworkLibraryProtocol.WebDav,
            "https://localhost:29445", "", "fixture-user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val registry = NetworkFileSystemRegistry(sources, credentials,
            mapOf(NetworkLibraryProtocol.WebDav to WebDavNetworkFileSystem()))
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("fixture-user", "fixture-password"))
            val failure: IOException? = try {
                withContext(Dispatchers.IO) {
                    registry.openBlocking(id, "long.wav", 0, -1, NetworkReadPurpose.Playback).use { }
                }
                null
            } catch (error: IOException) {
                error
            }
            assertTrue(generateSequence<Throwable>(failure) { it.cause }.any { it is javax.net.ssl.SSLException })
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    @Test
    fun realTlsWebDavWithoutValidatorPlaysAndSeeksFromTheVerifiedOriginal() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("codexWebDavFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Fixture NAS", NetworkLibraryProtocol.WebDav,
            "https://localhost:29445", "", "fixture-user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val registry = NetworkFileSystemRegistry(sources, credentials,
            mapOf(NetworkLibraryProtocol.WebDav to WebDavNetworkFileSystem()))
        val directory = File(context.cacheDir, "snapshot-webdav-$id")
        val cache = NetworkPlaybackCache(context, 32L * 1024 * 1024, 0, directory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var playback: PlaybackManager? = null
        var foreground: ActivityScenario<PlaylistTestActivity>? = null
        try {
            val integrity = (context as ElovaireApp).integrityCoordinator
            assertEquals(IntegrityDecision.Allowed, integrity.ensureEvaluated())
            foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("fixture-user", "fixture-password"))
            withContext(Dispatchers.IO) {
                registry.openBlocking(id, "long.wav", 0, -1, NetworkReadPurpose.Playback).use {
                    assertEquals(null, it.readIdentity)
                    assertEquals(10_584_044L, it.length)
                }
            }
            withContext(Dispatchers.Main) {
                playback = PlaybackManager(context, playbackScope, playbackDataSourceFactory = factory).also { manager ->
                    val song = Song(id = -99311, title = "WebDAV fixture", isExplicit = false,
                        artist = "Test", album = "Test", releaseYear = null, genre = "", audioFormat = "WAV",
                        audioQuality = null, fileName = "long.wav", albumId = 99312, durationMs = 120_000,
                        trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                        uri = NetworkResourceUri.create(id, "long.wav"), artUri = null)
                    manager.playSongAtIndex(listOf(song), 0, null, null)
                }
            }
            suspend fun awaitPosition(lower: Long, upper: Long) = withTimeout(60_000) {
                while (true) {
                    val reached = withContext(Dispatchers.Main) {
                        val player = requireNotNull(playback).playerInstance
                        player.playerError?.let { if (it.snapshotRequired() == null) throw it }
                        player.playbackState == Player.STATE_READY && player.isPlaying && player.currentPosition in lower..upper
                    }
                    if (reached) break
                    delay(50)
                }
            }
            awaitPosition(200, 15_000)
            assertTrue(withContext(Dispatchers.Main) { requireNotNull(playback).playerInstance.bufferedPosition < 90_000 })
            withContext(Dispatchers.Main) { requireNotNull(playback).seekTo(90_000) }
            awaitPosition(90_100, 100_000)
            withContext(Dispatchers.Main) { requireNotNull(playback).seekTo(10_000) }
            awaitPosition(10_100, 20_000)
            assertTrue(cache.usageBytes() >= 10_584_044L)
        } finally {
            withContext(Dispatchers.Main) { playback?.release() }
            foreground?.close()
            playbackScope.cancel()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }

    @Test
    fun realPinnedSftpPlaysAndSeeksFromTheVerifiedOriginal() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("codexSftpFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fingerprint = requireNotNull(arguments.getString("fixtureFingerprint"))
        val username = requireNotNull(arguments.getString("fixtureUser"))
        val root = requireNotNull(arguments.getString("fixtureRoot"))
        val keyFile = File(context.filesDir, "sftp-fixture-key.pem").takeIf(File::isFile)
            ?: File(requireNotNull(context.getExternalFilesDir(null)), "sftp-fixture-key.pem")
        val privateKey = keyFile.readText()
        val id = UUID.randomUUID().toString()
        val endpoint = SftpEndpoint.parse("127.0.0.1:29444")
        val existingProviders = java.security.Security.getProviders().map { it.name }
        assertEquals(fingerprint, withContext(Dispatchers.IO) { SftpHostTrust.inspect(endpoint) })
        withContext(Dispatchers.IO) {
            assertThrows(SftpHostKeyException::class.java) {
                SftpHostTrust.connectVerified(endpoint, "SHA256:" + "A".repeat(43))
            }
        }
        assertEquals(existingProviders,
            java.security.Security.getProviders().map { it.name }.filter { it in existingProviders })
        val source = NetworkLibrarySource(id, "Fixture NAS", NetworkLibraryProtocol.Sftp,
            "127.0.0.1:29444", root, username, "fixture-$id",
            sftpHostKeyFingerprint = fingerprint, sftpTrustEndpoint = endpoint.identity)
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val registry = NetworkFileSystemRegistry(sources, credentials,
            mapOf(NetworkLibraryProtocol.Sftp to SftpNetworkFileSystem()))
        val directory = File(context.cacheDir, "snapshot-sftp-$id")
        val cache = NetworkPlaybackCache(context, 32L * 1024 * 1024, 0, directory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var playback: PlaybackManager? = null
        var foreground: ActivityScenario<PlaylistTestActivity>? = null
        try {
            val integrity = (context as ElovaireApp).integrityCoordinator
            assertEquals(IntegrityDecision.Allowed, integrity.ensureEvaluated())
            assertTrue(integrity.allowsAccess())
            foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials(username, "", privateKey = privateKey))
            val resource = "$root/long.wav"
            withContext(Dispatchers.IO) {
                registry.openBlocking(id, resource, 0, -1, NetworkReadPurpose.Playback).use {
                    assertEquals(null, it.readIdentity)
                    assertEquals(10_584_044L, it.length)
                }
            }
            val start = android.os.SystemClock.elapsedRealtime()
            withContext(Dispatchers.Main) {
                playback = PlaybackManager(context, playbackScope, playbackDataSourceFactory = factory).also { manager ->
                    val song = Song(id = 99301, title = "SFTP fixture", isExplicit = false,
                        artist = "Test", album = "Test", releaseYear = null, genre = "", audioFormat = "WAV",
                        audioQuality = null, fileName = "long.wav", albumId = 99302, durationMs = 120_000,
                        trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                        uri = NetworkResourceUri.create(id, resource), artUri = null)
                    manager.playSongAtIndex(listOf(song), 0, null, null)
                }
            }
            suspend fun awaitPosition(lower: Long, upper: Long) {
                val reached = withTimeoutOrNull(60_000) {
                    var targetReached = false
                    while (!targetReached) {
                        val state = withContext(Dispatchers.Main) {
                            val active = requireNotNull(playback).playerInstance
                            active.playerError?.let { if (it.snapshotRequired() == null) throw it }
                            Triple(active.playbackState, active.isPlaying, active.currentPosition)
                        }
                        targetReached = state.first == Player.STATE_READY && state.second && state.third in lower..upper
                        if (!targetReached) delay(50)
                    }
                    true
                }
                if (reached != true) {
                    val details = withContext(Dispatchers.Main) {
                        val active = requireNotNull(playback).playerInstance
                        "state=${active.playbackState} playing=${active.isPlaying} ready=${active.playWhenReady} " +
                            "position=${active.currentPosition} error=${active.playerError?.errorCodeName}"
                    }
                    throw AssertionError("Playback did not reach $lower..$upper: $details")
                }
            }
            awaitPosition(200, 15_000)
            val firstAudioMs = android.os.SystemClock.elapsedRealtime() - start
            val bufferedBeforeSeek = withContext(Dispatchers.Main) { requireNotNull(playback).playerInstance.bufferedPosition }
            assertTrue("Forward seek must exceed the buffered region", bufferedBeforeSeek < 90_000)
            val seekStart = android.os.SystemClock.elapsedRealtime()
            withContext(Dispatchers.Main) { requireNotNull(playback).seekTo(90_000) }
            awaitPosition(90_100, 100_000)
            val seekMs = android.os.SystemClock.elapsedRealtime() - seekStart
            withContext(Dispatchers.Main) { requireNotNull(playback).seekTo(10_000) }
            awaitPosition(10_100, 20_000)
            val snapshotBytes = cache.usageBytes()
            assertTrue(snapshotBytes >= 10_584_044L)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                putString("snapshot_measurement", "firstAudioMs=$firstAudioMs forwardSeekMs=$seekMs diskBytes=$snapshotBytes")
            })
        } finally {
            withContext(Dispatchers.Main) { playback?.release() }
            foreground?.close()
            playbackScope.cancel()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }

    @Test
    fun validatorlessWebDavPlaysAndSeeksFromTheVerifiedOriginal() = runBlocking {
        verifyPauseDuringSnapshot(PlaybackCommandOrigin.InApp)
    }

    @Test
    fun externalPauseCancelsAnInProgressSnapshot() = runBlocking {
        verifyPauseDuringSnapshot(PlaybackCommandOrigin.ExternalController)
    }

    @Test
    fun immediatePlayAfterPauseRestartsTheCancelledSnapshot() = runBlocking {
        verifyPauseDuringSnapshot(PlaybackCommandOrigin.InApp, rapidResume = true)
    }

    private suspend fun verifyPauseDuringSnapshot(origin: PlaybackCommandOrigin, rapidResume: Boolean = false) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val byteCount = 44_100 * 2 * 120
        val wav = ByteBuffer.allocate(byteCount + 44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(byteCount + 36).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(44_100).putInt(88_200).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(byteCount)
        }.array()
        val requests = AtomicInteger()
        val stageEntered = CountDownLatch(1)
        val stageClosed = CountDownLatch(1)
        val releaseStage = CountDownLatch(1)
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            val request = requests.incrementAndGet()
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = wav.size.toLong()
                override fun getInputStream() = if (request != 2) ByteArrayInputStream(wav) else object : ByteArrayInputStream(wav) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        stageEntered.countDown()
                        if (!releaseStage.await(20, TimeUnit.SECONDS)) throw IOException("Fixture stage was not cancelled")
                        throw IOException("Fixture stage was cancelled")
                    }
                    override fun close() {
                        releaseStage.countDown()
                        stageClosed.countDown()
                        super.close()
                    }
                }
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val directory = File(context.cacheDir, "snapshot-player-$id")
        val cache = NetworkPlaybackCache(context, 32L * 1024 * 1024, 0, directory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var playback: PlaybackManager? = null
        var foreground: ActivityScenario<PlaylistTestActivity>? = null
        try {
            val integrity = (context as ElovaireApp).integrityCoordinator
            assertEquals(IntegrityDecision.Allowed, integrity.ensureEvaluated())
            foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            withContext(Dispatchers.Main) {
                playback = PlaybackManager(context, playbackScope, playbackDataSourceFactory = factory).also { manager ->
                    val song = Song(id = 99303, title = "WebDAV fixture", isExplicit = false,
                        artist = "Test", album = "Test", releaseYear = null, genre = "", audioFormat = "WAV",
                        audioQuality = null, fileName = "long.wav", albumId = 99304, durationMs = 120_000,
                        trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
                        uri = NetworkResourceUri.create(id, "long.wav"), artUri = null)
                    manager.playSongAtIndex(listOf(song), 0, null, null)
                }
            }
            suspend fun awaitPosition(lower: Long, upper: Long) = withTimeout(20_000) {
                while (true) {
                    val state = withContext(Dispatchers.Main) {
                        val active = requireNotNull(playback).playerInstance
                        active.playerError?.let { if (it.snapshotRequired() == null) throw it }
                        Triple(active.playbackState, active.isPlaying, active.currentPosition)
                    }
                    if (state.first == Player.STATE_READY && state.second && state.third in lower..upper) break
                    delay(50)
                }
            }
            awaitPosition(200, 10_000)
            assertEquals("Initial playback should remain sequential", 1, requests.get())
            withContext(Dispatchers.Main) { requireNotNull(playback).seekTo(90_000) }
            assertTrue("Snapshot transfer did not begin", withContext(Dispatchers.IO) { stageEntered.await(20, TimeUnit.SECONDS) })
            withContext(Dispatchers.Main) { requireNotNull(playback).dispatchPlaybackCommand(PlaybackCommand.Play) }
            assertFalse("Repeated play cancelled the active transfer", withContext(Dispatchers.IO) {
                stageClosed.await(500, TimeUnit.MILLISECONDS)
            })
            withContext(Dispatchers.Main) {
                val manager = requireNotNull(playback)
                manager.dispatchPlaybackCommand(PlaybackCommand.Pause, origin)
                if (rapidResume) manager.dispatchPlaybackCommand(PlaybackCommand.Play)
            }
            assertTrue("Pausing did not close the active transfer", withContext(Dispatchers.IO) { stageClosed.await(5, TimeUnit.SECONDS) })
            if (!rapidResume) {
                withTimeout(10_000) {
                    while (withContext(Dispatchers.Main) {
                        val player = requireNotNull(playback).playerInstance
                        player.playbackState != Player.STATE_IDLE || player.playWhenReady
                    }) {
                        delay(50)
                    }
                }
                withContext(Dispatchers.Main) {
                    assertTrue("Playback must remain paused", !requireNotNull(playback).playerInstance.playWhenReady)
                    requireNotNull(playback).dispatchPlaybackCommand(PlaybackCommand.Play)
                }
            }
            awaitPosition(90_100, 100_000)
            withContext(Dispatchers.Main) { requireNotNull(playback).seekTo(10_000) }
            awaitPosition(10_100, 20_000)
            assertEquals("A cancelled stage must be replaced by one fresh, verified attempt", 4, requests.get())
            assertTrue(cache.usageBytes() >= wav.size)
        } finally {
            releaseStage.countDown()
            withContext(Dispatchers.Main) { playback?.release() }
            foreground?.close()
            playbackScope.cancel()
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            directory.deleteRecursively()
            File(directory.parentFile, "${directory.name}-digests").deleteRecursively()
            File(directory.parentFile, "${directory.name}-snapshots").deleteRecursively()
        }
    }
}
