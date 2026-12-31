package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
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
    val releaseYear: Int? = null,
    val genre: String? = null,
    val discNumber: Int? = null,
    val audioFormat: String? = null,
    val albumArtist: String? = null,
    val artworkId: String? = null,
)

internal data class JellyfinPage(val items: List<JellyfinTrack>, val totalCount: Int)
internal data class JellyfinLibrary(val id: String, val name: String)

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
) : java.io.Closeable {
    private val base: HttpUrl = (server.toHttpUrlOrNull() ?: throw IOException("Invalid Jellyfin server"))
        .also {
            if (it.scheme != "https" || it.username.isNotEmpty() || it.password.isNotEmpty() ||
                it.query != null || it.fragment != null
            ) throw IOException("Invalid Jellyfin server")
        }
    private val client = httpClient.newBuilder()
        .dispatcher(Dispatcher())
        .connectionPool(ConnectionPool())
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val closed = AtomicBoolean(false)
    private val activeReads = ServerReadTracker()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        client.dispatcher.cancelAll()
        try { activeReads.close() } finally { client.connectionPool.evictAll() }
    }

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

    fun musicLibraries(session: JellyfinSession): List<JellyfinLibrary> {
        val url = endpoint("UserViews").newBuilder().addQueryParameter("UserId", session.userId).build()
        val response = try {
            json(Request.Builder().url(url).header("Authorization", authorization(session)).build())
        } catch (failure: NetworkRemoteIoException) {
            if (failure.kind != RemoteIoFailureKind.PathMissing) throw failure
            json(Request.Builder().url(endpoint("Users", session.userId, "Views"))
                .header("Authorization", authorization(session)).build())
        }
        return parseJson {
            val items = response.getJSONArray("Items")
            if (items.length() > 1000) throw IOException("Jellyfin library list is too large")
            val seen = HashSet<String>()
            (0 until items.length()).mapNotNull { index ->
                val item = items.getJSONObject(index)
                if (!item.optString("CollectionType").equals("music", ignoreCase = true)) return@mapNotNull null
                val id = item.opt("Id") as? String ?: throw IOException("Invalid Jellyfin ID")
                if (!validJellyfinId(id) || !seen.add(id)) throw IOException("Invalid Jellyfin library ID")
                JellyfinLibrary(id, item.optString("Name", ""))
            }
        }
    }

    fun listTracks(session: JellyfinSession, startIndex: Int, limit: Int, libraryId: String? = null): JellyfinPage {
        require(startIndex >= 0 && limit in 1..MAX_PAGE_SIZE)
        require(libraryId == null || validJellyfinId(libraryId))
        val url = endpoint("Items").newBuilder()
            .addQueryParameter("UserId", session.userId)
            .addQueryParameter("IncludeItemTypes", "Audio")
            .addQueryParameter("Recursive", "true")
            .addQueryParameter("Fields", "Genres")
            .addQueryParameter("SortBy", "SortName")
            .addQueryParameter("SortOrder", "Ascending")
            .addQueryParameter("StartIndex", startIndex.toString())
            .addQueryParameter("Limit", limit.toString())
            .apply { if (libraryId != null) addQueryParameter("ParentId", libraryId) }
            .build()
        val response = json(Request.Builder().url(url).header("Authorization", authorization(session)).build())
        return parseJson {
            val total = response.optString("TotalRecordCount").toIntOrNull()
                ?: throw IOException("Invalid Jellyfin record count")
            if (response.has("StartIndex") && response.optString("StartIndex").toIntOrNull() != startIndex) {
                throw IOException("Unexpected Jellyfin page offset")
            }
            val items = response.getJSONArray("Items")
            if (total < 0 || items.length() > limit) throw IOException("Invalid Jellyfin page")
            val tracks = (0 until items.length()).map { index ->
                val item = items.getJSONObject(index)
                val id = item.opt("Id") as? String ?: throw IOException("Invalid Jellyfin ID")
                if (!validJellyfinId(id)) throw IOException("Invalid Jellyfin item ID")
                val artists = item.optJSONArray("Artists")
                val ticks = item.optLong("RunTimeTicks", -1L)
                val number = item.optInt("IndexNumber", -1)
                val genres = item.optJSONArray("Genres")
                val albumId = item.optionalString("AlbumId")?.takeIf(::validJellyfinId)
                val primaryImage = item.optJSONObject("ImageTags")?.optionalString("Primary")
                val parentImageId = item.optionalString("ParentPrimaryImageItemId")?.takeIf(::validJellyfinId)
                JellyfinTrack(
                    id = id,
                    title = item.optString("Name", ""),
                    album = item.optionalString("Album"),
                    artists = if (artists == null) emptyList() else (0 until artists.length()).map { artists.getString(it) },
                    durationMs = if (ticks >= 0L) ticks / 10_000L else null,
                    trackNumber = number.takeIf { it > 0 },
                    albumId = albumId,
                    releaseYear = item.optInt("ProductionYear", 0).takeIf { it in 1..9999 },
                    genre = genres?.let { values -> (0 until values.length()).map { values.getString(it) }
                        .filter(String::isNotBlank).joinToString(", ").takeIf(String::isNotBlank) },
                    discNumber = item.optInt("ParentIndexNumber", 0).takeIf { it > 0 },
                    audioFormat = item.optionalString("Container"),
                    albumArtist = item.optionalString("AlbumArtist"),
                    artworkId = if (primaryImage != null) id else parentImageId ?: albumId,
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
        download: Boolean = false,
    ): ServerOriginalRead {
        if (closed.get()) throw IOException("Jellyfin session is closed")
        require(validJellyfinId(itemId))
        val url = if (download) endpoint("Items", itemId, "Download") else endpoint("Audio", itemId, "stream").newBuilder()
            .addQueryParameter("static", "true").build()
        return activeReads.track(openServerOriginal(client, Request.Builder().url(url)
            .header("Authorization", authorization(session)), position, length, expected))
    }

    fun artwork(session: JellyfinSession, itemId: String, size: Int): ByteArray {
        if (closed.get()) throw IOException("Jellyfin session is closed")
        require(validJellyfinId(itemId) && size in 1..1024)
        val url = endpoint("Items", itemId, "Images", "Primary").newBuilder()
            .addQueryParameter("maxWidth", size.toString()).addQueryParameter("maxHeight", size.toString()).build()
        val response = client.newCall(Request.Builder().url(url).header("Authorization", authorization(session))
            .header("Accept-Encoding", "identity").build()).execute()
        return activeReads.trackResource(response).use { readServerArtwork(response) }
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

    private fun json(request: Request): JSONObject {
        if (closed.get()) throw IOException("Jellyfin session is closed")
        val response = client.newCall(request).execute()
        return activeReads.trackResource(response).use {
            if (!response.isSuccessful) throw serverHttpFailure(response.code)
            val body = response.body ?: throw IOException("Jellyfin response is empty")
            if (body.contentLength() > MAX_JSON_BYTES) throw IOException("Jellyfin response is too large")
            val source = body.source()
            sanitizedServerRead { source.request(MAX_JSON_BYTES + 1) }
            if (source.buffer.size > MAX_JSON_BYTES) throw IOException("Jellyfin response is too large")
            parseJson { JSONObject(sanitizedServerRead { source.readUtf8() }) }
        }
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
