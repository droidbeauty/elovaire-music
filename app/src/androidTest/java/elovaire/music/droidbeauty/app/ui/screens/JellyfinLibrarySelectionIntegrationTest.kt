package elovaire.music.droidbeauty.app.ui.screens

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.network.JellyfinClient
import elovaire.music.droidbeauty.app.data.library.network.JellyfinLibrarySelector
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JellyfinLibrarySelectionIntegrationTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun authenticatedLibraryChoiceReachesTheSourceSave() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Music server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/Users/AuthenticateByName" -> """{"AccessToken":"token","User":{"Id":"user-id"}}"""
                "/UserViews" -> """{"Items":[{"Id":"music-id","Name":"Music collection","CollectionType":"music"}]}"""
                else -> error("Unexpected fixture request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        val selector = JellyfinLibrarySelector(registry) { server, device -> JellyfinClient(server, device, http) }
        var saved: NetworkLibrarySource? = null
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            rule.setContent {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                        onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, _ -> saved = value },
                        onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                        onListJellyfinLibraries = selector::libraries)
                }
            }
            rule.onNodeWithText("Music server").performClick()
            rule.onNodeWithTag("network_source_continue").performClick()
            rule.onNodeWithTag("network_source_confirm").performClick()
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { rule.onNodeWithText("Music collection").fetchSemanticsNode(); true }.getOrDefault(false)
            }
            rule.onNodeWithText("Music collection").performClick()
            rule.runOnIdle { assertEquals(source.copy(serverLibraryId = "music-id"), saved) }
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }
}
