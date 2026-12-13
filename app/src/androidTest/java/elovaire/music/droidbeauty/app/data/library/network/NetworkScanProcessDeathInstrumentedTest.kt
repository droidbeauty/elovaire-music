package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AppBackgroundWorkPolicy
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.data.library.LibraryRepository
import elovaire.music.droidbeauty.app.data.library.LibraryScanCoordinator
import elovaire.music.droidbeauty.app.data.library.MediaStoreScanner
import elovaire.music.droidbeauty.app.data.library.SafTreeLibraryScanner
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run prepare and resume separately, with an explicit target-app force-stop between them. */
@RunWith(AndroidJUnit4::class)
class NetworkScanProcessDeathInstrumentedTest {
    private val source = NetworkLibrarySource("codex-scan-process-fixture", "Fixture", NetworkLibraryProtocol.WebDav,
        "https://nas.example", "Music", "user", "codex-scan-process-credential")
    private val databaseName = "codex-scan-process-fixture.db"

    private fun filesystem(beforeDirectory: () -> Unit = {}) = object : NetworkFileSystem {
        override val supportsDirectoryListing = true
        override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
        override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
            maxEntries: Int, maxDepth: Int) = NetworkListingResult.Incomplete(
            listOf(NetworkFileEntry("Music/legacy.flac", false, sizeBytes = 0)), "entry-budget")
        override fun listDirectoryBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
            directory: String): List<NetworkDirectoryChild> {
            beforeDirectory()
            return if (directory == "Music") {
                (0 until 35).map { NetworkDirectoryChild(NetworkFileEntry("Music/album%02d".format(it), true), true) }
            } else listOf(NetworkDirectoryChild(NetworkFileEntry("$directory/song.flac", false, sizeBytes = 0), false))
        }
        override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
            path: String, position: Long, length: Long): NetworkReadHandle = error("Empty fixture has no metadata")
    }

    @Test fun prepare() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexProcessPhase") == "prepare")
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(databaseName)
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
        val blockNextDirectory = AtomicBoolean(false)
        val marker = File(requireNotNull(context.getExternalFilesDir(null)), "codex-scan-ready")
        marker.delete()
        val fs = filesystem {
            if (blockNextDirectory.get()) {
                marker.writeText("ready")
                CountDownLatch(1).await(120, TimeUnit.SECONDS)
                throw IOException("Fixture was not terminated")
            }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        try {
            sources.upsert(source)
            credentials.put(source.id, source.credentialKey, NetworkCredentials("user", "fixture"))
            val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
            assertEquals(setOf(source.id), scanner.scanWithStatus(listOf(source), true, false).continuationSourceIds)
            val partial = scanner.scanWithStatus(listOf(source), enrichMetadata = false)
            assertEquals(setOf(source.id), partial.continuationSourceIds)
            assertEquals(32, partial.songs.size)
            assertNotNull(db.networkInventoryDao().nextNetworkScanDirectory(source.id))
            assertEquals(source, NetworkLibrarySourceStore(context).sources.value.firstOrNull { it.id == source.id })
            if (InstrumentationRegistry.getArguments().getString("codexKillDuringScan") == "true") {
                blockNextDirectory.set(true)
                scanner.scanWithStatus(listOf(source), enrichMetadata = false)
                error("Fixture was not terminated during the directory request")
            }
        } finally {
            registry.release()
            db.close()
        }
    }

    @Test fun resumeAfterForceStop() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexProcessPhase") == "resume")
        val base = ApplicationProvider.getApplicationContext<Context>()
        val files = File(base.cacheDir, "codex-scan-process-fixture").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
        }
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to filesystem()))
        val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()))
        val localScanner = MediaStoreScanner(context).apply {
            setLibraryFolders(listOf(LibraryFolderSelection(null, files.absolutePath, "Fixture")))
        }
        val coordinator = LibraryScanCoordinator(localScanner, SafTreeLibraryScanner(context), { scanner })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = LibraryRepository(context, coordinator, scope,
            AppBackgroundWorkPolicy(MutableStateFlow(true)), backendEventSink = NoOpBackendEventSink)
        try {
            assertEquals(source, sources.sources.value.firstOrNull { it.id == source.id })
            assertNotNull(credentials.get(source.id, source.credentialKey))
            assertNotNull(db.networkInventoryDao().nextNetworkScanDirectory(source.id))
            coordinator.setNetworkSources(listOf(source))
            withContext(Dispatchers.Main) { repository.start(); repository.onPermissionChanged(true) }
            withTimeout(30_000) { repository.contentState.first { state ->
                state.songs.count { NetworkResourceUri.sourceId(it.uri) == source.id } == 35 &&
                    state.songs.none { it.fileName == "legacy.flac" }
            } }
            withTimeout(30_000) { repository.scanState.first { it.isAuthoritative } }
            assertNull(db.networkInventoryDao().nextNetworkScanDirectory(source.id))
            assertTrue(repository.scanState.value.isAuthoritative)
        } finally {
            withContext(Dispatchers.Main) { repository.release() }
            scope.cancel()
            registry.release()
            sources.remove(source.id)
            credentials.remove(source.credentialKey)
            db.close()
            context.deleteDatabase(databaseName)
            files.deleteRecursively()
            File(requireNotNull(context.getExternalFilesDir(null)), "codex-scan-ready").delete()
        }
    }
}
