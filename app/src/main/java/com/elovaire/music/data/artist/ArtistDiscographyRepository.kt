package elovaire.music.droidbeauty.app.data.artist

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.isWallTimeDeadlineFresh
import elovaire.music.droidbeauty.app.platform.ContentIoException
import elovaire.music.droidbeauty.app.platform.readBytesBounded
import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import elovaire.music.droidbeauty.app.data.network.PublicServiceUrlPolicy
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class ArtistDiscographyAlbum(
    val title: String,
    val firstReleaseDate: String?,
    val releaseGroupId: String? = null,
)

internal data class AlbumTrack(val title: String, val durationMs: Long?)

internal data class AlbumDetails(
    val songCount: Int?,
    val genres: List<String>,
    val description: String?,
    val sourceUrl: String?,
    val tracks: List<AlbumTrack> = emptyList(),
    val composers: List<String> = emptyList(),
    val producers: List<String> = emptyList(),
    val releaseId: String? = null,
)

internal data class MusicBrainzReleaseGroup(
    val title: String,
    val primaryType: String?,
    val firstReleaseDate: String?,
    val artistNames: List<String>,
    val releaseGroupId: String? = null,
)

internal sealed interface ArtistDiscographyResult {
    data class Found(
        val albums: List<ArtistDiscographyAlbum>,
        val description: String? = null,
        val genres: List<String> = emptyList(),
        val descriptionSourceUrl: String? = null,
        val albumsAvailable: Boolean = true,
    ) : ArtistDiscographyResult
    data object NotFound : ArtistDiscographyResult
    data object Unavailable : ArtistDiscographyResult
}

internal interface ArtistDiscographyReader {
    suspend fun albumArtwork(releaseGroupId: String): Uri? = null
    suspend fun albumDetails(releaseGroupId: String): AlbumDetails? = null
    suspend fun discography(artistName: String): ArtistDiscographyResult
}

