package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.db.NetworkInventoryDao
import elovaire.music.droidbeauty.app.data.library.db.ServerLibraryTrackEntity
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType

@RunWith(AndroidJUnit4::class)
class ServerContinuationInstrumentedTest {
    @Test
    fun continuationsPublishEveryStoredTrack(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "test-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val dao = database.networkInventoryDao()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val offset = request.url.queryParameter("songOffset")?.toInt()
            val payload = if (offset == null) "{}" else
                """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"t$offset","title":"New $offset","coverArt":"cover"}]}}}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (offset == null) 404 else 200)
                .message("fixture").body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val backend = OpenSubsonicMusicSource(OpenSubsonicClient(source.server, "user", "secret", http))
        var rows = 0
        var queryNs = 0L
        lateinit var waiter: Deferred<Long>
        val measured = object : NetworkInventoryDao by dao {
            override suspend fun serverLibraryTracks(sourceId: String, sourceScope: String): List<ServerLibraryTrackEntity> {
                // Queue a same-source command exactly where the full catalog read begins.
                waiter = async(start = CoroutineStart.UNDISPATCHED) {
                    val queued = System.nanoTime()
                    OfflineItemCoordination.withSource(sourceId) { System.nanoTime() - queued }
                }
                val start = System.nanoTime()
                return dao.serverLibraryTracks(sourceId, sourceScope).also {
                    queryNs += System.nanoTime() - start
                    rows += it.size
                }
            }
        }
        val scanner = NetworkLibraryScanner(context, registry, NetworkInventoryStore(context, measured),
            serverSourceProvider = { _, _ -> backend })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val scope = serverInventoryScope(source)
            var stored = 0
            var offset = 0
            for (size in listOf(200, 1_000, 10_000)) {
                dao.upsertServerLibraryTracks((stored until size).map {
                    ServerLibraryTrackEntity(id, "t$it", scope, "album", "Old $it", "Artist", "Album", 1000, 1, "cover")
                })
                stored = size
                repeat(6) { sample ->
                    rows = 0
                    queryNs = 0
                    val start = System.nanoTime()
                    val result = scanner.scanWithStatus(listOf(source))
                    val elapsed = System.nanoTime() - start
                    val waitNs = waiter.await()
                    android.util.Log.i("ServerProjection", "$size $sample $rows $queryNs $waitNs $elapsed")
                    offset += 10
                    assertEquals(offset, dao.serverScanCheckpoint(id)?.offset)
                    assertEquals(setOf(id), result.continuationSourceIds)
                    assertFalse(result.isComplete)
                    assertEquals(size, result.songs.size)
                    assertEquals(size, result.sourceScopes.size)
                    assertEquals(offset, result.songs.count { it.title.startsWith("New ") })
                    val retained = result.songs.single { it.title == "Old ${size - 1}" }
                    assertEquals("t${size - 1}", NetworkResourceUri.itemId(retained.uri))
                    assertEquals(scope, result.songs.first().artUri?.let(ServerArtworkUri::parse)?.sourceScope)
                }
            }
        } finally {
            backend.close()
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

}
