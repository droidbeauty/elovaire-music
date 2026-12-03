package elovaire.music.droidbeauty.app.data.library

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.AppBackgroundWorkPolicy
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.network.*
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryNetworkRecoveryInstrumentedTest {
    @Test fun reconnectDefersInBackgroundAndRefreshesWhenForegrounded(): Unit = runBlocking {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(base.cacheDir, "network-recovery-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
        }
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val db = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val calls = AtomicInteger()
        val failureObserved = CompletableDeferred<Unit>()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult {
                if (calls.incrementAndGet() == 1) throw IOException("fixture offline")
                return NetworkListingResult.Complete(listOf(NetworkFileEntry("Music/song.wav", false, sizeBytes = 0)))
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("No metadata is read")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val networkScanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, db.networkInventoryDao()),
            onAvailabilityChanged = { _, status -> if (status.availability != NetworkAvailability.Available) failureObserved.complete(Unit) })
        val coordinator = LibraryScanCoordinator(MediaStoreScanner(context), SafTreeLibraryScanner(context), { networkScanner })
        val foreground = MutableStateFlow(true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = LibraryRepository(context, coordinator, scope, AppBackgroundWorkPolicy(foreground),
            backendEventSink = NoOpBackendEventSink)
        @Suppress("UNCHECKED_CAST")
        val runtime = LibraryRepository::class.java.getDeclaredField("_runtimeState").apply { isAccessible = true }
            .get(repository) as MutableStateFlow<LibraryRuntimeState>
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "fixture"))
            coordinator.setNetworkSources(listOf(source))
            withContext(Dispatchers.Main) { repository.start(); repository.onPermissionChanged(true) }
            withTimeout(20_000) { failureObserved.await() }
            withTimeout(20_000) { repository.scanState.first { it.permissionGranted && !it.isLoading } }
            withContext(Dispatchers.Main) { foreground.value = false; repository.onNetworkRecovery(setOf(id)) }
            withTimeout(20_000) { runtime.first { it is LibraryRuntimeState.BackgroundDirty } }
            assertEquals(1, calls.get())
            withContext(Dispatchers.Main) { foreground.value = true }
            withTimeout(20_000) { repository.contentState.first { state -> state.songs.any { it.fileName == "song.wav" } } }
            assertEquals(2, calls.get())
        } finally {
            withContext(Dispatchers.Main) { repository.release() }
            scope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            db.close()
            directory.deleteRecursively()
        }
    }
}
