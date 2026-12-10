package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StructuredSourceCredentialIsolationTest {
    @Test
    fun changingServerWithNoNewSecretCannotPersistOrProbe() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "fixture-$id")
        val stored = NetworkCredentials("user", "", apiKey = "fixture-key")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val journal = NetworkSourceMutationJournal(context)
        val coordinator = NetworkSourceCoordinator(sources, { credentials }, { error("Unexpected probe") },
            NetworkInventoryStore(context, database.networkInventoryDao()), journal)
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, stored)
            val result = runCatching { coordinator.save(source.copy(server = "https://other.example"), NetworkCredentials("user", "")) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertEquals(source, sources.sources.value.first { it.id == id })
            assertEquals(NetworkCredentialReadResult.Available(stored), credentials.read(id, source.credentialKey))
            assertTrue(journal.pending().none { it.sourceId == id })
        } finally {
            journal.clear(id)
            sources.remove(id)
            credentials.remove(source.credentialKey)
            database.close()
        }
    }
}
