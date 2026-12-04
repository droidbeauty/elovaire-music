package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JellyfinLibrarySelectorTest {
    @Test
    fun listsMusicLibrariesAndRejectsChangedAccountsWithoutReusingSecrets() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        var requests = 0
        var changeSourceDuringListing = false
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/Users/AuthenticateByName" -> """{"AccessToken":"token","User":{"Id":"user-id"}}"""
                "/UserViews" -> {
                    if (changeSourceDuringListing) runBlocking { sources.upsert(source.copy(username = "other")) }
                    """{"Items":[{"Id":"music","Name":"Music","CollectionType":"music"},{"Id":"video","Name":"Video","CollectionType":"movies"}]}"""
                }
                else -> error("Unexpected fixture request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap())
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val selector = JellyfinLibrarySelector(registry) { server, device -> JellyfinClient(server, device, http) }
            assertEquals(listOf(JellyfinLibrary("music", "Music")), selector.libraries(id, source.server, source.username, ""))
            assertEquals(2, requests)
            assertTrue(runCatching { selector.libraries(id, "https://other.example", source.username, "") }.exceptionOrNull() is IOException)
            assertTrue(runCatching { selector.libraries(id, source.server, "other", "") }.exceptionOrNull() is IOException)
            assertEquals(2, requests)
            changeSourceDuringListing = true
            assertTrue(runCatching { selector.libraries(id, source.server, source.username, "secret") }.exceptionOrNull() is NetworkScanSupersededException)
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }
}
