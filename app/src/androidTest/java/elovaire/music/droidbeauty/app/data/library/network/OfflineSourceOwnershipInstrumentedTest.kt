package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity
import elovaire.music.droidbeauty.app.data.library.db.OfflinePinEntity
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineSourceOwnershipInstrumentedTest {
    @Test
    fun accountChangeAndSourceRemovalAffectOnlyObsoleteOwnership(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val old = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "old", "old-$id")
        val replacement = old.copy(username = "new", credentialKey = "new-$id")
        val other = old.copy(id = UUID.randomUUID().toString(), credentialKey = "other-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.offlineDownloadDao()
        val journal = NetworkSourceMutationJournal(context)
        val filesystem = object : NetworkFileSystem {
            override fun probeBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials) = NetworkProbeResult(NetworkAvailability.Available)
            override fun listBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, maxEntries: Int, maxDepth: Int) =
                NetworkListingResult.Complete(emptyList())
            override fun openBlocking(source: NetworkLibrarySource, credentials: NetworkCredentials, path: String, position: Long, length: Long) =
                NetworkReadHandle(ByteArrayInputStream(byteArrayOf()), 0L) { }
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, mapOf(NetworkLibraryProtocol.Smb to filesystem))
        val coordinator = NetworkSourceCoordinator(sources, { credentials }, { registry },
            NetworkInventoryStore(context, database.networkInventoryDao()), journal,
            reconcileOfflineOwnership = { sourceId, source ->
                dao.removeObsoleteSourcePins(sourceId, source?.let(OfflineMediaIdentity::sourceScope))
            })
        suspend fun seed(source: NetworkLibrarySource): String {
            val key = OfflineMediaIdentity.itemKey(source, "song.flac")
            dao.enqueue(OfflineMediaEntity(key, source.id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "test"), UUID.randomUUID().toString())
            return key
        }
        try {
            sources.upsert(old)
            credentials.put(id, old.credentialKey, NetworkCredentials("old", "secret"))
            val oldKey = seed(old)
            val newKey = seed(replacement)
            val otherKey = seed(other)
            coordinator.save(replacement, NetworkCredentials("new", "secret"))
            assertEquals("Removing", dao.download(oldKey)?.state)
            assertEquals(0, dao.pinCount(oldKey))
            assertEquals(1, dao.pinCount(newKey))
            assertEquals(1, dao.pinCount(otherKey))
            assertTrue(journal.pending().none { it.sourceId == id })
            coordinator.save(replacement.copy(name = "Renamed"), NetworkCredentials("new", "secret"))
            assertEquals(1, dao.pinCount(newKey))
            coordinator.remove(replacement)
            assertEquals("Removing", dao.download(newKey)?.state)
            assertEquals(0, dao.pinCount(newKey))
            assertEquals(1, dao.pinCount(otherKey))
        } finally {
            registry.release()
            journal.clear(id)
            sources.remove(id)
            credentials.remove(old.credentialKey)
            credentials.remove(replacement.credentialKey)
            database.close()
        }
    }

    @Test
    fun interruptedCleanupKeepsJournalForIdempotentRecovery(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.offlineDownloadDao()
        val journal = NetworkSourceMutationJournal(context)
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        val inventory = NetworkInventoryStore(context, database.networkInventoryDao())
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "test"), "request")
            journal.prepareRemove(source)
            var failed = false
            try {
                journal.recover(sources, credentials, inventory, reconcileOfflineOwnership = { sourceId, current ->
                    dao.removeObsoleteSourcePins(sourceId, current?.let(OfflineMediaIdentity::sourceScope))
                    throw IOException("simulated interruption")
                })
            } catch (_: IOException) { failed = true }
            assertTrue(failed)
            assertTrue(journal.pending().any { it.sourceId == id })
            assertEquals("Removing", dao.download(key)?.state)
            journal.recover(sources, credentials, inventory, reconcileOfflineOwnership = { sourceId, current ->
                assertEquals(1, dao.removeObsoleteSourcePins(sourceId, current?.let(OfflineMediaIdentity::sourceScope)))
            })
            assertTrue(journal.pending().none { it.sourceId == id })
            assertEquals(0, dao.pinCount(key))
        } finally {
            journal.clear(id)
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }
    @Test
    fun rolledBackSaveDoesNotRemovePriorAccountPins(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "old", "old-$id")
        val changed = source.copy(username = "new", credentialKey = "new-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.offlineDownloadDao()
        val journal = NetworkSourceMutationJournal(context)
        val key = OfflineMediaIdentity.itemKey(source, "song.flac")
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("old", "secret"))
            credentials.put(id, changed.credentialKey, NetworkCredentials("new", "secret"))
            dao.enqueue(OfflineMediaEntity(key, id, OfflineMediaIdentity.sourceScope(source), "song.flac", 123),
                OfflinePinEntity(key, "track", "test"), "request")
            journal.prepareSave(id, source.credentialKey, changed.credentialKey,
                NetworkSourceIdentity.locationFingerprint(source), NetworkSourceIdentity.locationFingerprint(changed),
                NetworkSourceIdentity.configurationFingerprint(changed))
            var invoked = false
            journal.recover(sources, credentials, NetworkInventoryStore(context, database.networkInventoryDao()),
                reconcileOfflineOwnership = { _, _ -> invoked = true })
            assertTrue(!invoked)
            assertEquals(1, dao.pinCount(key))
            assertEquals("Queued", dao.download(key)?.state)
            assertTrue(journal.pending().none { it.sourceId == id })
        } finally {
            journal.clear(id)
            sources.remove(id)
            credentials.remove(source.credentialKey)
            credentials.remove(changed.credentialKey)
            database.close()
        }
    }

}
