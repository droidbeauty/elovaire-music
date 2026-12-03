package elovaire.music.droidbeauty.app.data.library.network

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.quality.SharedPreferencesSnapshot
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventorySourceEntity
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkSourceMutationJournalTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferences = context.getSharedPreferences("network_source_mutations_v1", 0)
    private var originalPreferences: SharedPreferencesSnapshot? = null

    @Before
    fun setUp() {
        originalPreferences = SharedPreferencesSnapshot.capture(preferences)
        check(preferences.edit().clear().commit())
    }

    @After
    fun tearDown() {
        originalPreferences?.restore(preferences)
        originalPreferences = null
    }

    @Test
    fun recoveryInvalidatesInventoryAfterAccountChangeAtSameLocation(): Unit = runBlocking {
        val id = UUID.randomUUID().toString()
        val old = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "old-user", "old-$id")
        val current = old.copy(username = "new-user", credentialKey = "new-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val journal = NetworkSourceMutationJournal(context)
        try {
            sources.upsert(current)
            credentials.put(id, old.credentialKey, NetworkCredentials("old-user", "secret"))
            credentials.put(id, current.credentialKey, NetworkCredentials("new-user", "secret"))
            val fingerprint = NetworkSourceIdentity.locationFingerprint(old)
            database.networkInventoryDao().upsertNetworkInventorySource(NetworkInventorySourceEntity(id, 1, 123, "Available", fingerprint))
            journal.prepareSave(id, old.credentialKey, current.credentialKey, fingerprint,
                NetworkSourceIdentity.locationFingerprint(current), NetworkSourceIdentity.configurationFingerprint(current))
            journal.recover(sources, credentials, NetworkInventoryStore(context, database.networkInventoryDao()))
            assertNull(database.networkInventoryDao().networkInventorySource(id))
            assertTrue(journal.pending().isEmpty())
        } finally {
            sources.remove(id)
            credentials.remove(old.credentialKey)
            credentials.remove(current.credentialKey)
            database.close()
        }
    }

    @Test
    fun fullJournalRejectsNewMutationWithoutDroppingExistingMarkers() {
        val journal = NetworkSourceMutationJournal(context)
        repeat(32) { index ->
            journal.prepareSave(
                sourceId = "source-$index",
                previousCredentialKey = null,
                newCredentialKey = "credential-$index",
                previousLocationFingerprint = null,
                newLocationFingerprint = "location-$index",
            )
        }

        assertThrows(IllegalStateException::class.java) {
            journal.prepareSave(
                sourceId = "source-over-capacity",
                previousCredentialKey = null,
                newCredentialKey = "credential-over-capacity",
                previousLocationFingerprint = null,
                newLocationFingerprint = "location-over-capacity",
            )
        }
        assertEquals(32, journal.pending().size)
    }

    @Test
    fun malformedJournalDoesNotMasqueradeAsNoPendingMutations() {
        assertTrue(preferences.edit().putString("markers", "not-json").commit())

        assertThrows(NetworkSourceMutationJournalCorruptionException::class.java) {
            NetworkSourceMutationJournal(context).pending()
        }
    }

    @Test
    fun unknownMarkerPhaseIsRejectedInsteadOfBeingSkipped() {
        assertTrue(
            preferences.edit().putString(
                "markers",
                "[{\"sourceId\":\"source\",\"kind\":\"Save\",\"phase\":\"future\"}]",
            ).commit(),
        )

        assertThrows(NetworkSourceMutationJournalCorruptionException::class.java) {
            NetworkSourceMutationJournal(context).pending()
        }
    }

    @Test
    fun recoveryHoldsCacheGuardUntilRemovalIsDurable(): Unit = runBlocking {
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val journal = NetworkSourceMutationJournal(context)
        val events = mutableListOf<String>()
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            journal.prepareRemove(source)
            journal.recover(
                sourceStore = sources,
                credentialStore = credentials,
                inventoryStore = NetworkInventoryStore(context, database.networkInventoryDao()),
                beginCacheMutation = { sourceId ->
                    assertEquals(id, sourceId)
                    assertTrue(sources.sources.value.any { it.id == id })
                    events += "begin"
                    java.io.Closeable {
                        assertTrue(sources.sources.value.none { it.id == id })
                        assertTrue(journal.pending().none { it.sourceId == id })
                        events += "end"
                    }
                },
            )
            assertEquals(listOf("begin", "end"), events)
        } finally {
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }
}
