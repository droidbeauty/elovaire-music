package elovaire.music.droidbeauty.app.core

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.NetworkType
import androidx.work.WorkManager
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.OfflineCollectionWork
import elovaire.music.droidbeauty.app.data.library.network.OfflineDownloadWork
import elovaire.music.droidbeauty.app.data.library.network.OfflineMediaIdentity
import elovaire.music.droidbeauty.app.domain.model.Song
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineCollectionQueueInstrumentedTest {
    @Test
    fun collectionPersistsDistinctRemoteMembershipAndUsesOneUnmeteredWorker(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        val sourceId = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(sourceId, "NAS", NetworkLibraryProtocol.WebDav,
            "https://missing.invalid", "", "user", "test-$sourceId")
        val ownerId = UUID.randomUUID().mostSignificantBits
        val ownerText = ownerId.toString()
        val container = withContext(Dispatchers.Main) { context.container }
        val library = container.libraryActionDependencies
        val database = ElovaireDatabase.create(context)
        val dao = database.offlineDownloadDao()
        val manager = WorkManager.getInstance(context)
        val workName = OfflineCollectionWork.uniqueName("playlist", ownerText)
        val firstKey = OfflineMediaIdentity.itemKey(source, "first.flac")
        val secondKey = OfflineMediaIdentity.itemKey(source, "second.flac")
        try {
            library.saveNetworkSource(source, NetworkCredentials("user", "test-secret"))
            withTimeout(20_000) { library.networkSources.first { values -> values.any { it.id == sourceId } } }
            val first = song(101, NetworkResourceUri.create(sourceId, "first.flac"))
            val second = song(102, NetworkResourceUri.create(sourceId, "second.flac"))
            val missing = song(104, NetworkResourceUri.create(UUID.randomUUID().toString(), "missing.flac"))
            val failure = runCatching { container.queueOfflineCollection("playlist", ownerId, listOf(first, missing)) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertEquals(null, dao.media(firstKey))
            val local = song(103, Uri.parse("content://test/local"))
            assertEquals(2, container.queueOfflineCollection("playlist", ownerId, listOf(first, second, first, local)))
            assertEquals(1, dao.pinCount(firstKey))
            assertEquals(1, dao.pinCount(secondKey))
            assertEquals(NetworkType.UNMETERED, OfflineCollectionWork.request("playlist", ownerText).workSpec.constraints.requiredNetworkType)
            assertTrue(manager.getWorkInfosForUniqueWork(workName).get().isNotEmpty())
            for (key in listOf(firstKey, secondKey)) {
                val requestId = checkNotNull(dao.download(key)).requestId
                assertTrue(manager.getWorkInfosForUniqueWork(OfflineDownloadWork.uniqueName(key, requestId)).get().isEmpty())
            }
        } finally {
            manager.cancelUniqueWork(workName).result.get()
            library.removeNetworkSource(source)
            withTimeout(20_000) { library.networkSources.first { values -> values.none { it.id == sourceId } } }
            withTimeout(20_000) { while (dao.media(firstKey) != null || dao.media(secondKey) != null) delay(100) }
            database.close()
        }
    }

    private fun song(id: Long, uri: Uri) = Song(
        id = id, title = "Track", isExplicit = false, artist = "Artist", album = "Album", releaseYear = null,
        genre = "", audioFormat = "FLAC", audioQuality = null, fileName = "song.flac", albumId = 1,
        durationMs = 1000, trackNumber = 1, discNumber = 1, dateAddedSeconds = 1, uri = uri, artUri = null,
    )
}
