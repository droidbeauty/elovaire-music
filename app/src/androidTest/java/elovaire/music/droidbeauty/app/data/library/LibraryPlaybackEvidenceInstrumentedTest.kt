package elovaire.music.droidbeauty.app.data.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AppBackgroundWorkPolicy
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.network.*
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryPlaybackEvidenceInstrumentedTest {
    @Test
    fun localEvidenceIsPublishedWhileUnrelatedNetworkListingIsBlocked(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val base = instrumentation.targetContext
        val id = UUID.randomUUID().toString()
        val directory = File(base.cacheDir, "playback-evidence-$id").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
        }
        val folderName = "ElovaireEvidence-$id"
        val fixture = base.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "fixture.wav")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/$folderName")
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }) ?: error("Cannot create synthetic audio fixture")
        val entered = CountDownLatch(1)
        val releaseListing = CountDownLatch(1)
        val source = NetworkLibrarySource(id, "Fixture", NetworkLibraryProtocol.WebDav,
            "https://nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val fs = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) =
                NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                maxEntries: Int, maxDepth: Int): NetworkListingResult {
                entered.countDown()
                if (!releaseListing.await(20, TimeUnit.SECONDS)) throw IOException("fixture timeout")
                throw IOException("fixture unavailable")
            }
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials,
                path: String, position: Long, length: Long): NetworkReadHandle = error("No remote reads expected")
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.WebDav to fs))
        val networkScanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, database.networkInventoryDao()))
        val scanner = LibraryScanCoordinator(MediaStoreScanner(context).apply {
            setLibraryFolders(listOf(LibraryFolderSelection(null,
                File(MediaFilePathResolver.defaultMusicDirectory(), folderName).absolutePath, "Fixture")))
        }, SafTreeLibraryScanner(context), { networkScanner })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val repository = LibraryRepository(context, scanner, scope, AppBackgroundWorkPolicy(MutableStateFlow(true)),
            backendEventSink = NoOpBackendEventSink)
        try {
            instrumentation.context.assets.open("media-metadata/write-fixture.wav").use { input ->
                base.contentResolver.openOutputStream(fixture)!!.use(input::copyTo)
            }
            base.contentResolver.update(fixture, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "fixture"))
            scanner.setNetworkSources(listOf(source))
            withContext(Dispatchers.Main) { repository.start(); repository.onPermissionChanged(true) }
            assertTrue("Network listing never started", withContext(Dispatchers.IO) { entered.await(20, TimeUnit.SECONDS) })
            val localId = ContentUris.parseId(fixture)
            val snapshot = withTimeout(10_000) {
                repository.contentState.first { localId in it.playbackEvidence.verifiedSongIds }
            }
            assertTrue(snapshot.songs.any { it.id == localId })
            assertFalse(snapshot.playbackEvidence.absenceAuthoritative)
            assertTrue("The network listing should still be blocked", releaseListing.count == 1L)
        } finally {
            releaseListing.countDown()
            withContext(Dispatchers.Main) { repository.release() }
            scope.cancel()
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
            base.contentResolver.delete(fixture, null, null)
            directory.deleteRecursively()
        }
    }
}
