package elovaire.music.droidbeauty.app.core

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.data.library.AudiobookCatalog
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.LibraryContentState
import elovaire.music.droidbeauty.app.data.library.LibraryReader
import elovaire.music.droidbeauty.app.data.library.LibraryScanState
import elovaire.music.droidbeauty.app.data.library.PlaybackLibraryEvidence
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.data.library.network.SftpEndpoint
import elovaire.music.droidbeauty.app.data.library.network.SftpNetworkFileSystem
import elovaire.music.droidbeauty.app.data.playback.PersistedPlaybackSession
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.playback.PlaybackCommand
import elovaire.music.droidbeauty.app.data.playback.PlaybackEffects
import elovaire.music.droidbeauty.app.data.playback.PlaybackManager
import elovaire.music.droidbeauty.app.data.playback.NetworkDataSourceFactory
import elovaire.music.droidbeauty.app.data.playback.NetworkPlaybackCache
import elovaire.music.droidbeauty.app.data.playback.PlaybackRepeatMode
import elovaire.music.droidbeauty.app.data.playback.PlaybackSessionPersistence
import elovaire.music.droidbeauty.app.data.playback.PlaybackSessionStore
import elovaire.music.droidbeauty.app.data.playback.snapshotRequired
import elovaire.music.droidbeauty.app.data.settings.PlaybackHistoryStore
import elovaire.music.droidbeauty.app.data.settings.PlaybackIntegrationSettings
import elovaire.music.droidbeauty.app.data.settings.RoomUserDataStore
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackPartialLibraryPersistenceInstrumentedTest {
    @Test
    fun newerPausedBookCheckpointSurvivesReopening() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<ElovaireApp>()
        assertEquals(IntegrityDecision.Allowed, context.integrityCoordinator.ensureEvaluated())
        val phase = InstrumentationRegistry.getArguments().getString("bookCheckpointPhase")
        require(phase == null || phase == "write" || phase == "read")
        val prefix = "book-checkpoint-test-"
        val dbName = "${prefix}progress.db"
        val wave = File(context.filesDir, "${prefix}audio.wav")
        val names = ConcurrentHashMap.newKeySet<String>()
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences((prefix + name).also(names::add), mode)
        }
        val song = fixtureSongs(wave, 1).single().copy(mediaKind = AudioMediaKind.Audiobook)
        val songs = listOf(song)
        val key = AudiobookCatalog.build(songs).single().stableKey
        suspend fun reopen(write: Boolean) {
            val database = Room.databaseBuilder(context, ElovaireDatabase::class.java, dbName).build()
            val progress = RoomUserDataStore(isolated, database.userDataDao(), database = database)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                val session = requireNotNull(PlaybackSessionStore(isolated).load())
                withContext(Dispatchers.Main) {
                    val manager = PlaybackManager(context, scope, audiobookProgressRepository = progress)
                    try {
                        assertTrue(manager.restoreSessionFromLibrary(songs, 0, session))
                        assertRestored(manager, listOf(song.id), 0, if (write) 1_000L else 7_000L)
                        assertFalse(manager.state.value.shuffleEnabled)
                        assertEquals(42L, manager.state.value.sourcePlaylistId)
                        if (write) {
                            val before = manager.audiobookProgressRevision.value
                            manager.seekTo(7_000L)
                            withTimeout(10_000L) {
                                manager.audiobookProgressRevision.first { it > before && progress.load(key)?.positionMs == 7_000L }
                            }
                        }
                    } finally {
                        manager.release()
                    }
                }
            } finally {
                scope.cancel()
                progress.release().await()
                database.close()
            }
        }
        try {
            if (phase != "read") {
                context.deleteDatabase(dbName)
                wave.writeBytes(silentWave())
                PlaybackSessionStore(isolated).save(fixtureSession().copy(
                    queueSongIds = listOf(song.id), currentSongId = song.id, currentIndex = 0,
                    shuffleEnabled = true, sourcePlaylistId = 42L,
                ))
                reopen(write = true)
            }
            if (phase != "write") reopen(write = false)
        } finally {
            if (phase != "write") {
                names.forEach { context.deleteSharedPreferences(it) }
                context.deleteDatabase(dbName)
                wave.delete()
            }
        }
        Unit
    }

    @Test
    fun pausedSeeksPersistTheLatestPositionBeforeShutdown() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<ElovaireApp>()
        assertEquals(IntegrityDecision.Allowed, context.integrityCoordinator.ensureEvaluated())
        val prefix = fixturePrefix(null)
        val preferences = ConcurrentHashMap.newKeySet<String>()
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences((prefix + name).also(preferences::add), mode)
        }
        val wave = File(context.cacheDir, "${prefix}audio.wav")
        val scopes = mutableListOf<CoroutineScope>()
        try {
            wave.writeBytes(silentWave())
            val store = PlaybackSessionStore(isolated)
            store.save(fixtureSession())
            val library = FixtureLibrary(fixtureSongs(wave, 3))
            val (manager, integration) = startRuntime(context, isolated, library, scopes)
            try {
                assertRestored(manager, listOf(2L, 1L, 2L), 2, 1_000L)
                for (target in listOf(7_000L, 1_000L)) {
                    withContext(Dispatchers.Main) {
                        manager.seekTo(3_000L)
                        manager.seekTo(target)
                    }
                    withTimeoutOrNull(10_000L) {
                        while (store.load()?.positionMs != target) delay(100L)
                    }
                    assertEquals("Paused seek did not reach storage", target, store.load()?.positionMs)
                    assertFalse(manager.transportState.value.isPlaying)
                }
            } finally {
                val drain = withContext(Dispatchers.Main) { integration.release() }
                withContext(Dispatchers.Main) { manager.release() }
                withTimeout(10_000L) { drain.await() }
            }
        } finally {
            scopes.forEach(CoroutineScope::cancel)
            preferences.forEach { context.deleteSharedPreferences(it) }
            wave.delete()
        }
    }

    @Test
    fun localQueueRestoresAndReplacementSurvivesRuntimeRecreationWhileNasIsUnavailable() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(IntegrityDecision.Allowed, (context as ElovaireApp).integrityCoordinator.ensureEvaluated())
        val phase = InstrumentationRegistry.getArguments().getString("partialSessionProcessPhase")
        val prefix = fixturePrefix(phase)
        val foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
        val preferences = ConcurrentHashMap.newKeySet<String>()
        val storeContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences((prefix + name).also(preferences::add), mode)
        }
        val wave = File(context.cacheDir, "${prefix}audio.wav")
        if (phase !in setOf("read", "previous", "read-integrated")) wave.writeBytes(silentWave())
        val songs = fixtureSongs(wave, 3)
        val library = FixtureLibrary(songs)
        val initial = fixtureSession()
        val store = PlaybackSessionStore(storeContext)
        if (phase !in setOf("read", "previous", "read-integrated")) withContext(Dispatchers.IO) { store.save(initial) }
        val scopes = mutableListOf<CoroutineScope>()
        var playback: PlaybackManager? = null
        var coordinator: PlaybackIntegrationCoordinator? = null
        var retainFixture = false
        val pendingWrite = CompletableDeferred<Unit>()
        try {
            suspend fun start() = startRuntime(context, storeContext, library, scopes,
                pendingWrite = pendingWrite.takeIf { phase == "pending" })
            if (phase in setOf("read", "previous", "read-integrated")) {
                start().also { playback = it.first; coordinator = it.second }
                val expected = when (phase) {
                    "read" -> listOf(3L, 1L)
                    "read-integrated" -> listOf(2L, 1L)
                    else -> listOf(2L, 1L, 2L)
                }
                assertRestored(requireNotNull(playback), expected,
                    if (phase == "previous") 2 else 1, if (phase == "previous") 1_000L else 5_000L)
                InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                    putString("partial_session_process", "phase=$phase pid=${android.os.Process.myPid()}")
                })
                return@runBlocking
            }
            val startedAt = android.os.SystemClock.elapsedRealtime()
            start().also { playback = it.first; coordinator = it.second }
            val manager = requireNotNull(playback)
            val restored = withTimeout(10_000) { manager.queueState.first { it.queue.size == 3 } }
            val restoreMs = android.os.SystemClock.elapsedRealtime() - startedAt
            assertEquals(listOf(2L, 1L, 2L), restored.queue.map { it.id })
            assertEquals(2, restored.currentIndex)
            assertFalse(manager.transportState.value.isPlaying)
            assertEquals(1_000L, withContext(Dispatchers.Main) { manager.playerInstance.currentPosition })
            withContext(Dispatchers.Main) {
                manager.playSongAtIndex(listOf(songs[2], songs[0]), 1, null, null)
                manager.dispatchPlaybackCommand(PlaybackCommand.Pause)
            }
            withTimeout(10_000) { manager.queueState.first { it.queue.map(Song::id) == listOf(3L, 1L) } }
            withContext(Dispatchers.Main) { manager.seekTo(5_000L) }
            if (phase == "pending") {
                withTimeout(10_000) { pendingWrite.await() }
                retainFixture = true
                InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                    putString("partial_session_process", "phase=pending pid=${android.os.Process.myPid()}")
                })
                withTimeout(30_000) { awaitCancellation() }
            }
            val drain = withContext(Dispatchers.Main) { requireNotNull(coordinator).release() }
            assertEquals(PlaybackSessionDrainResult.Drained, withTimeout(10_000) { drain.await() })
            withContext(Dispatchers.Main) { manager.release() }
            playback = null
            coordinator = null
            scopes.removeAt(0).cancel()
            val saved = withContext(Dispatchers.IO) { checkNotNull(PlaybackSessionStore(storeContext).load()) }
            assertEquals(listOf(3L, 1L), saved.queueSongIds)
            assertEquals(1, saved.currentIndex)
            assertEquals(5_000L, saved.positionMs)
            assertFalse(saved.wasPlaying)
            if (phase == "write") {
                retainFixture = true
                InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                    putString("partial_session_process", "phase=write pid=${android.os.Process.myPid()}")
                })
                return@runBlocking
            }
            start().also { playback = it.first; coordinator = it.second }
            assertRestored(requireNotNull(playback), listOf(3L, 1L), 1, 5_000L)
            assertTrue(restoreMs < 10_000)
            InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                putString("partial_library_restore", "restoreMs=$restoreMs queue=2,1,2 replacement=3,1")
            })
        } finally {
            coordinator?.let { active ->
                val drain = withContext(Dispatchers.Main) { active.release() }
                withTimeout(10_000) { drain.await() }
            }
            withContext(Dispatchers.Main) { playback?.release() }
            scopes.forEach(CoroutineScope::cancel)
            if (!retainFixture) {
                preferences.forEach { context.deleteSharedPreferences(it) }
                wave.delete()
            }
            foreground.close()
        }
    }

    @Test
    fun localRestorationSftpSeekInterruptionAndReplacementRemainCoherent() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("codexIntegratedSftpFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(IntegrityDecision.Allowed, (context as ElovaireApp).integrityCoordinator.ensureEvaluated())
        val foreground = ActivityScenario.launch(PlaylistTestActivity::class.java)
        val sourceId = UUID.randomUUID().toString()
        val prefix = "integrated-session-$sourceId-"
        val preferenceNames = ConcurrentHashMap.newKeySet<String>()
        val storeContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences((prefix + name).also(preferenceNames::add), mode)
        }
        val fixtureDir = requireNotNull(context.getExternalFilesDir(null))
        val marker = File(fixtureDir, "integrated-sftp-stopped")
        marker.delete()
        val root = requireNotNull(args.getString("fixtureRoot"))
        val username = requireNotNull(args.getString("fixtureUser"))
        val endpoint = SftpEndpoint.parse("127.0.0.1:29444")
        val source = NetworkLibrarySource(sourceId, "Fixture NAS", NetworkLibraryProtocol.Sftp,
            "127.0.0.1:29444", root, username, "fixture-$sourceId",
            sftpHostKeyFingerprint = requireNotNull(args.getString("fixtureFingerprint")),
            sftpTrustEndpoint = endpoint.identity)
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val registry = NetworkFileSystemRegistry(sources, credentials,
            mapOf(NetworkLibraryProtocol.Sftp to SftpNetworkFileSystem()))
        val cacheDirectory = File(context.cacheDir, "integrated-snapshot-$sourceId")
        val cache = NetworkPlaybackCache(context, 32L * 1024 * 1024, 0, cacheDirectory)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val factory = NetworkDataSourceFactory(DefaultDataSource.Factory(context), cacheProvider = { cache },
            snapshotCleanupScope = cleanupScope) { registry }
        val wave = File(context.cacheDir, "${prefix}audio.wav")
        wave.writeBytes(silentWave())
        val local = fixtureSongs(wave, 2)
        val remote = local[0].copy(id = -99301L, title = "SFTP fixture", durationMs = 120_000L,
            uri = NetworkResourceUri.create(sourceId, "$root/long.wav"))
        val library = FixtureLibrary(local)
        val initial = fixtureSession()
        withContext(Dispatchers.IO) { PlaybackSessionStore(storeContext).save(initial) }
        val scopes = mutableListOf<CoroutineScope>()
        var playback: PlaybackManager? = null
        var coordinator: PlaybackIntegrationCoordinator? = null
        var retainSessionFixture = false
        try {
            sources.upsert(source)
            credentials.put(sourceId, source.credentialKey,
                NetworkCredentials(username, "", privateKey = File(fixtureDir, "sftp-fixture-key.pem").readText()))
            suspend fun start() = startRuntime(context, storeContext, library, scopes, factory)
            start().also { playback = it.first; coordinator = it.second }
            val manager = requireNotNull(playback)
            val restored = withTimeout(10_000) { manager.queueState.first { it.queue.size == 3 } }
            assertEquals(listOf(2L, 1L, 2L), restored.queue.map { it.id })
            library.markSourceAvailable(local, remote, source)
            withContext(Dispatchers.Main) { manager.playSongAtIndex(listOf(remote), 0, null, null) }
            awaitPlayback(manager, 200, 15_000)
            assertTrue(withContext(Dispatchers.Main) { manager.playerInstance.bufferedPosition < 90_000 })
            withContext(Dispatchers.Main) { manager.seekTo(90_000) }
            awaitPlayback(manager, 90_100, 100_000)
            interruptSftpAndReplace(manager, remote, local, root, marker)
            val drain = withContext(Dispatchers.Main) { requireNotNull(coordinator).release() }
            assertEquals(PlaybackSessionDrainResult.Drained, withTimeout(10_000) { drain.await() })
            withContext(Dispatchers.Main) { manager.release() }
            playback = null
            coordinator = null
            scopes.removeAt(0).cancel()
            val saved = withContext(Dispatchers.IO) { checkNotNull(PlaybackSessionStore(storeContext).load()) }
            assertEquals(listOf(2L, 1L), saved.queueSongIds)
            assertEquals(5_000L, saved.positionMs)
            assertFalse(saved.wasPlaying)
            if (args.getString("codexIntegratedProcessHandoff") == "true") {
                retainSessionFixture = true
                InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                    putString("integrated_checkpoint", "prefix=$prefix pid=${android.os.Process.myPid()}")
                })
                return@runBlocking
            }
            start().also { playback = it.first; coordinator = it.second }
            assertRestored(requireNotNull(playback), listOf(2L, 1L), 1, 5_000L)
        } finally {
            coordinator?.let { active ->
                val drain = withContext(Dispatchers.Main) { active.release() }
                withTimeout(10_000) { drain.await() }
            }
            withContext(Dispatchers.Main) { playback?.release() }
            scopes.forEach(CoroutineScope::cancel)
            factory.retainSnapshots(emptySet())
            cache.closeWhenIdle()
            cleanupScope.cancel()
            registry.release()
            sources.remove(sourceId)
            credentials.remove(source.credentialKey)
            if (!retainSessionFixture) preferenceNames.forEach { context.deleteSharedPreferences(it) }
            marker.delete()
            if (!retainSessionFixture) wave.delete()
            cacheDirectory.deleteRecursively()
            File(cacheDirectory.parentFile, "${cacheDirectory.name}-digests").deleteRecursively()
            File(cacheDirectory.parentFile, "${cacheDirectory.name}-snapshots").deleteRecursively()
            foreground.close()
        }
    }

    @Test
    fun verifiedEvidenceRefreshesOnlyQueuedOccurrences() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefix = "projection-${UUID.randomUUID()}-"
        val preferences = ConcurrentHashMap.newKeySet<String>()
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences((prefix + name).also(preferences::add), mode)
        }
        val wave = File(context.cacheDir, "${prefix}audio.wav")
        wave.writeBytes(silentWave())
        val scopes = mutableListOf<CoroutineScope>()
        val fixture = fixtureSongs(wave, 50_000).map { song ->
            val pathId = if (song.id == 50_000L) 2L else song.id
            song.copy(libraryPath = "/fixture/$pathId.wav")
        }
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val catalog = object : AbstractList<Song>() {
            override val size = fixture.size
            override fun get(index: Int): Song {
                reads.incrementAndGet()
                return fixture[index]
            }
        }
        val library = FixtureLibrary(catalog)
        val ids = (1L..19L).toList() + 2L
        PlaybackSessionStore(isolated).save(fixtureSession().copy(queueSongIds = ids, currentIndex = 19))
        val (manager, integration) = startRuntime(context, isolated, library, scopes)
        try {
            withTimeout(10_000) { manager.queueState.first { it.queue.size == ids.size } }
            val content = library.contentState.value
            val verified = content.playbackEvidence.verifiedSongIds
            repeat(13) { sample ->
                val updated = if (sample % 2 == 0) verified - 2L else verified - 50_000L
                val next = content.copy(playbackEvidence = content.playbackEvidence.copy(verifiedSongIds = updated))
                reads.set(0)
                val start = System.nanoTime()
                library.contentState.value = next
                withTimeout(10_000) {
                    manager.queueState.first { state ->
                        state.queue[1].title == if (sample % 2 == 0) "Fixture 50000" else "Fixture 2"
                    }
                }
                assertEquals(manager.queueState.value.queue[1], manager.queueState.value.queue.last())
                if (sample >= 3) assertEquals(0, reads.get())
                android.util.Log.i("QueueProjection", "evidence 50000 $sample ${System.nanoTime() - start} ${reads.get()}")
            }
        } finally {
            withContext(Dispatchers.Main) { integration.release() }.await()
            withContext(Dispatchers.Main) { manager.release() }
            scopes.forEach(CoroutineScope::cancel)
            preferences.forEach { context.deleteSharedPreferences(it) }
            wave.delete()
        }
    }

    @Test
    fun duplicateRemoteQueueRetainsRecoveryPosition() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefix = "remote-checkpoint-${UUID.randomUUID()}-"
        val names = mutableSetOf<String>()
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences((prefix + name).also(names::add), mode)
        }
        try {
            val store = PlaybackSessionStore(isolated)
            val preparation = elovaire.music.droidbeauty.app.data.playback.PlaybackSessionPreparation()
            for (size in listOf(1, 100, 10_000)) {
                val ids = List(size) { -(it % maxOf(1, size - 1) + 2L) }
                val session = fixtureSession().copy(queueSongIds = ids, currentSongId = ids.last(),
                    currentIndex = ids.lastIndex, networkSourceScopes = ids.associateWith { "a".repeat(64) })
                repeat(13) { sample ->
                    val next = session.copy(positionMs = sample * 100L)
                    val start = System.nanoTime()
                    val cpu = android.os.Debug.threadCpuTimeNanos()
                    store.save(preparation.prepare(next))
                    val elapsed = android.os.Debug.threadCpuTimeNanos() - cpu
                    android.util.Log.i("SessionProjection", "save $size $sample ${System.nanoTime() - start} $elapsed")
                }
                val restored = requireNotNull(PlaybackSessionStore(isolated).load())
                assertEquals(ids, restored.queueSongIds)
                assertEquals(ids.lastIndex, restored.currentIndex)
                assertEquals(session.networkSourceScopes, restored.networkSourceScopes)
                assertEquals(1200L, restored.positionMs)
            }
        } finally {
            names.forEach { context.deleteSharedPreferences(it) }
        }
    }

    private fun fixturePrefix(phase: String?): String {
        require(phase == null || phase in setOf("write", "read", "pending", "previous", "read-integrated"))
        return when (phase) {
            null -> "partial-session-${UUID.randomUUID()}-"
            "read-integrated" -> {
                val supplied = requireNotNull(InstrumentationRegistry.getArguments().getString("partialSessionPrefix"))
                val id = supplied.removePrefix("integrated-session-").removeSuffix("-")
                require(supplied == "integrated-session-${UUID.fromString(id)}-")
                supplied
            }
            else -> "partial-session-process-fixture-"
        }
    }

    private fun fixtureSongs(wave: File, count: Int): List<Song> = (1L..count.toLong()).map { id ->
        Song(id = id, title = "Fixture $id", isExplicit = false, artist = "Fixture", album = "Fixture",
            releaseYear = null, genre = "", audioFormat = "WAV", audioQuality = null,
            fileName = wave.name, albumId = 1L, durationMs = 20_000L, trackNumber = id.toInt(),
            discNumber = 1, dateAddedSeconds = 1, uri = Uri.fromFile(wave), artUri = null)
    }

    private fun fixtureSession() = PersistedPlaybackSession(listOf(2L, 1L, 2L), 2L, 2, 1_000L,
        PlaybackRepeatMode.Off, false, null, false, System.currentTimeMillis())

    private class FixtureLibrary(songs: List<Song>) : LibraryReader {
        override val contentState = MutableStateFlow(LibraryContentState(songs = songs,
            playbackEvidence = PlaybackLibraryEvidence(available = true,
                verifiedSongIds = songs.mapTo(mutableSetOf()) { it.id }, absenceAuthoritative = false)))
        override val scanState = MutableStateFlow(LibraryScanState(isAuthoritative = false))

        fun markSourceAvailable(local: List<Song>, remote: Song, source: NetworkLibrarySource) {
            val sourceScope = OfflineMediaIdentity.sourceScope(source)
            contentState.value = LibraryContentState(songs = local + remote,
                playbackEvidence = PlaybackLibraryEvidence(available = true, verifiedSongIds = setOf(1L, 2L, remote.id),
                    networkSourceScopes = mapOf(remote.id to sourceScope), observedNetworkScopes = setOf(sourceScope),
                    absenceAuthoritative = false))
        }
    }

    private suspend fun startRuntime(
        context: Context,
        storeContext: Context,
        library: LibraryReader,
        scopes: MutableList<CoroutineScope>,
        factory: NetworkDataSourceFactory? = null,
        pendingWrite: CompletableDeferred<Unit>? = null,
    ): Pair<PlaybackManager, PlaybackIntegrationCoordinator> = withContext(Dispatchers.Main) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also(scopes::add)
        val manager = PlaybackManager(context, scope, playbackDataSourceFactory = factory)
        val durableStore = PlaybackSessionStore(storeContext)
        val sessionStore = if (pendingWrite != null) object : PlaybackSessionPersistence by durableStore {
            override fun save(session: PersistedPlaybackSession) {
                if (session.queueSongIds == listOf(3L, 1L)) {
                    pendingWrite.complete(Unit)
                    check(CountDownLatch(1).await(20, TimeUnit.SECONDS))
                }
                durableStore.save(session)
            }
        } else durableStore
        val integration = PlaybackIntegrationCoordinator(scope, Settings(), History(), library, manager,
            object : PlaybackEffects {
                override fun applyUpscalerSettings(settings: UpscalerSettings) = Unit
                override fun applyEffectSettings(settings: EqSettings) = Unit
                override fun hasSignalAlteringEffects() = false
            }, sessionStore)
        integration.start()
        manager to integration
    }

    private suspend fun awaitPlayback(manager: PlaybackManager, lower: Long, upper: Long) {
        val reached = withTimeoutOrNull(60_000) {
            while (true) {
                val ready = withContext(Dispatchers.Main) {
                    val player = manager.playerInstance
                    player.playerError?.let { if (it.snapshotRequired() == null) throw it }
                    player.playbackState == Player.STATE_READY && player.isPlaying && player.currentPosition in lower..upper
                }
                if (ready) break
                delay(50)
            }
            true
        }
        if (reached != true) {
            val details = withContext(Dispatchers.Main) {
                val player = manager.playerInstance
                "state=${player.playbackState} playing=${player.isPlaying} ready=${player.playWhenReady} " +
                    "position=${player.currentPosition} error=${player.playerError?.errorCodeName}"
            }
            throw AssertionError("Playback did not reach $lower..$upper: $details")
        }
    }

    private suspend fun assertRestored(manager: PlaybackManager, expected: List<Long>, index: Int, position: Long) {
        val reopened = withTimeout(10_000) { manager.queueState.first { it.queue.size == expected.size } }
        assertEquals(expected, reopened.queue.map { it.id })
        assertEquals(index, reopened.currentIndex)
        assertFalse(manager.transportState.value.isPlaying)
        assertEquals(position, withContext(Dispatchers.Main) { manager.playerInstance.currentPosition })
    }

    private suspend fun interruptSftpAndReplace(
        manager: PlaybackManager,
        remote: Song,
        local: List<Song>,
        root: String,
        marker: File,
    ) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
            putString("integrated_sftp", "phase=stop-server")
        })
        withTimeout(30_000) { while (!marker.exists()) delay(50) }
        val firstFailure = CompletableDeferred<PlaybackException>()
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { firstFailure.complete(error) }
        }
        val sourceId = requireNotNull(NetworkResourceUri.sourceId(remote.uri))
        val missing = remote.copy(id = -99302L, uri = NetworkResourceUri.create(sourceId, "$root/missing.wav"))
        withContext(Dispatchers.Main) {
            manager.playerInstance.addListener(listener)
            manager.playSongAtIndex(listOf(missing), 0, null, null)
        }
        withTimeout(30_000) { firstFailure.await() }
        withContext(Dispatchers.Main) {
            manager.dispatchPlaybackCommand(PlaybackCommand.Pause)
            manager.playSongAtIndex(listOf(local[1], local[0]), 1, null, null)
            manager.dispatchPlaybackCommand(PlaybackCommand.Pause)
        }
        withTimeout(10_000) { manager.queueState.first { it.queue.map(Song::id) == listOf(2L, 1L) } }
        withContext(Dispatchers.Main) { manager.seekTo(5_000L) }
    }

    private fun silentWave(): ByteArray {
        val bytes = 44_100 * 20 * 2
        return ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + bytes); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(44_100); putInt(88_200); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(bytes)
        }.array()
    }

    private class Settings : PlaybackIntegrationSettings {
        override val upscalerSettings = MutableStateFlow(UpscalerSettings())
        override val eqSettings = MutableStateFlow(EqSettings())
        override val audiobookPlaybackSpeed = MutableStateFlow(1f)
        override val crossfadeEnabled = MutableStateFlow(false)
        override val crossfadeDurationMs = MutableStateFlow(0L)
        override val crossfadeSilenceThresholdDb = MutableStateFlow(-60f)
        override val volumeNormalizationEnabled = MutableStateFlow(false)
    }

    private class History : PlaybackHistoryStore {
        override val albumPlayCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
        override val songPlayCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
        override val recentSongIds = MutableStateFlow<List<Long>>(emptyList())
        override val recentAlbumIds = MutableStateFlow<List<Long>>(emptyList())
        override val lastPlayedCollectionKind = MutableStateFlow<PlaybackCollectionKind?>(null)
        override val lastPlayedCollectionId = MutableStateFlow<Long?>(null)
        override fun recordPlaybackTransition(songId: Long?, albumId: Long?) = Unit
        override fun setRecentPlaybackIds(songIds: List<Long>, albumIds: List<Long>,
            lastPlayedCollectionKind: PlaybackCollectionKind?, lastPlayedCollectionId: Long?) = Unit
    }
}
