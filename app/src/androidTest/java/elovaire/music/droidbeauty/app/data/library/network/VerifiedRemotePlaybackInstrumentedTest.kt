package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.PlaybackManager
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class VerifiedRemotePlaybackInstrumentedTest {
    @Test
    fun realPinnedSftpPlaysAndSeeksFromTheVerifiedOriginal() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("codexSftpFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fingerprint = requireNotNull(arguments.getString("fixtureFingerprint"))
        val username = requireNotNull(arguments.getString("fixtureUser"))
        val root = requireNotNull(arguments.getString("fixtureRoot"))
        val keyFile = File(context.filesDir, "sftp-fixture-key.pem")
        val privateKey = keyFile.readText()
        val id = UUID.randomUUID().toString()
        val endpoint = SftpEndpoint.parse("127.0.0.1:29444")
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
        try {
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
            suspend fun awaitPosition(lower: Long, upper: Long) = withTimeout(60_000) {
                while (true) {
                    val state = withContext(Dispatchers.Main) {
                        val active = requireNotNull(playback).playerInstance
                        active.playerError?.let { throw it }
                        Triple(active.playbackState, active.isPlaying, active.currentPosition)
                    }
                    if (state.first == Player.STATE_READY && state.second && state.third in lower..upper) break
                    delay(50)
                }
            }
            awaitPosition(200, 15_000)
            val firstAudioMs = android.os.SystemClock.elapsedRealtime() - start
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
        val fs = WebDavNetworkFileSystem(connectionFactory = { url: URL ->
            requests.incrementAndGet()
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_OK
                override fun getContentLengthLong() = wav.size.toLong()
                override fun getInputStream() = ByteArrayInputStream(wav)
            }
        })
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val directory = File(context.cacheDir, "snapshot-player-$id")
        val cache = NetworkPlaybackCache(context, 32L * 1024 * 1024, 0, directory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        var player: ExoPlayer? = null
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            withContext(Dispatchers.Main) {
                player = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build().apply {
                    setMediaItem(MediaItem.fromUri(NetworkResourceUri.create(id, "long.wav")))
                    prepare()
                    play()
                }
            }
            suspend fun awaitPosition(lower: Long, upper: Long) = withTimeout(20_000) {
                while (true) {
                    val state = withContext(Dispatchers.Main) {
                        val active = requireNotNull(player)
                        active.playerError?.let { throw it }
                        Triple(active.playbackState, active.isPlaying, active.currentPosition)
                    }
                    if (state.first == Player.STATE_READY && state.second && state.third in lower..upper) break
                    delay(50)
                }
            }
            awaitPosition(200, 10_000)
            withContext(Dispatchers.Main) { requireNotNull(player).seekTo(90_000) }
            awaitPosition(90_100, 100_000)
            withContext(Dispatchers.Main) { requireNotNull(player).seekTo(10_000) }
            awaitPosition(10_100, 20_000)
            assertEquals("Only the two verification reads may use the network", 2, requests.get())
            assertTrue(cache.usageBytes() >= wav.size)
        } finally {
            withContext(Dispatchers.Main) { player?.release() }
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
