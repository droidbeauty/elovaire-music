package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkGradientCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.ResponseBody
import okhttp3.MediaType
import okio.BufferedSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerArtworkInstrumentedTest {
    @Test
    fun clientsRequestAuthenticatedArtworkAndRejectNonImages() {
        val image = byteArrayOf(1, 2, 3)
        var imageResponse = true
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            when (request.url.encodedPath) {
                "/rest/getOpenSubsonicExtensions.view" -> response(chain.request(), 404, byteArrayOf(), "application/json")
                "/rest/getCoverArt.view" -> {
                    assertEquals("cover/opaque", request.url.queryParameter("id"))
                    assertEquals("384", request.url.queryParameter("size"))
                    assertEquals("user", request.url.queryParameter("u"))
                    response(request, 200, image, if (imageResponse) "image/png" else "text/xml")
                }
                "/Items/album/Images/Primary" -> {
                    assertEquals("384", request.url.queryParameter("maxWidth"))
                    assertEquals("384", request.url.queryParameter("maxHeight"))
                    assertTrue(request.header("Authorization")!!.contains("Token=\"token\""))
                    response(request, 200, image, "image/jpeg")
                }
                else -> throw IOException("Unexpected fixture request")
            }
        }.build()
        OpenSubsonicClient("https://server.example", "user", "secret", http).use { client ->
            assertArrayEquals(image, client.artwork("cover/opaque", 384))
            imageResponse = false
            assertThrows(IOException::class.java) { client.artwork("cover/opaque", 384) }
        }
        JellyfinClient("https://server.example", "device", http).use { client ->
            assertArrayEquals(image, client.artwork(JellyfinSession("user", "token"), "album", 384))
        }
    }

    @Test
    fun oversizedArtworkIsRejectedBeforeReadingItsBody() {
        val body = object : ResponseBody() {
            override fun contentType(): MediaType = "image/png".toMediaType()
            override fun contentLength(): Long = 8L * 1024 * 1024 + 1
            override fun source(): BufferedSource = throw AssertionError("Oversized body must not be read")
        }
        val request = okhttp3.Request.Builder().url("https://server.example/art").build()
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
            .message("fixture").body(body).build()
        assertThrows(IOException::class.java) { readServerArtwork(response) }
    }

    @Test
    fun artworkIdentityAndCacheFollowSourceAndCredentials(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key-$id")
        val sources = NetworkLibrarySourceStore(context)
        val credentials = NetworkCredentialStore(context)
        val backend = object : RemoteMusicSource {
            override fun probe() = Unit
            override suspend fun visitTracks(visit: suspend (List<RemoteMusicTrack>) -> Unit) = Unit
            override fun openOriginal(itemId: String, position: Long, length: Long, expected: ServerOriginalRevision?,
                purpose: NetworkReadPurpose): ServerOriginalRead = throw IOException("Not used")
            override fun artwork(itemId: String, size: Int) = "$itemId:$size".toByteArray()
        }
        val registry = NetworkFileSystemRegistry(sources, credentials, emptyMap(), serverSourceProvider = { _, _ -> backend })
        try {
            sources.upsert(source)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "secret"))
            val uri = ServerArtworkUri.create(source, registry.sourceGeneration(id), registry.credentialGeneration(source), "cover/id", 1)
            val reference = requireNotNull(ServerArtworkUri.parse(uri))
            assertEquals("cover/id", reference.artworkId)
            assertFalse(uri.toString().contains("secret"))
            assertNull(ServerArtworkUri.parse(uri.buildUpon().appendQueryParameter("artwork", "other").build()))
            assertArrayEquals("cover/id:384".toByteArray(), registry.serverArtworkBlocking(reference, 384))
            val key = requireNotNull(artworkRequestKey(uri, 384, ArtworkPurpose.UiLarge)).cacheKey
            ArtworkBitmapCache.put(key, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
            val gradientKey = "$key|gradient|fixture"
            ArtworkGradientCache.putGradient(gradientKey, listOf(1, 2))
            val revision = ArtworkGradientCache.invalidationRevision.value
            registry.invalidate(id)
            assertNull(ArtworkBitmapCache[key])
            assertNull(ArtworkGradientCache.gradient(gradientKey))
            assertTrue(ArtworkGradientCache.invalidationRevision.value > revision)
            credentials.put(id, source.credentialKey, NetworkCredentials("user", "new secret"))
            assertFalse(registry.isCurrentServerArtwork(reference))
            assertThrows(IOException::class.java) { registry.serverArtworkBlocking(reference, 384) }
        } finally {
            registry.release()
            sources.remove(id)
            credentials.remove(source.credentialKey)
        }
    }

    private fun response(request: okhttp3.Request, code: Int, bytes: ByteArray, type: String): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(bytes.toResponseBody(type.toMediaType())).build()
}
