package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/** A server item ID is an opaque identifier scoped to one authenticated source. */
internal data class JellyfinTrack(
    val id: String,
    val title: String,
    val album: String?,
    val artists: List<String>,
    val durationMs: Long?,
    val trackNumber: Int?,
    val albumId: String?,
)

internal data class JellyfinPage(val items: List<JellyfinTrack>, val totalCount: Int)

internal class JellyfinSession(val userId: String, internal val token: String) {
    init {
        require(validJellyfinId(userId) && validJellyfinHeaderValue(token))
    }
    override fun toString(): String = "JellyfinSession(<redacted>)"
}

/** The page API does not provide a snapshot; a completed walk alone cannot prove deletions. */
internal class JellyfinClient(
    server: String,
    private val deviceId: String,
    httpClient: OkHttpClient = OkHttpClient(),
) {
    private val base: HttpUrl = (server.toHttpUrlOrNull() ?: throw IOException("Invalid Jellyfin server"))
        .also {
            if (it.scheme != "https" || it.username.isNotEmpty() || it.password.isNotEmpty() ||
                it.query != null || it.fragment != null
            ) throw IOException("Invalid Jellyfin server")
        }
    private val client = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    init {
        require(validJellyfinHeaderValue(deviceId))
    }

    fun authenticate(username: String, password: String): JellyfinSession {
        val body = JSONObject().put("Username", username).put("Pw", password)
            .toString().toRequestBody(JSON_MEDIA_TYPE)
        val response = json(Request.Builder().url(endpoint("Users", "AuthenticateByName"))
            .header("Authorization", authorization(null)).post(body).build())
        return parseJson {
            val token = response.getString("AccessToken")
            val userId = response.getJSONObject("User").getString("Id")
            if (!validJellyfinHeaderValue(token) || !validJellyfinId(userId)) throw IOException("Invalid Jellyfin authentication response")
            JellyfinSession(userId, token)
        }
    }

    fun listTracks(session: JellyfinSession, startIndex: Int, limit: Int): JellyfinPage {
        require(startIndex >= 0 && limit in 1..MAX_PAGE_SIZE)
        val url = endpoint("Items").newBuilder()
            .addQueryParameter("UserId", session.userId)
            .addQueryParameter("IncludeItemTypes", "Audio")
            .addQueryParameter("Recursive", "true")
            .addQueryParameter("SortBy", "SortName")
            .addQueryParameter("SortOrder", "Ascending")
            .addQueryParameter("StartIndex", startIndex.toString())
            .addQueryParameter("Limit", limit.toString())
            .build()
        val response = json(Request.Builder().url(url).header("Authorization", authorization(session)).build())
        return parseJson {
            val total = response.getInt("TotalRecordCount")
            val items = response.getJSONArray("Items")
            if (total < 0 || items.length() > limit) throw IOException("Invalid Jellyfin page")
            val tracks = (0 until items.length()).map { index ->
                val item = items.getJSONObject(index)
                val id = item.getString("Id")
                if (!validJellyfinId(id)) throw IOException("Invalid Jellyfin item ID")
                val artists = item.optJSONArray("Artists")
                val ticks = item.optLong("RunTimeTicks", -1L)
                val number = item.optInt("IndexNumber", -1)
                JellyfinTrack(
                    id = id,
                    title = item.optString("Name", ""),
                    album = item.optionalString("Album"),
                    artists = if (artists == null) emptyList() else (0 until artists.length()).map { artists.getString(it) },
                    durationMs = if (ticks >= 0L) ticks / 10_000L else null,
                    trackNumber = number.takeIf { it > 0 },
                    albumId = item.optionalString("AlbumId")?.takeIf(::validJellyfinId),
                )
            }
            JellyfinPage(tracks, total)
        }
    }

    fun openOriginal(
        session: JellyfinSession,
        itemId: String,
        position: Long,
        length: Long,
        expected: ServerOriginalRevision? = null,
    ): ServerOriginalRead {
        require(validJellyfinId(itemId))
        val url = endpoint("Audio", itemId, "stream").newBuilder()
            .addQueryParameter("static", "true").build()
        return openServerOriginal(client, Request.Builder().url(url)
            .header("Authorization", authorization(session)), position, length, expected)
    }

    private fun endpoint(vararg segments: String): HttpUrl {
        val builder = base.newBuilder()
        if (!base.encodedPath.endsWith('/')) builder.addPathSegment("")
        segments.forEach(builder::addPathSegment)
        return builder.build()
    }

    private fun authorization(session: JellyfinSession?): String = buildString {
        append("MediaBrowser Client=\"Elovaire\", Device=\"Android\", DeviceId=\"")
        append(deviceId)
        append("\", Version=\"1.0\"")
        if (session != null) {
            append(", Token=\"")
            append(session.token)
            append('"')
        }
    }

    private fun json(request: Request): JSONObject = client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("Jellyfin request failed with HTTP ${response.code}")
        val body = response.body ?: throw IOException("Jellyfin response is empty")
        if (body.contentLength() > MAX_JSON_BYTES) throw IOException("Jellyfin response is too large")
        val source = body.source()
        source.request(MAX_JSON_BYTES + 1)
        if (source.buffer.size > MAX_JSON_BYTES) throw IOException("Jellyfin response is too large")
        parseJson { JSONObject(source.readUtf8()) }
    }

    private inline fun <T> parseJson(block: () -> T): T = try {
        block()
    } catch (_: JSONException) {
        throw IOException("Invalid Jellyfin response")
    }

    private fun JSONObject.optionalString(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private companion object {
        const val MAX_PAGE_SIZE = 500
        const val MAX_JSON_BYTES = 4L * 1024 * 1024
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

private fun validJellyfinId(value: String) = value.isNotBlank() && value.length <= 512 &&
    value != "." && value != ".." && value.none { it.isISOControl() || it == '/' || it == '\\' }

private fun validJellyfinHeaderValue(value: String) = value.isNotBlank() && value.length <= 1024 &&
    value.all { it.code in 0x21..0x7e && it != '"' && it != '\\' }
