package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

internal data class OpenSubsonicAlbum(val id: String, val name: String)

internal data class OpenSubsonicTrack(
    val id: String,
    val title: String,
    val album: String?,
    val artist: String?,
    val durationMs: Long?,
    val trackNumber: Int?,
    val coverArtId: String?,
)

/** Album pagination has no snapshot token, so a walk cannot establish that absent items were removed. */
internal class OpenSubsonicClient(
    server: String,
    private val username: String,
    private val password: String,
    httpClient: OkHttpClient = OkHttpClient(),
) {
    private val base: HttpUrl = (server.toHttpUrlOrNull() ?: throw IOException("Invalid OpenSubsonic server"))
        .also {
            if (it.scheme != "https" || it.username.isNotEmpty() || it.password.isNotEmpty() ||
                it.query != null || it.fragment != null
            ) throw IOException("Invalid OpenSubsonic server")
        }
    private val client = httpClient.newBuilder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val random = SecureRandom()

    init { require(username.isNotBlank()) }

    fun ping() { json("ping") }

    fun albums(offset: Int, limit: Int): List<OpenSubsonicAlbum> {
        require(offset >= 0 && limit in 1..500)
        val response = json("getAlbumList2", "type" to "alphabeticalByName",
            "offset" to offset.toString(), "size" to limit.toString())
        return parseJson {
            val albums = response.getJSONObject("albumList2").optJSONArray("album") ?: return@parseJson emptyList()
            if (albums.length() > limit) throw IOException("Invalid OpenSubsonic album page")
            (0 until albums.length()).map { index ->
                val album = albums.getJSONObject(index)
                val id = album.getString("id")
                if (!validOpenSubsonicId(id)) throw IOException("Invalid OpenSubsonic album ID")
                OpenSubsonicAlbum(id, album.optString("name", ""))
            }
        }
    }

    fun tracks(albumId: String): List<OpenSubsonicTrack> {
        require(validOpenSubsonicId(albumId))
        val response = json("getAlbum", "id" to albumId)
        return parseJson {
            val songs = response.getJSONObject("album").optJSONArray("song") ?: return@parseJson emptyList()
            if (songs.length() > MAX_TRACKS_PER_ALBUM) throw IOException("OpenSubsonic album is too large")
            (0 until songs.length()).map { index ->
                val song = songs.getJSONObject(index)
                val id = song.getString("id")
                if (!validOpenSubsonicId(id)) throw IOException("Invalid OpenSubsonic track ID")
                val seconds = song.optLong("duration", -1L)
                val number = song.optInt("track", -1)
                OpenSubsonicTrack(
                    id = id,
                    title = song.optString("title", ""),
                    album = song.optionalString("album"),
                    artist = song.optionalString("artist"),
                    durationMs = seconds.takeIf { it in 0..Long.MAX_VALUE / 1000 }?.times(1000),
                    trackNumber = number.takeIf { it > 0 },
                    coverArtId = song.optionalString("coverArt")?.takeIf(::validOpenSubsonicId),
                )
            }
        }
    }

    fun openOriginal(
        trackId: String,
        position: Long,
        length: Long,
        expected: ServerOriginalRevision? = null,
    ): ServerOriginalRead {
        require(validOpenSubsonicId(trackId))
        val request = Request.Builder().url(url("stream", "id" to trackId, "format" to "raw", "maxBitRate" to "0"))
        return openServerOriginal(client, request, position, length, expected)
    }

    private fun json(endpoint: String, vararg parameters: Pair<String, String>): JSONObject {
        val request = Request.Builder().url(url(endpoint, *parameters)).header("Accept-Encoding", "identity").build()
        // The baseline protocol places salted authentication in the URL. Do not retain URL-bearing
        // transport exceptions or response bodies in errors that could reach logs or the UI.
        val response = try {
            client.newCall(request).execute()
        } catch (_: SocketTimeoutException) {
            throw SocketTimeoutException("OpenSubsonic request timed out")
        } catch (_: InterruptedIOException) {
            throw InterruptedIOException("OpenSubsonic request interrupted")
        } catch (_: IOException) {
            throw IOException("OpenSubsonic connection failed")
        }
        return response.use {
            if (!it.isSuccessful) throw IOException("OpenSubsonic request failed with HTTP ${it.code}")
            val body = it.body ?: throw IOException("OpenSubsonic response is empty")
            if (body.contentLength() > MAX_JSON_BYTES) throw IOException("OpenSubsonic response is too large")
            val source = body.source()
            source.request(MAX_JSON_BYTES + 1)
            if (source.buffer.size > MAX_JSON_BYTES) throw IOException("OpenSubsonic response is too large")
            parseJson {
                val envelope = JSONObject(source.readUtf8()).getJSONObject("subsonic-response")
                if (envelope.getString("status") != "ok") throw IOException("OpenSubsonic server rejected the request")
                envelope
            }
        }
    }

    private fun url(endpoint: String, vararg parameters: Pair<String, String>): HttpUrl {
        val salt = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val token = MessageDigest.getInstance("MD5").digest((password + salt).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val builder = base.newBuilder()
        if (!base.encodedPath.endsWith('/')) builder.addPathSegment("")
        builder.addPathSegment("rest").addPathSegment("$endpoint.view")
            .addQueryParameter("u", username).addQueryParameter("t", token).addQueryParameter("s", salt)
            .addQueryParameter("v", "1.16.1").addQueryParameter("c", "Elovaire").addQueryParameter("f", "json")
        parameters.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private inline fun <T> parseJson(block: () -> T): T = try {
        block()
    } catch (_: JSONException) {
        throw IOException("Invalid OpenSubsonic response")
    }

    private fun JSONObject.optionalString(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private companion object {
        const val MAX_JSON_BYTES = 4L * 1024 * 1024
        const val MAX_TRACKS_PER_ALBUM = 10_000
    }
}

private fun validOpenSubsonicId(value: String) = value.isNotBlank() && value.length <= 2048 &&
    value.none(Char::isISOControl)
