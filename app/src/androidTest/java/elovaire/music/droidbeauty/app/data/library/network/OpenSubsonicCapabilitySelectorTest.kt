package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import java.util.UUID
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenSubsonicCapabilitySelectorTest {
    @Test fun probesExtensionsWithoutCredentialsAndRequiresTheAdvertisedVersion() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sources = NetworkLibrarySourceStore(context)
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "actual-user", "fixture-$id")
        val registry = NetworkFileSystemRegistry(sources, NetworkCredentialStore(context), emptyMap())
        var mutateSource = false
        var version = 1
        var accountName = "actual-user"
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val request = chain.request()
            assertNull(request.url.queryParameter("u"))
            assertNull(request.url.queryParameter("p"))
            val body = when (request.url.encodedPath) {
                "/rest/getOpenSubsonicExtensions.view" -> {
                    assertNull(request.url.queryParameter("apiKey"))
                    """{"subsonic-response":{"status":"ok","openSubsonicExtensions":[{"name":"apiKeyAuthentication","versions":[$version]}]}}"""
                }
                "/rest/tokenInfo.view" -> {
                    assertEquals("fixture-key", request.url.queryParameter("apiKey"))
                    if (mutateSource) runBlocking { sources.upsert(source.copy(server = "https://other.example")) }
                    """{"subsonic-response":{"status":"ok","tokenInfo":{"username":"$accountName"}}}"""
                }
                else -> error("Unexpected request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        try {
            sources.upsert(source)
            val selector = OpenSubsonicCapabilitySelector(registry,
                clientFactory = { server -> OpenSubsonicClient(server, "probe", "", http) },
                apiKeyClientFactory = { server, key -> OpenSubsonicClient(server, "", "", http, key) })
            assertTrue(selector.supportsApiKey("https://server.example"))
            version = 2
            assertFalse(selector.supportsApiKey("https://server.example"))
            assertEquals(2, calls)
            version = 1
            assertEquals("actual-user", selector.resolveApiKeyAccount(id, "https://server.example", "fixture-key", ""))
            assertTrue(runCatching {
                selector.resolveApiKeyAccount(id, "https://server.example", "fixture-key", "another-user")
            }.exceptionOrNull() is NetworkRemoteIoException)
            accountName = " actual-user "
            assertTrue(runCatching {
                selector.resolveApiKeyAccount(id, "https://server.example", "fixture-key", "")
            }.exceptionOrNull() is java.io.IOException)
            assertEquals(8, calls)
            accountName = "actual-user"
            mutateSource = true
            assertTrue(runCatching {
                selector.resolveApiKeyAccount(id, "https://server.example", "fixture-key", "")
            }.exceptionOrNull() is NetworkScanSupersededException)
        } finally { registry.release(); sources.remove(id) }
    }
}
