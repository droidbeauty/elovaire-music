package elovaire.music.droidbeauty.app.data.artist

import android.net.Uri
import androidx.core.net.toUri
import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import elovaire.music.droidbeauty.app.data.network.PublicServiceUrlPolicy
import elovaire.music.droidbeauty.app.core.backend.BackendResourceRuntime
import elovaire.music.droidbeauty.app.core.backend.BackendResourceTracker
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal sealed interface ArtistImageLookup {
    data class Found(val uri: Uri) : ArtistImageLookup
    data object NotFound : ArtistImageLookup
    data object Failed : ArtistImageLookup
}

internal fun interface ArtistImageClient {
    suspend fun findArtistImage(artistName: String): ArtistImageLookup
}

internal class YouTubeMusicArtistImageClient(
    resourceTracker: BackendResourceTracker = BackendResourceRuntime(),
    private val transport: BoundedHttpTransport = BoundedHttpTransport(
        connectTimeoutMs = 6_000,
        readTimeoutMs = 8_000,
        resourceTracker = resourceTracker,
    ),
) : ArtistImageClient {
    override suspend fun findArtistImage(artistName: String): ArtistImageLookup {
        val query = artistName.trim().takeIf { it.isNotEmpty() }
            ?: return ArtistImageLookup.NotFound
        val requestBody = runCatching {
            JSONObject()
                .put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject()
                            .put("clientName", "WEB_REMIX")
                            .put("clientVersion", CLIENT_VERSION)
                            .put("hl", "en")
                            .put("gl", "US"),
                    ),
                )
                .put("query", query)
                .toString()
                .toByteArray(Charsets.UTF_8)
        }.getOrNull() ?: return ArtistImageLookup.Failed
        val response = try {
            transport.post(
                rawUrl = SEARCH_URL,
                body = requestBody,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "User-Agent" to USER_AGENT,
                ),
                maxBytes = MAX_RESPONSE_BYTES,
                urlPolicy = PublicServiceUrlPolicy::youtubeMusicSearch,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ArtistImageLookup.Failed
        }
        if (response.statusCode !in 200..299 || response.body.isEmpty()) return ArtistImageLookup.Failed
        return runCatching {
            findArtistThumbnail(JSONObject(response.body.toString(Charsets.UTF_8)), query)
        }.fold(
            onSuccess = { image ->
                image?.let { ArtistImageLookup.Found(it.toUri()) } ?: ArtistImageLookup.NotFound
            },
            onFailure = { ArtistImageLookup.Failed },
        )
    }

    private companion object {
        val THUMBNAIL_SIZE = Regex("=w\\d+-h\\d+")
        val WHITESPACE = Regex("\\s+")
        const val SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        const val CLIENT_VERSION = "1.20250101.01.00"
        const val MAX_RESPONSE_BYTES = 768 * 1024
        const val USER_AGENT = "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)"

        fun findArtistThumbnail(response: JSONObject, query: String): String? {
            val sections = response
                .optJSONObject("contents")
                ?.optJSONObject("tabbedSearchResultsRenderer")
                ?.optJSONArray("tabs")
                ?.let(::firstSearchSections)
                ?: return null
            val normalizedQuery = normalize(query)
            var firstArtistImage: String? = null
            var exactArtistImage: String? = null

            fun considerArtist(
                node: JSONObject,
                title: String,
                subtitle: String,
            ) {
                if (
                    !subtitle.contains("artist", ignoreCase = true) &&
                    !hasArtistPageType(node)
                ) {
                    return
                }
                val exact = normalize(title) == normalizedQuery
                if (!exact && firstArtistImage != null) return
                val image = thumbnailUrl(node) ?: return
                if (firstArtistImage == null) firstArtistImage = image
                if (exact) exactArtistImage = image
            }

            for (sectionIndex in 0 until sections.length()) {
                val section = sections.optJSONObject(sectionIndex) ?: continue

                section.optJSONObject("musicCardShelfRenderer")?.let { card ->
                    considerArtist(
                        node = card,
                        title = textOf(card.optJSONObject("title")),
                        subtitle = textOf(card.optJSONObject("subtitle")),
                    )
                }

                val contents = section
                    .optJSONObject("itemSectionRenderer")
                    ?.optJSONArray("contents")
                    ?: section
                        .optJSONObject("musicShelfRenderer")
                        ?.optJSONArray("contents")
                    ?: continue
                for (itemIndex in 0 until contents.length()) {
                    val item = contents.optJSONObject(itemIndex) ?: continue
                    item.optJSONObject("musicCardShelfRenderer")?.let { card ->
                        considerArtist(
                            node = card,
                            title = textOf(card.optJSONObject("title")),
                            subtitle = textOf(card.optJSONObject("subtitle")),
                        )
                    }
                    item.optJSONObject("musicResponsiveListItemRenderer")?.let { renderer ->
                        considerArtist(
                            node = renderer,
                            title = responsiveItemText(renderer, 0),
                            subtitle = responsiveItemText(renderer, 1),
                        )
                    }
                }
            }
            return (exactArtistImage ?: firstArtistImage)?.replace(THUMBNAIL_SIZE, "=w544-h544")
        }

        private fun responsiveItemText(
            renderer: JSONObject,
            index: Int,
        ): String {
            return renderer
                .optJSONArray("flexColumns")
                ?.optJSONObject(index)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.let(::textOf)
                .orEmpty()
        }

        private fun hasArtistPageType(node: JSONObject): Boolean {
            val endpoint = node.optJSONObject("navigationEndpoint")
                ?: node.optJSONObject("onTap")
                ?: return false
            val pageType = endpoint
                .optJSONObject("browseEndpoint")
                ?.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
                .orEmpty()
            return pageType.contains("ARTIST", ignoreCase = true)
        }

        fun firstSearchSections(tabs: JSONArray): JSONArray? {
            for (index in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(index)
                    ?.optJSONObject("tabRenderer")
                    ?: continue
                val sections = tab
                    .optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")
                if (sections != null) return sections
            }
            return null
        }

        fun thumbnailUrl(card: JSONObject): String? {
            val thumbnails = card
                .optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
                ?: return null
            var bestUrl: String? = null
            var bestSize = -1L
            for (index in 0 until thumbnails.length()) {
                val thumbnail = thumbnails.optJSONObject(index) ?: continue
                val url = thumbnail.opt("url") as? String ?: continue
                val width = thumbnail.optLong("width", 0L).coerceAtLeast(0L)
                val height = thumbnail.optLong("height", 0L).coerceAtLeast(0L)
                val size = if (height > 0L && width > Long.MAX_VALUE / height) {
                    Long.MAX_VALUE
                } else {
                    width * height
                }
                if (size > bestSize && isSecureArtistImageUri(url.toUri())) {
                    bestSize = size
                    bestUrl = url
                }
            }
            return bestUrl
        }

        fun textOf(node: JSONObject?): String {
            if (node == null) return ""
            val simpleText = (node.opt("simpleText") as? String)?.takeIf(String::isNotBlank)
            if (simpleText != null) return simpleText
            val runs = node.optJSONArray("runs") ?: return ""
            return buildString {
                for (index in 0 until runs.length()) {
                    (runs.optJSONObject(index)?.opt("text") as? String)?.let { append(it) }
                }
            }
        }

        fun normalize(value: String): String = value
            .trim()
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE, " ")
    }
}
