package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.FormBody
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject

internal data class OpenSubsonicTrack(
    val id: String,
    val title: String,
    val album: String?,
    val artist: String?,
    val durationMs: Long?,
    val trackNumber: Int?,
    val coverArtId: String?,
    val albumId: String? = null,
    val isVideo: Boolean = false,
    val releaseYear: Int? = null,
    val genre: String? = null,
    val discNumber: Int? = null,
    val audioFormat: String? = null,
    val albumArtist: String? = null,
)

/** Search pagination has no snapshot token, so a walk cannot establish that absent items were removed. */
internal class OpenSubsonicClient(
    server: String,
    private val username: String,
    private val password: String,
    httpClient: OkHttpClient = OkHttpClient(),
    private val apiKey: String? = null,
) : java.io.Closeable {
    private val base: HttpUrl = (server.toHttpUrlOrNull() ?: throw IOException("Invalid OpenSubsonic server"))
        .also {
            if (it.scheme != "https" || it.username.isNotEmpty() || it.password.isNotEmpty() ||
                it.query != null || it.fragment != null
            ) throw IOException("Invalid OpenSubsonic server")
        }
    private val client = httpClient.newBuilder().dispatcher(Dispatcher()).connectionPool(ConnectionPool())
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val random = SecureRandom()
    private val closed = AtomicBoolean(false)
    private val activeReads = ServerReadTracker()
    private val capabilities by lazy(LazyThreadSafetyMode.SYNCHRONIZED, ::discoverCapabilities)

    init {
        require(username.isNotBlank() || !apiKey.isNullOrBlank())
        if (apiKey != null) require(apiKey.isNotBlank() && FormBody.Builder().add("apiKey", apiKey).build().encodedValue(0).length < 2048)
    }

    fun ping() { json("ping") }

    fun supportsApiKeyAuthentication(): Boolean = "apiKeyAuthentication" in capabilities

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        client.dispatcher.cancelAll()
        try { activeReads.close() } finally { client.connectionPool.evictAll() }
    }

    fun apiKeyAccount(): String {
        check(apiKey != null) { "An API key is required" }
        return parseJson {
            json("tokenInfo").getJSONObject("tokenInfo").getString("username")
                .takeIf { it.isNotBlank() && it == it.trim() && it.length <= 2048 && it.none(Char::isISOControl) }
                ?: throw IOException("Invalid OpenSubsonic account")
        }
    }

    fun playlists(): List<RemotePlaylistSummary> {
        val response = json("getPlaylists")
        return parseJson {
            val container = response.getJSONObject("playlists")
            if (!container.has("playlist") || container.isNull("playlist")) return@parseJson emptyList()
            val entries = container.getJSONArray("playlist")
            if (entries.length() > MAX_PLAYLISTS) throw IOException("OpenSubsonic playlist list is too large")
            val seen = HashSet<String>()
            (0 until entries.length()).map { index ->
                playlistSummary(entries.getJSONObject(index)).also {
                    if (!seen.add(it.id)) throw IOException("Duplicate OpenSubsonic playlist ID")
                }
            }
        }
    }

    fun playlist(id: String): RemotePlaylist {
        require(validOpenSubsonicId(id))
        val response = json("getPlaylist", "id" to id)
        return parseJson {
            val item = response.getJSONObject("playlist")
            val summary = playlistSummary(item)
            if (summary.id != id) throw IOException("OpenSubsonic playlist ID does not match the request")
            val entries = if (!item.has("entry") || item.isNull("entry")) emptyList() else {
                val values = item.getJSONArray("entry")
                if (values.length() > MAX_PLAYLIST_ENTRIES) throw IOException("OpenSubsonic playlist is too large")
                (0 until values.length()).map { index ->
                    val entry = values.getJSONObject(index)
                    val itemId = entry.serverId()
                    val type = entry.optionalString("type")
                    val mediaType = entry.optionalString("mediaType")
                    val title = entry.optionalString("title")?.takeIf { it.length <= 4096 && it.none(Char::isISOControl) }
                    RemotePlaylistEntry(itemId, !entry.optBoolean("isDir", false) && !entry.optBoolean("isVideo", false) &&
                        (type == null || type.equals("music", ignoreCase = true)) &&
                        (mediaType == null || mediaType.equals("song", ignoreCase = true)), title)
                }
            }
            if (entries.size != summary.songCount) throw IOException("Incomplete OpenSubsonic playlist")
            RemotePlaylist(summary, entries)
        }
    }

    private fun JSONObject.serverId(): String {
        val id = when (val value = opt("id")) {
            is String, is Int, is Long -> value.toString()
            else -> throw IOException("Invalid OpenSubsonic ID")
        }
        if (!validOpenSubsonicId(id)) throw IOException("Invalid OpenSubsonic ID")
        return id
    }

    private fun playlistSummary(item: JSONObject): RemotePlaylistSummary {
        val id = item.serverId()
        val name = item.opt("name") as? String ?: throw IOException("Invalid OpenSubsonic playlist name")
        val count = item.optString("songCount").toIntOrNull() ?: throw IOException("Invalid OpenSubsonic playlist size")
        if (name.isBlank() || name.length > 4096 || name.any(Char::isISOControl) ||
            count !in 0..MAX_PLAYLIST_ENTRIES) throw IOException("Invalid OpenSubsonic playlist")
        return RemotePlaylistSummary(id, name, count)
    }

    fun allTracks(offset: Int, limit: Int): List<OpenSubsonicTrack> {
        require(offset >= 0 && limit in 1..500)
        val response = json("search3", "query" to "", "artistCount" to "0", "albumCount" to "0",
            "songCount" to limit.toString(), "songOffset" to offset.toString())
        return parseJson {
            val result = response.getJSONObject("searchResult3")
            if (!result.has("song") || result.isNull("song")) return@parseJson emptyList()
            val songs = result.getJSONArray("song")
            if (songs.length() > limit) throw IOException("Invalid OpenSubsonic track page")
            (0 until songs.length()).map { parseTrack(songs.getJSONObject(it)) }
        }
    }

    private fun parseTrack(song: JSONObject): OpenSubsonicTrack {
        val id = song.serverId()
        val mediaType = song.optionalString("mediaType")
        if (song.optBoolean("isDir", false) || (mediaType != null && !mediaType.equals("song", ignoreCase = true))) {
            throw IOException("Invalid OpenSubsonic track type")
        }
        val seconds = song.optLong("duration", -1L)
        val number = song.optInt("track", -1)
        val genres = song.optJSONArray("genres")?.let { values ->
            (0 until values.length()).map { values.getJSONObject(it).getString("name") }
                .filter(String::isNotBlank).joinToString(", ").takeIf(String::isNotBlank)
        }
        return OpenSubsonicTrack(id, song.optString("title", ""), song.optionalString("album"),
            song.optionalString("displayArtist") ?: song.optionalString("artist"), seconds.takeIf { it in 0..Long.MAX_VALUE / 1000 }?.times(1000),
            number.takeIf { it > 0 }, song.optionalString("coverArt")?.takeIf(::validOpenSubsonicId),
            song.optionalString("albumId")?.takeIf(::validOpenSubsonicId),
            song.optBoolean("isVideo", false) || song.optString("type").equals("video", ignoreCase = true),
            song.optInt("year", 0).takeIf { it in 1..9999 }, genres ?: song.optionalString("genre"),
            song.optInt("discNumber", 0).takeIf { it > 0 }, song.optionalString("suffix"),
            song.optionalString("displayAlbumArtist") ?: (song.opt("albumArtist") as? String)?.takeIf(String::isNotBlank))
    }

    fun openOriginal(
        trackId: String,
        position: Long,
        length: Long,
        expected: ServerOriginalRevision? = null,
        download: Boolean = false,
    ): ServerOriginalRead {
        require(validOpenSubsonicId(trackId))
        val request = if (download) request("download", "id" to trackId)
            else request("stream", "id" to trackId, "format" to "raw", "maxBitRate" to "0")
        return activeReads.track(openServerOriginal(client, request, position, length, expected))
    }

    fun artwork(itemId: String, size: Int): ByteArray {
        require(validOpenSubsonicId(itemId) && size in 1..1024)
        val response = execute(request("getCoverArt", "id" to itemId, "size" to size.toString())
            .header("Accept-Encoding", "identity").build())
        return activeReads.trackResource(response).use { readServerArtwork(response) }
    }

    private fun json(endpoint: String, vararg parameters: Pair<String, String>): JSONObject {
        val request = request(endpoint, *parameters).header("Accept-Encoding", "identity").build()
        // The baseline protocol places salted authentication in the URL. Do not retain URL-bearing
        // transport exceptions or response bodies in errors that could reach logs or the UI.
        val response = execute(request)
        return activeReads.trackResource(response).use {
            if (!response.isSuccessful) throw serverHttpFailure(response.code)
            val envelope = readEnvelope(response)
            if (parseJson { envelope.getString("status") } != "ok") {
                val kind = when (envelope.optJSONObject("error")?.optInt("code", -1)) {
                    40, 41, 42, 44 -> RemoteIoFailureKind.Authentication
                    50 -> RemoteIoFailureKind.Permission
                    70 -> RemoteIoFailureKind.PathMissing
                    else -> RemoteIoFailureKind.Protocol
                }
                throw NetworkRemoteIoException(kind, "OpenSubsonic server rejected the request")
            }
            envelope
        }
    }

    private fun execute(request: Request): Response = try {
            if (closed.get()) throw IOException("OpenSubsonic session is closed")
            client.newCall(request).execute()
        } catch (_: SocketTimeoutException) {
            throw SocketTimeoutException("OpenSubsonic request timed out")
        } catch (_: InterruptedIOException) {
            throw InterruptedIOException("OpenSubsonic request interrupted")
        } catch (_: IOException) {
            throw IOException("OpenSubsonic connection failed")
        }

    private fun endpoint(endpoint: String): HttpUrl {
        val builder = base.newBuilder()
        if (!base.encodedPath.endsWith('/')) builder.addPathSegment("")
        return builder.addPathSegment("rest").addPathSegment("$endpoint.view").build()
    }

    private fun request(endpoint: String, vararg parameters: Pair<String, String>): Request.Builder {
        if (closed.get()) throw IOException("OpenSubsonic session is closed")
        val capabilities = capabilities
        val authentication = if (apiKey != null) {
            if ("apiKeyAuthentication" !in capabilities) throw IOException("OpenSubsonic API key authentication is unavailable")
            listOf("apiKey" to apiKey)
        } else {
            val salt = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val token = MessageDigest.getInstance("MD5").digest((password + salt).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            listOf("u" to username, "t" to token, "s" to salt)
        }
        val fields = authentication + listOf("v" to "1.16.1", "c" to "Elovaire", "f" to "json") + parameters
        return if ("formPost" in capabilities) {
            val body = FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build()
            Request.Builder().url(endpoint(endpoint)).post(body)
        } else {
            val url = endpoint(endpoint).newBuilder().apply { fields.forEach { (key, value) -> addQueryParameter(key, value) } }.build()
            Request.Builder().url(url)
        }
    }

    private fun discoverCapabilities(): Set<String> {
        val url = endpoint("getOpenSubsonicExtensions").newBuilder()
            .addQueryParameter("v", "1.16.1").addQueryParameter("c", "Elovaire").addQueryParameter("f", "json").build()
        val response = execute(Request.Builder().url(url).header("Accept-Encoding", "identity").build())
        return activeReads.trackResource(response).use {
            if (response.code in setOf(400, 401, 403, 404, 405, 501)) return@use emptySet()
            if (!response.isSuccessful) throw serverHttpFailure(response.code)
            val envelope = readEnvelope(response)
            if (envelope.optString("status") != "ok") return@use emptySet()
            val entries = envelope.optJSONArray("openSubsonicExtensions") ?: return@use emptySet()
            if (entries.length() > 256) throw IOException("OpenSubsonic extension list is too large")
            parseJson {
                (0 until entries.length()).mapNotNull { index ->
                    val entry = entries.getJSONObject(index)
                    val versions = entry.getJSONArray("versions")
                    if ((0 until versions.length()).any { versions.getInt(it) == 1 }) entry.getString("name") else null
                }.toSet()
            }
        }
    }

    private fun readEnvelope(response: Response): JSONObject {
        val body = response.body ?: throw IOException("OpenSubsonic response is empty")
        if (body.contentLength() > MAX_JSON_BYTES) throw IOException("OpenSubsonic response is too large")
        val source = body.source()
        sanitizedServerRead { source.request(MAX_JSON_BYTES + 1) }
        if (source.buffer.size > MAX_JSON_BYTES) throw IOException("OpenSubsonic response is too large")
        return parseJson { JSONObject(sanitizedServerRead { source.readUtf8() }).getJSONObject("subsonic-response") }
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
        const val MAX_PLAYLISTS = 10_000
        const val MAX_PLAYLIST_ENTRIES = 100_000
    }
}

private fun validOpenSubsonicId(value: String) = value.isNotBlank() && value.length <= 2048 &&
    value.none(Char::isISOControl)