internal class CachedArtistDiscographyReader(
    context: Context?,
    private val transport: BoundedHttpTransport,
    private val clock: AppClock = AndroidAppClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onlineServicesEnabled: () -> Boolean = { true },
) : ArtistDiscographyReader {
    private data class CacheEntry(
        val result: ArtistDiscographyResult,
        val expiresAtMs: Long,
        val needsReleaseIds: Boolean = false,
    )

    private val cacheDirectory by lazy { context?.cacheDir?.resolve(CACHE_DIRECTORY) }
    private val cacheLock = Any()
    private val memoryCache = LinkedHashMap<String, CacheEntry>(MEMORY_CACHE_CAPACITY, 0.75f, true)
    private val diskMutex = Mutex()
    private val requestMutex = Mutex()
    private val albumCache = LinkedHashMap<String, Pair<Long, AlbumDetails>>(32, 0.75f, true)
    private val client = MusicBrainzArtistDiscographyClient(
        transport = transport,
        onlineServicesEnabled = onlineServicesEnabled,
        beforeMusicBrainzRequest = ::waitForMusicBrainzSlot,
    )
    private var lastRequestStartedAtMs: Long? = null

    override suspend fun discography(artistName: String): ArtistDiscographyResult {
        val safeArtistName = artistName.filterNot(Char::isISOControl).trim()
        if (safeArtistName.isBlank()) return ArtistDiscographyResult.NotFound
        if (safeArtistName.length > MAX_ARTIST_NAME_LENGTH) return ArtistDiscographyResult.Unavailable
        val normalizedArtist = normalizeArtistName(safeArtistName)
        cachedResult(normalizedArtist)?.takeUnless { it.needsReleaseIds }?.let { return it.result }

        return requestMutex.withLock {
            val cached = memoryResult(normalizedArtist)
            if (cached != null) {
                val previous = cached.result
                if (!cached.needsReleaseIds || !onlineServicesEnabled() || previous !is ArtistDiscographyResult.Found) {
                    return@withLock previous
                }
                // Retry only the missing albums or legacy release IDs, keeping the biography.
                val refreshed = withContext(ioDispatcher) { client.lookupAlbums(safeArtistName) }
                if (!onlineServicesEnabled() || refreshed == null) return@withLock previous
                if (refreshed.albums.size < previous.albums.size) return@withLock previous
                val updated = previous.copy(albums = refreshed.albums, albumsAvailable = refreshed.complete)
                cacheResult(normalizedArtist, updated)
                return@withLock updated
            }
            if (!onlineServicesEnabled()) return@withLock ArtistDiscographyResult.Unavailable
            val result = withContext(ioDispatcher) { client.lookup(safeArtistName) }
            if (!onlineServicesEnabled()) return@withLock ArtistDiscographyResult.Unavailable
            when (result) {
                is ArtistDiscographyResult.Found,
                ArtistDiscographyResult.NotFound,
                -> cacheResult(normalizedArtist, result)

                ArtistDiscographyResult.Unavailable -> Unit
            }
            result
        }
    }

    override suspend fun albumDetails(releaseGroupId: String): AlbumDetails? = requestMutex.withLock {
        if (!onlineServicesEnabled()) return@withLock null
        albumCache[releaseGroupId]?.let { (expires, details) ->
            if (isWallTimeDeadlineFresh(clock.wallTimeMs(), expires, ALBUM_CACHE_TTL_MS)) return@withLock details
        }
        val details = withContext(ioDispatcher) { client.albumDetails(releaseGroupId) } ?: return@withLock null
        if (!onlineServicesEnabled()) return@withLock null
        if (details.tracks.isNotEmpty()) {
            if (albumCache.size >= 32) albumCache.remove(albumCache.keys.first())
            albumCache[releaseGroupId] = (clock.wallTimeMs() + ALBUM_CACHE_TTL_MS) to details
        }
        details
    }

    private suspend fun waitForMusicBrainzSlot() {
        lastRequestStartedAtMs?.let { lastRequestAt ->
            val minimumDelayMs = MIN_REQUEST_INTERVAL_MS -
                (clock.elapsedTimeMs() - lastRequestAt).coerceAtLeast(0L)
            if (minimumDelayMs > 0L) delay(minimumDelayMs)
        }
        lastRequestStartedAtMs = clock.elapsedTimeMs()
    }

    private fun ArtistDiscographyResult.ttlMs() =
        if (this is ArtistDiscographyResult.Found && description != null) POSITIVE_CACHE_TTL_MS else NEGATIVE_CACHE_TTL_MS

    private fun memoryResult(name: String): CacheEntry? = synchronized(cacheLock) {
        val entry = memoryCache[name] ?: return null
        if (isWallTimeDeadlineFresh(clock.wallTimeMs(), entry.expiresAtMs, entry.result.ttlMs())) return entry
        memoryCache.remove(name)
        null
    }

    private fun remember(name: String, entry: CacheEntry) = synchronized(cacheLock) {
        memoryCache[name] = entry
        if (memoryCache.size > MEMORY_CACHE_CAPACITY) memoryCache.remove(memoryCache.keys.first())
    }

    private suspend fun cachedResult(name: String): CacheEntry? {
        memoryResult(name)?.let { return it }
        // Keep disk access independent of the rate-limited network queue.
        return diskMutex.withLock {
            memoryResult(name) ?: withContext(ioDispatcher) {
                readCacheFile(name, clock.wallTimeMs())
            }?.also { remember(name, it) }
        }
    }

    private suspend fun cacheResult(artistName: String, result: ArtistDiscographyResult) {
        diskMutex.withLock {
            val incomplete = result is ArtistDiscographyResult.Found && !result.albumsAvailable
            remember(artistName, CacheEntry(result, clock.wallTimeMs() + result.ttlMs(), needsReleaseIds = incomplete))
            if (incomplete) return@withLock
            withContext(ioDispatcher) { writeCacheFile(artistName, result) }
        }
    }

    private fun readCacheFile(artistName: String, nowMs: Long): CacheEntry? {
        val file = cacheFile(artistName) ?: return null
        if (!file.isFile) return null
        val ageMs = nowMs - file.lastModified()
        if (ageMs < 0L || ageMs > POSITIVE_CACHE_TTL_MS) return null
        return try {
            val bytes = file.inputStream().use { it.readBytesBounded(MAX_CACHE_BYTES) }
            val payload = JSONObject(String(bytes, StandardCharsets.UTF_8))
            if (payload.optString("artist") != artistName) return null
            val (result, ttlMs) = when (payload.optString("status")) {
                "not_found" -> ArtistDiscographyResult.NotFound to NEGATIVE_CACHE_TTL_MS
                "found" -> {
                    val albums = payload.optJSONArray("albums")?.toArtistAlbums().orEmpty()
                    val genres = payload.optJSONArray("genres")?.toCachedGenres().orEmpty()
                    val description = payload.optString("description")
                        .takeIf { it.isNotBlank() && it != "null" }
                    if (albums.isEmpty() && genres.isEmpty() && description == null) return null
                    ArtistDiscographyResult.Found(
                        albums = albums,
                        description = description,
                        genres = genres,
                        descriptionSourceUrl = payload.optString("description_source_url")
                            .takeIf(::isWikipediaArticleUrl),
                    ) to if (description != null) POSITIVE_CACHE_TTL_MS else NEGATIVE_CACHE_TTL_MS
                }
                else -> return null
            }
            if (ageMs > ttlMs) return null
            CacheEntry(
                result,
                nowMs + (ttlMs - ageMs),
                needsReleaseIds = !payload.has("releaseIds") && result is ArtistDiscographyResult.Found && result.albums.isNotEmpty(),
            )
        } catch (_: IOException) {
            null
        } catch (_: ContentIoException) {
            file.delete()
            null
        } catch (_: JSONException) {
            file.delete()
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun writeCacheFile(artistName: String, result: ArtistDiscographyResult) {
        val directory = cacheDirectory ?: return
        if (!directory.exists() && !directory.mkdirs()) return
        val file = cacheFile(artistName) ?: return
        val temporaryFile = File(file.parentFile, "${file.nameWithoutExtension}.tmp")
        val payload = JSONObject()
            .put("artist", artistName)
            .put(
                "status",
                if (result is ArtistDiscographyResult.Found) "found" else "not_found",
            )
        if (result is ArtistDiscographyResult.Found) {
            payload.put("releaseIds", true)
            payload.put("description", result.description)
            payload.put("description_source_url", result.descriptionSourceUrl)
            payload.put("genres", JSONArray(result.genres))
            payload.put(
                "albums",
                JSONArray().apply {
                    result.albums.forEach { album ->
                        put(
                            JSONObject()
                                .put("title", album.title)
                                .put("date", album.firstReleaseDate)
                                .put("group", album.releaseGroupId),
                        )
                    }
                },
            )
        }
        try {
            temporaryFile.writeText(payload.toString(), StandardCharsets.UTF_8)
            try {
                Files.move(
                    temporaryFile.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temporaryFile.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } catch (_: IOException) {
            temporaryFile.delete()
        } catch (_: SecurityException) {
            temporaryFile.delete()
        }
    }

    private fun cacheFile(artistName: String): File? =
        cacheDirectory?.resolve("${artistName.artistCacheKey()}.json")

    private companion object {
        const val CACHE_DIRECTORY = "artist-info-v2"
        const val ALBUM_CACHE_TTL_MS = 24L * 60L * 60L * 1_000L
        const val MEMORY_CACHE_CAPACITY = 64
        const val MAX_CACHE_BYTES = 2 * 1024 * 1024
        const val MIN_REQUEST_INTERVAL_MS = 1_100L
        const val POSITIVE_CACHE_TTL_MS = 30L * 24L * 60L * 60L * 1_000L
        const val NEGATIVE_CACHE_TTL_MS = 24L * 60L * 60L * 1_000L
    }
}

internal class MusicBrainzArtistDiscographyClient(
    private val transport: BoundedHttpTransport,
    private val onlineServicesEnabled: () -> Boolean = { true },
    private val beforeMusicBrainzRequest: suspend () -> Unit,
) {
    suspend fun lookup(artistName: String): ArtistDiscographyResult {
        val safeArtistName = artistName.filterNot(Char::isISOControl).trim()
        if (safeArtistName.isBlank()) return ArtistDiscographyResult.NotFound
        if (safeArtistName.length > MAX_ARTIST_NAME_LENGTH) return ArtistDiscographyResult.Unavailable
        return try {
            val artistId = lookupArtistId(safeArtistName)
            val artistMetadata = if (artistId != null) lookupArtistMetadata(artistId) else null
            val wikipediaSummary = artistMetadata?.wikipediaUrl?.let { lookupWikipediaSummary(it) }
                ?: artistMetadata?.wikidataId?.let { lookupWikidataWikipediaUrl(it) }
                    ?.let { lookupWikipediaSummary(it) }
                ?: lookupWikipediaSummaryFromSearch(safeArtistName)
            val albums = try {
                lookupAlbums(safeArtistName, artistId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
            val result = ArtistDiscographyResult.Found(
                albums = albums?.albums.orEmpty(),
                albumsAvailable = albums?.complete == true,
                description = wikipediaSummary?.description,
                genres = artistMetadata?.genres.orEmpty(),
                descriptionSourceUrl = wikipediaSummary?.sourceUrl,
            )
            if (result.albums.isNotEmpty() || result.description != null || result.genres.isNotEmpty()) {
                result
            } else if (albums != null) {
                ArtistDiscographyResult.NotFound
            } else {
                ArtistDiscographyResult.Unavailable
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            ArtistDiscographyResult.Unavailable
        } catch (_: JSONException) {
            ArtistDiscographyResult.Unavailable
        } catch (_: IllegalArgumentException) {
            ArtistDiscographyResult.Unavailable
        } catch (_: SecurityException) {
            ArtistDiscographyResult.Unavailable
        } catch (_: IllegalStateException) {
            ArtistDiscographyResult.Unavailable
        }
    }

    private suspend fun lookupArtistId(artistName: String): String? {
        val query = "artist:\"${artistName.escapeLucenePhrase()}\""
        val payload = musicBrainzJson(
            "https://musicbrainz.org/ws/2/artist/?query=${query.encodeQuery()}&fmt=json&limit=10",
        ) ?: return null
        val artists = payload.optJSONArray("artists") ?: return null
        val expected = normalizeArtistName(artistName)
        for (index in 0 until artists.length()) {
            val artist = artists.optJSONObject(index) ?: continue
            if (normalizeArtistName(artist.opt("name") as? String ?: continue) == expected) {
                artist.optString("id").takeIf(MUSICBRAINZ_ID_REGEX::matches)?.let { return it }
            }
        }
        return null
    }

    private suspend fun lookupArtistMetadata(artistId: String): ArtistMetadata? {
        if (!MUSICBRAINZ_ID_REGEX.matches(artistId)) return null
        val payload = musicBrainzJson(
            "https://musicbrainz.org/ws/2/artist/$artistId?inc=genres+url-rels&fmt=json",
        ) ?: return null
        if (payload.has("id") && !(payload.opt("id") as? String).equals(artistId, true)) return null
        return metadata(payload)
    }

    suspend fun albumDetails(releaseGroupId: String): AlbumDetails? {
        if (!MUSICBRAINZ_ID_REGEX.matches(releaseGroupId)) return null
        val payload = musicBrainzJson(
            "https://musicbrainz.org/ws/2/release-group/$releaseGroupId?inc=releases+url-rels+genres+artist-rels+artist-credits&fmt=json",
        ) ?: return null
        if (payload.has("id") && !(payload.opt("id") as? String).equals(releaseGroupId, true)) return null
        val metadata = metadata(payload)
        return coroutineScope {
            val summary = async {
                metadata.wikipediaUrl?.let { lookupWikipediaSummary(it) }
                    ?: metadata.wikidataId?.let { lookupWikidataWikipediaUrl(it) }?.let { lookupWikipediaSummary(it) }
                    ?: lookupAlbumArticle(payload)
            }
            val edition = preferredEdition(payload)?.let { id ->
                val url = "https://musicbrainz.org/ws/2/release/$id"
                val release = musicBrainzJson(
                    "$url?inc=release-groups+recordings+artist-rels+recording-level-rels+work-rels+work-level-rels&fmt=json",
                ) ?: musicBrainzJson("$url?inc=release-groups+recordings&fmt=json")
                release?.takeIf {
                    it.optString("id").equals(id, true) &&
                        it.optJSONObject("release-group")?.optString("id").equals(releaseGroupId, true)
                }
            }
            val article = summary.await()
            readAlbumDetails(payload, edition, metadata.genres, article?.description, article?.sourceUrl)
        }
    }

    private suspend fun lookupAlbumArticle(group: JSONObject): WikipediaSummary? {
        val title = (group.opt("title") as? String)?.trim()?.takeIf { it.length in 1..200 } ?: return null
        val artist = (group.objects("artist-credit").firstOrNull()?.opt("name") as? String)
            ?.trim()?.takeIf { it.length in 1..MAX_ARTIST_NAME_LENGTH } ?: return null
        // Without a linked article, only trust an album page that names its artist in the lead.
        val article = lookupWikipediaSummaryFromSearch("$title $artist album", setOf(
            "$title ($artist album)", "$title (album)", title,
        )) ?: return null
        val lead = article.description.substringBefore(". ")
        return article.takeIf {
            lead.startsWith(title, ignoreCase = true) && lead.contains("album", ignoreCase = true) &&
                Regex("""\bby ${Regex.escape(artist)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE).containsMatchIn(lead)
        }
    }

    private fun preferredEdition(group: JSONObject): String? {
        val firstDate = group.optString("first-release-date").takeIf(::validReleaseDate)
        return group.objects("releases")
            .filter { MUSICBRAINZ_ID_REGEX.matches(it.optString("id")) }
            .filter { it.isNull("status") || it.optString("status").equals("Official", true) }
            .minWithOrNull(compareBy<JSONObject>(
                { firstDate != null && it.optString("date") != firstDate },
                { !it.optString("title").equals(group.optString("title"), true) },
                { it.optString("date").takeIf(::validReleaseDate) ?: "9999" },
                { it.optString("id") },
            ))?.optString("id")
    }

    private fun readAlbumDetails(
        group: JSONObject, edition: JSONObject?, genres: List<String>, description: String?, source: String?,
    ): AlbumDetails {
        val producers = linkedSetOf<String>()
        val composers = linkedSetOf<String>()
        fun credits(entity: JSONObject) {
            for (relation in entity.objects("relations")) {
                val name = relation.optJSONObject("artist")?.opt("name") as? String ?: continue
                if (name.isBlank()) continue
                when (relation.optString("type")) {
                    "producer" -> producers.add(name.trim())
                    "composer" -> composers.add(name.trim())
                }
            }
        }
        credits(group)
        val tracks = buildList {
            if (edition == null) return@buildList
            credits(edition)
            for (disc in edition.objects("media").sortedBy { it.optInt("position") }) {
                for (track in disc.objects("tracks").sortedBy { it.optInt("position") }) {
                    val recording = track.optJSONObject("recording")
                    val title = (track.opt("title") as? String)?.takeIf(String::isNotBlank)
                        ?: (recording?.opt("title") as? String)?.takeIf(String::isNotBlank) ?: continue
                    val length = track.duration() ?: recording?.duration()
                    add(AlbumTrack(title.trim(), length))
                    if (recording != null) {
                        credits(recording)
                        for (relation in recording.objects("relations")) {
                            if (relation.optString("type") == "performance") relation.optJSONObject("work")?.let(::credits)
                        }
                    }
                }
            }
        }
        return AlbumDetails(
            songCount = tracks.size.takeIf { it > 0 } ?: firstEditionTrackCount(group),
            genres = genres, description = description, sourceUrl = source, tracks = tracks,
            composers = composers.toList(), producers = producers.toList(), releaseId = edition?.optString("id"),
        )
    }

    private fun JSONObject.duration(): Long? = optString("length").toLongOrNull()?.takeIf { it in 1..Int.MAX_VALUE.toLong() }

    private fun JSONObject.objects(key: String): Sequence<JSONObject> {
        val array = optJSONArray(key) ?: return emptySequence()
        return (0 until array.length()).asSequence().mapNotNull(array::optJSONObject)
    }

    private fun firstEditionTrackCount(group: JSONObject): Int? {
        val releases = group.optJSONArray("releases") ?: return null
        val firstDate = group.optString("first-release-date").takeIf(::validReleaseDate) ?: return null
        var count: Int? = null
        for (index in 0 until releases.length()) {
            val release = releases.optJSONObject(index) ?: continue
            if (release.optString("date") != firstDate) continue
            val media = release.optJSONArray("media") ?: continue
            var total = 0
            for (disc in 0 until media.length()) {
                val tracks = media.optJSONObject(disc)?.optString("track-count")?.toIntOrNull() ?: return null
                if (tracks <= 0 || tracks > Int.MAX_VALUE - total) return null
                total += tracks
            }
            if (total == 0) continue
            if (count != null && count != total) return null
            count = total
        }
        return count
    }

    private fun metadata(payload: JSONObject): ArtistMetadata {
        val genres = payload.optJSONArray("genres")?.toStringList().orEmpty()
            .distinctBy { it.lowercase(Locale.ROOT) }
        val relations = payload.optJSONArray("relations")
        val wikipediaUrl = relations?.let { items ->
            (0 until items.length()).asSequence()
                .mapNotNull { items.optJSONObject(it) }
                .filter { it.optString("type").equals("wikipedia", ignoreCase = true) }
                .mapNotNull { it.optJSONObject("url")?.optString("resource") }
                .firstOrNull(::isWikipediaArticleUrl)
        }
        val wikidataId = relations?.let { items ->
            (0 until items.length()).asSequence()
                .mapNotNull { items.optJSONObject(it) }
                .filter { it.optString("type").equals("wikidata", ignoreCase = true) }
                .mapNotNull { it.optJSONObject("url")?.optString("resource") }
                .mapNotNull { value ->
                    val uri = runCatching { java.net.URI(value) }.getOrNull()
                    if (uri?.scheme != "https" || uri.host != "www.wikidata.org") null
                    else uri.path?.removePrefix("/wiki/")?.takeIf { WIKIDATA_ID_REGEX.matches(it) }
                }
                .firstOrNull()
        }
        return ArtistMetadata(genres, wikipediaUrl, wikidataId)
    }

    private suspend fun lookupWikidataWikipediaUrl(id: String): String? {
        if (!WIKIDATA_ID_REGEX.matches(id)) return null
        val payload = json(
            "https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$id&props=sitelinks&sitefilter=enwiki&format=json",
            headers = mapOf("Accept" to "application/json", "User-Agent" to "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)"),
        ) ?: return null
        val title = payload.optJSONObject("entities")?.optJSONObject(id)?.optJSONObject("sitelinks")
            ?.optJSONObject("enwiki")?.optString("title")?.takeIf(String::isNotBlank) ?: return null
        return "https://en.wikipedia.org/wiki/${title.replace(' ', '_').encodeQuery()}"
    }

    private suspend fun lookupWikipediaSummary(articleUrl: String): WikipediaSummary? {
        val articleUri = try {
            java.net.URI(articleUrl)
        } catch (_: java.net.URISyntaxException) {
            return null
        }
        val host = articleUri.host?.lowercase(Locale.ROOT) ?: return null
        if (!articleUri.scheme.equals("https", ignoreCase = true) ||
            !(host == "wikipedia.org" || host.endsWith(".wikipedia.org"))
        ) return null
        val title = articleUri.rawPath
            ?.substringAfter("/wiki/", "")
            ?.takeIf(String::isNotBlank)
            ?: return null
        val payload = json(
            "https://$host/api/rest_v1/page/summary/$title",
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)",
            ),
        ) ?: return null
        if (payload.optString("type").equals("disambiguation", ignoreCase = true)) return null
        val description = (payload.opt("extract") as? String)
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?.trim()
            ?.let { text ->
                val end = MAX_DESCRIPTION_CHARS
                if (text.length > end && text[end - 1].isHighSurrogate()) text.take(end - 1) else text.take(end)
            }
            ?: return null
        val sourceUrl = payload.optJSONObject("content_urls")
            ?.optJSONObject("desktop")
            ?.optString("page")
            ?.takeIf(::isWikipediaArticleUrl)
            ?: articleUrl
        return WikipediaSummary(description, sourceUrl)
    }

    private suspend fun lookupWikipediaSummaryFromSearch(
        query: String, titles: Set<String> = setOf(query),
    ): WikipediaSummary? {
        val payload = json(
            "https://en.wikipedia.org/w/rest.php/v1/search/page?q=${query.encodeQuery()}&limit=5",
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)",
            ),
        ) ?: return null
        val pages = payload.optJSONArray("pages") ?: return null
        val expected = titles.map(::normalizeArtistName)
        val artistPage = (0 until pages.length())
            .asSequence()
            .mapNotNull(pages::optJSONObject)
            .firstOrNull { page ->
                normalizeArtistName(page.opt("title") as? String ?: return@firstOrNull false) in expected
            }
            ?: return null
        val pageKey = (artistPage.opt("key") as? String)
            ?.takeIf(String::isNotBlank)
            ?: artistPage.optString("title").replace(' ', '_')
        if (pageKey.isBlank()) return null
        return lookupWikipediaSummary("https://en.wikipedia.org/wiki/${pageKey.replace(' ', '_').encodeQuery()}")
    }

    data class AlbumLookup(val albums: List<ArtistDiscographyAlbum>, val complete: Boolean)

    suspend fun lookupAlbums(artistName: String, artistId: String? = null): AlbumLookup? {
        fun result(groups: JSONArray, complete: Boolean) =
            AlbumLookup(parseMusicBrainzArtistDiscography(groups, artistName), complete)
        val base = "https://musicbrainz.org/ws/2/release-group/"
        if (artistId != null && MUSICBRAINZ_ID_REGEX.matches(artistId)) {
            // Browse by artist identity, not just a name shared by multiple artists.
            val groups = JSONArray()
            while (true) {
                val page = musicBrainzJson(
                    "$base?artist=$artistId&type=album&release-group-status=website-default" +
                        "&inc=artist-credits&limit=100&offset=${groups.length()}&fmt=json",
                )
                val items = page?.optJSONArray("release-groups")
                if (items == null) {
                    if (groups.length() > 0) return result(groups, complete = false)
                    break
                }
                val start = groups.length()
                for (i in 0 until items.length()) items.optJSONObject(i)?.let { groups.put(it) }
                if (groups.length() >= page.optInt("release-group-count", groups.length())) {
                    return result(groups, complete = true)
                }
                if (groups.length() == start || groups.length() >= 1_000) {
                    return result(groups, complete = false)
                }
            }
        }
        val query = "artistname:\"${artistName.escapeLucenePhrase()}\" AND primarytype:album"
        val payload = musicBrainzJson("${base}?query=${query.encodeQuery()}&fmt=json&limit=100") ?: return null
        val groups = payload.optJSONArray("release-groups") ?: return null
        return result(groups, complete = true)
    }

    private suspend fun musicBrainzJson(url: String): JSONObject? {
        if (!onlineServicesEnabled()) return null
        beforeMusicBrainzRequest()
        return json(
            url,
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to "Elovaire/1.0 (https://github.com/droidbeauty/elovaire-music)",
            ),
            retryBusy = true,
        )
    }

    private suspend fun json(url: String, headers: Map<String, String>, retryBusy: Boolean = false): JSONObject? {
        return try {
            if (!onlineServicesEnabled()) return null
            var response = transport.get(
                url,
                headers,
                MAX_RESPONSE_BYTES,
                urlPolicy = PublicServiceUrlPolicy::artistMetadata,
            )
            if (retryBusy && (response.statusCode == 429 || response.statusCode == 503)) {
                val retryDelay = response.retryAfterMs ?: 1_500L
                if (retryDelay > 5_000L) return null
                delay(retryDelay.coerceAtLeast(1_100L))
                if (!onlineServicesEnabled()) return null
                beforeMusicBrainzRequest()
                if (!onlineServicesEnabled()) return null
                response = transport.get(
                    url,
                    headers,
                    MAX_RESPONSE_BYTES,
                    urlPolicy = PublicServiceUrlPolicy::artistMetadata,
                )
            }
            if (response.statusCode !in 200..299) return null
            JSONObject(response.body.toString(StandardCharsets.UTF_8))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private data class ArtistMetadata(val genres: List<String>, val wikipediaUrl: String?, val wikidataId: String?)
    private data class WikipediaSummary(val description: String, val sourceUrl: String)

    private companion object {
        const val MAX_RESPONSE_BYTES = 1024 * 1024
        const val MAX_DESCRIPTION_CHARS = 2_000
    }
}

private fun JSONArray.toStringList(): List<String> = buildList {
    for (index in 0 until length()) {
        val item = optJSONObject(index) ?: continue
        (item.opt("name") as? String)?.trim()?.takeIf(String::isNotBlank)?.let(::add)
    }
}

private fun JSONArray.toCachedGenres(): List<String> = buildList {
    for (index in 0 until length()) {
        val value = (opt(index) as? String)?.trim() ?: continue
        if (value.isNotEmpty() && value != "null") add(value)
    }
}

private fun isWikipediaArticleUrl(value: String): Boolean = try {
    val uri = java.net.URI(value)
    val host = uri.host?.lowercase(Locale.ROOT)
    uri.scheme.equals("https", ignoreCase = true) &&
        host != null && (host == "wikipedia.org" || host.endsWith(".wikipedia.org")) &&
        uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443) &&
        uri.rawPath?.startsWith("/wiki/") == true && uri.rawPath.length > 6
} catch (_: java.net.URISyntaxException) {
    false
}

private fun parseMusicBrainzArtistDiscography(
    groups: JSONArray,
    artistName: String,
): List<ArtistDiscographyAlbum> {
    val candidates = buildList {
        for (index in 0 until groups.length()) {
            val group = groups.optJSONObject(index) ?: continue
            val credits = group.optJSONArray("artist-credit")
            val artistNames = buildList {
                if (credits != null) {
                    for (creditIndex in 0 until credits.length()) {
                        val credit = credits.optJSONObject(creditIndex) ?: continue
                        (credit.opt("name") as? String)?.takeIf(String::isNotBlank)?.let(::add)
                        (credit.optJSONObject("artist")?.opt("name") as? String)
                            ?.takeIf(String::isNotBlank)
                            ?.let(::add)
                    }
                }
            }
            add(
                MusicBrainzReleaseGroup(
                    title = group.opt("title") as? String ?: continue,
                    primaryType = group.optString("primary-type"),
                    firstReleaseDate = group.optString("first-release-date"),
                    artistNames = artistNames,
                    releaseGroupId = group.optString("id").takeIf(MUSICBRAINZ_ID_REGEX::matches),
                ),
            )
        }
    }
    return selectMusicBrainzArtistDiscography(artistName, candidates).distinctBy { it.releaseGroupId ?: it }
}

internal fun selectMusicBrainzArtistDiscography(
    artistName: String,
    groups: List<MusicBrainzReleaseGroup>,
): List<ArtistDiscographyAlbum> {
    val expectedArtist = normalizeArtistName(artistName)
    val albums = LinkedHashMap<String, ArtistDiscographyAlbum>()
    groups.forEach { group ->
        if (!group.primaryType.equals("Album", ignoreCase = true)) return@forEach
        if (group.artistNames.none { it == artistName || normalizeArtistName(it) == expectedArtist }) return@forEach
        val title = group.title.trim().takeIf(String::isNotEmpty) ?: return@forEach
        val date = group.firstReleaseDate
            ?.takeIf(::validReleaseDate)
        albums.putIfAbsent(
            normalizeArtistName(title) + "|" + date.orEmpty(),
            ArtistDiscographyAlbum(title, date, group.releaseGroupId),
        )
    }
    val keys = albums.values.mapTo(ArrayList(albums.size)) { it to it.title.lowercase(Locale.ROOT) }
    keys.sortWith { a, b ->
        val dateOrder = compareValues(b.first.firstReleaseDate, a.first.firstReleaseDate)
        if (dateOrder != 0) dateOrder else a.second.compareTo(b.second)
    }
    return keys.map { it.first }
}

private fun JSONArray.toArtistAlbums(): List<ArtistDiscographyAlbum> = buildList {
    for (index in 0 until length()) {
        val album = optJSONObject(index) ?: continue
        val title = (album.opt("title") as? String)?.trim()?.takeIf(String::isNotEmpty) ?: continue
        val date = album.optString("date")
            .takeIf(::validReleaseDate)
        add(ArtistDiscographyAlbum(title, date, album.optString("group").takeIf(MUSICBRAINZ_ID_REGEX::matches)))
    }
}

private fun normalizeArtistName(value: String): String {
    val text = value.trim().lowercase(Locale.ROOT)
    if ("  " !in text && text.all { it in ' '..'~' }) return text
    return text.replace(ARTIST_WHITESPACE, " ")
}

private fun String.escapeLucenePhrase(): String = replace("\\", "\\\\").replace("\"", "\\\"")

private fun String.encodeQuery(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.name())

internal fun String.artistCacheKey(): String = MessageDigest.getInstance("SHA-256")
    .digest(toByteArray(StandardCharsets.UTF_8))
    .toHexString()

private val ARTIST_WHITESPACE = Regex("\\s+")
private fun validReleaseDate(value: String): Boolean {
    if (value.length != 4 && value.length != 7 && value.length != 10) return false
    for (index in value.indices) {
        if (index == 4 || index == 7) {
            if (value[index] != '-') return false
        } else if (value[index] !in '0'..'9') return false
    }
    fun pair(i: Int) = (value[i] - '0') * 10 + (value[i + 1] - '0')
    val year = pair(0) * 100 + pair(2)
    if (year == 0) return false
    if (value.length == 4) return true
    val month = pair(5)
    if (month !in 1..12) return false
    if (value.length == 7) return true
    return pair(8) in 1..java.time.Month.of(month).length(java.time.Year.isLeap(year.toLong()))
}

internal val MUSICBRAINZ_ID_REGEX = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
private val WIKIDATA_ID_REGEX = Regex("Q[1-9][0-9]*")

private const val MAX_ARTIST_NAME_LENGTH = 200
