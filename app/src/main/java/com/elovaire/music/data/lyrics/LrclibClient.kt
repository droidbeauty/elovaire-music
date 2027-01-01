package elovaire.music.droidbeauty.app.data.lyrics

import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import elovaire.music.droidbeauty.app.data.network.PublicServiceUrlPolicy
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import elovaire.music.droidbeauty.app.domain.model.Song
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal class LrclibClient(
    resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
    private val transport: BoundedHttpTransport = BoundedHttpTransport(resourceTracker = resourceTracker),
) {
    suspend fun fetch(song: Song): LyricsResult {
        return try {
            val query = listOf(
                "track_name" to song.title,
                "artist_name" to song.artist,
                "album_name" to song.album,
                "duration" to (song.durationMs / 1_000L).toString(),
            ).joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
            val response = transport.get(
                rawUrl = "https://lrclib.net/api/get?$query",
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept" to "application/json",
                ),
                maxBytes = MAX_RESPONSE_BYTES,
                urlPolicy = PublicServiceUrlPolicy::lyrics,
            )
            return if (response.statusCode == 200) {
                parse(response.body)
            } else {
                lrclibResponseResult(response.statusCode, response.retryAfterMs)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            LyricsResult.Unavailable
        } catch (_: SecurityException) {
            LyricsResult.Unavailable
        } catch (_: IllegalArgumentException) {
            LyricsResult.Unavailable
        } catch (_: IllegalStateException) {
            LyricsResult.Unavailable
        }
    }

    internal fun parse(bytes: ByteArray): LyricsResult {
        if (bytes.isEmpty() || bytes.size > MAX_RESPONSE_BYTES) return LyricsResult.MalformedResponse
        val response = try {
            JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
        } catch (_: java.nio.charset.CharacterCodingException) {
            return LyricsResult.MalformedResponse
        } catch (_: org.json.JSONException) {
            return LyricsResult.MalformedResponse
        }
        if (!response.has("syncedLyrics") && !response.has("plainLyrics")) {
            return if (response.opt("instrumental") == true) LyricsResult.NotFound else LyricsResult.MalformedResponse
        }
        var invalid = false
        for (field in listOf("syncedLyrics", "plainLyrics")) {
            if (response.isNull(field)) continue
            val raw = response.opt(field)
            if (raw !is String) {
                invalid = true
                continue
            }
            if (raw.isBlank()) continue
            val payload = parseLrcOrPlain(raw)
            if (payload == null) {
                invalid = true
                continue
            }
            if (field == "syncedLyrics" && !payload.isSynced) {
                val plain = response.opt("plainLyrics") as? String
                if (!plain.isNullOrBlank()) parseLrcOrPlain(plain)?.let { return LyricsResult.Found(it) }
            }
            return LyricsResult.Found(payload)
        }
        return if (invalid) LyricsResult.MalformedResponse else LyricsResult.NotFound
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 512 * 1024
        const val USER_AGENT = "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)"
    }
}
