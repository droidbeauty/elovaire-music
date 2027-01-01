package elovaire.music.droidbeauty.app.ui.screens.playlists

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.uiautomator.UiDevice
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import elovaire.music.droidbeauty.app.core.ServerPlaylistActions
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.RemotePlaylistSummary
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistItem
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistListing
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistPreview
import elovaire.music.droidbeauty.app.data.library.network.ServerPlaylistReader
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.OpenSubsonicClient
import elovaire.music.droidbeauty.app.data.library.network.OpenSubsonicMusicSource
import elovaire.music.droidbeauty.app.data.library.network.NetworkSourceIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.data.library.network.serverSongIdentityScope
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.settings.PlaylistMutationResult
import elovaire.music.droidbeauty.app.data.settings.RoomUserDataStore
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.ui.screens.ServerPlaylistImportDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType

@RunWith(AndroidJUnit4::class)
class ServerPlaylistImportComposeTest {
    @get:Rule val composeRule = createAndroidComposeRule<PlaylistTestActivity>()
    private val source = NetworkLibrarySource("source", "Music server", NetworkLibraryProtocol.OpenSubsonic,
        "https://server.example", "", "user", "key")
    private val summary = RemotePlaylistSummary("list", "Server mix", 3)
    private val listing = ServerPlaylistListing(source, 1, 1, 1, listOf(summary))

    @Test
    fun unresolvedEntriesAreShownAndCannotBeImported() {
        val actions = FakeActions(listOf(ServerPlaylistItem.Resolved(1), ServerPlaylistItem.Unresolved("missing", "Missing track"),
            ServerPlaylistItem.Resolved(1)))
        show(actions)
        composeRule.onNodeWithText("Music server").performClick()
        composeRule.onNodeWithText("Server mix").performClick()
        composeRule.onNodeWithText("Missing track").assertIsDisplayed()
        composeRule.onNodeWithText("Import").assertIsNotEnabled()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        // The review and the listing both contain the playlist title.
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Missing track").fetchSemanticsNodes().isEmpty() }
        composeRule.onNodeWithText("Server mix").assertIsDisplayed()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Music server").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Music server").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, actions.importCount) }
    }

    @Test
    fun completePlaylistRequiresAnExplicitImport() {
        val actions = FakeActions(listOf(ServerPlaylistItem.Resolved(1), ServerPlaylistItem.Resolved(2), ServerPlaylistItem.Resolved(1)))
        var dismissed = false
        show(actions) { dismissed = true }
        composeRule.onNodeWithText("Music server").performClick()
        composeRule.onNodeWithText("Server mix").performClick()
        composeRule.runOnIdle { assertEquals(0, actions.importCount) }
        composeRule.onNodeWithText("Import").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { dismissed }
        composeRule.runOnIdle { assertEquals(1, actions.importCount) }
    }

    @Test
    fun nativeServerPlaylistCanBeImportedThroughTheDialog() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val id = UUID.randomUUID().toString()
        val remote = source.copy(id = id, credentialKey = "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val database = Room.inMemoryDatabaseBuilder(context, ElovaireDatabase::class.java).build()
        val store = RoomUserDataStore(context, database.userDataDao(), object : AppClock {
            override fun wallTimeMs() = 1_000L
            override fun elapsedTimeMs() = 500L
        })
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = when (request.url.encodedPath.substringAfterLast('/')) {
                "getOpenSubsonicExtensions.view" -> null
                "getPlaylists.view" -> """{"subsonic-response":{"status":"ok","playlists":{"playlist":[{"id":"list","name":"Server mix","songCount":3}]}}}"""
                "getPlaylist.view" -> """{"subsonic-response":{"status":"ok","playlist":{"id":"list","name":"Server mix","songCount":3,"entry":[{"id":"a"},{"id":"b"},{"id":"a"}]}}}"""
                else -> error("Unexpected fixture request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (payload == null) 404 else 200)
                .message("fixture").body((payload ?: "{}").toResponseBody("application/json".toMediaType())).build()
        }.build()
        val backend = OpenSubsonicMusicSource(OpenSubsonicClient(remote.server, "user", "secret", http))
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> backend })
        val reader = ServerPlaylistReader(registry)
        val actions = object : ServerPlaylistActions {
            override suspend fun list(sourceId: String) = reader.list(sourceId)
            override suspend fun preview(listing: ServerPlaylistListing, playlistId: String, songs: List<Song>) =
                reader.preview(listing, playlistId, songs)
            override suspend fun import(preview: ServerPlaylistPreview) = reader.import(preview, store)
        }
        fun song(item: String): Song {
            val songId = NetworkSourceIdentity.songId(serverSongIdentityScope(remote), "", "server-track:$item")
            return Song(songId, item, false, "Artist", "Album", null, "", "mp3", null, item,
                1L, 1_000L, 1, 1, 0L, uri = NetworkResourceUri.createItem(remote.id, item), artUri = null)
        }
        val first = song("a")
        val second = song("b")
        try {
            sources.upsert(remote)
            credentials.put(id, remote.credentialKey, NetworkCredentials("user", "secret"))
            var dismissed = false
            composeRule.setContent {
                MaterialTheme {
                    ServerPlaylistImportDialog(AppLanguage.English, listOf(remote), listOf(first, second), actions) { dismissed = true }
                }
            }
            composeRule.onNodeWithText("Music server").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) { runCatching { composeRule.onNodeWithText("Server mix").fetchSemanticsNode(); true }.getOrDefault(false) }
            composeRule.onNodeWithText("Server mix").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) { runCatching { composeRule.onNodeWithText("Import").fetchSemanticsNode(); true }.getOrDefault(false) }
            composeRule.onNodeWithText("Import").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) { dismissed }
            assertEquals(listOf(first.id, second.id, first.id), database.userDataDao().playlistEntries().map { it.songId })
        } finally {
            val drained = CompletableDeferred<Unit>()
            store.release { drained.complete(Unit) }
            withTimeout(10_000) { drained.await() }
            registry.release()
            database.close()
            sources.remove(id)
            credentials.remove(remote.credentialKey)
        }
    }

    private fun show(actions: ServerPlaylistActions, onDismiss: () -> Unit = {}) {
        composeRule.setContent {
            MaterialTheme {
                ServerPlaylistImportDialog(AppLanguage.English, listOf(source), emptyList(), actions, onDismiss)
            }
        }
    }

    private inner class FakeActions(private val entries: List<ServerPlaylistItem>) : ServerPlaylistActions {
        var importCount = 0
        override suspend fun list(sourceId: String) = listing
        override suspend fun preview(listing: ServerPlaylistListing, playlistId: String, songs: List<Song>) =
            ServerPlaylistPreview(listing, summary, entries)
        override suspend fun import(preview: ServerPlaylistPreview): PlaylistMutationResult {
            importCount++
            return PlaylistMutationResult.Success(changed = true)
        }
    }
}
