package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.data.network.BoundedHttpTransport
import elovaire.music.droidbeauty.app.data.network.PublicServiceUrlPolicy
import elovaire.music.droidbeauty.app.data.audio.EmbeddedDescriptionMetadata
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.LinkedHashMap
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONException
import org.json.JSONObject

internal interface AudiobookDescriptionReader {
    suspend fun description(book: Audiobook): String?
}

internal data class AudiobookLookupMetadata(
    val title: String,
    val author: String?,
    val releaseYear: Int?,
    val identifiers: Set<String> = emptySet(),
)

internal data class AudiobookDescriptionCandidate(
    val title: String,
    val subtitle: String? = null,
    val authors: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val description: String? = null,
    val identifier: String? = null,
    val providerKey: String? = null,
)

internal sealed interface AudiobookDescriptionProviderResult {
    data class Found(val description: String) : AudiobookDescriptionProviderResult
    data object NoMatch : AudiobookDescriptionProviderResult
    data object TemporaryFailure : AudiobookDescriptionProviderResult
}

internal interface AudiobookDescriptionProvider {
    suspend fun lookup(metadata: AudiobookLookupMetadata): AudiobookDescriptionProviderResult
}

/** Fetches bounded public book descriptions after conservative metadata matching. */
internal class GoogleBooksAudiobookDescriptionReader internal constructor(
    private val googleBooks: AudiobookDescriptionProvider,
    private val openLibrary: AudiobookDescriptionProvider,
    private val onlineServicesEnabled: () -> Boolean = { true },
) : AudiobookDescriptionReader {
    constructor(transport: BoundedHttpTransport = BoundedHttpTransport(
        connectTimeoutMs = 6_000,
        readTimeoutMs = 8_000,
    ), onlineServicesEnabled: () -> Boolean = { true }) : this(
        googleBooks = GoogleBooksDescriptionProvider(transport),
        openLibrary = OpenLibraryDescriptionProvider(transport, onlineServicesEnabled),
        onlineServicesEnabled = onlineServicesEnabled,
    )

    private sealed interface DescriptionClaim {
        data class Cached(val value: String?) : DescriptionClaim
        data class Await(val deferred: CompletableDeferred<String?>) : DescriptionClaim
        data class Owner(val deferred: CompletableDeferred<String?>) : DescriptionClaim
    }

    private sealed interface CacheEntry {
        data class Found(val value: String) : CacheEntry
        data object NoMatch : CacheEntry
    }

    private data class FetchResult(
        val value: String?,
        val cacheable: Boolean,
    )

    private val cacheLock = Any()
    private val descriptionCache = LinkedHashMap<String, CacheEntry>(CACHE_CAPACITY, 0.75f, true)
    private val inFlight = mutableMapOf<String, CompletableDeferred<String?>>()

    override suspend fun description(book: Audiobook): String? {
        book.description
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { return it }

        if (!onlineServicesEnabled()) return null
        val metadata = book.lookupMetadata()
        if (metadata.title.isBlank()) return null
        val key = descriptionKey(metadata)
        val claim = synchronized(cacheLock) {
            descriptionCache[key]?.let { entry ->
                DescriptionClaim.Cached((entry as? CacheEntry.Found)?.value)
            } ?: inFlight[key]?.let(DescriptionClaim::Await)
                ?: CompletableDeferred<String?>().let { deferred ->
                    inFlight[key] = deferred
                    DescriptionClaim.Owner(deferred)
                }
        }
        when (claim) {
            is DescriptionClaim.Cached -> return claim.value
            is DescriptionClaim.Await -> return try {
                claim.deferred.await().takeIf { onlineServicesEnabled() }
            } catch (_: CancellationException) {
                // A cancelled owner releases its claim before waking independent readers.
                currentCoroutineContext().ensureActive()
                description(book)
            }
            is DescriptionClaim.Owner -> Unit
        }

        val deferred = claim.deferred
        val result = runCatching {
            val fetched = fetchDescription(metadata)
            currentCoroutineContext().ensureActive()
            if (fetched.cacheable && onlineServicesEnabled()) {
                synchronized(cacheLock) {
                    descriptionCache[key] = if (fetched.value == null) {
                        CacheEntry.NoMatch
                    } else {
                        CacheEntry.Found(fetched.value)
                    }
                    while (descriptionCache.size > CACHE_CAPACITY) {
                        descriptionCache.remove(descriptionCache.entries.iterator().next().key)
                    }
                }
            }
            fetched.value.takeIf { onlineServicesEnabled() }
        }
        // Remove the claim before a resumed waiter can retry on this same thread.
        synchronized(cacheLock) { inFlight.remove(key, deferred) }
        return result
            .onSuccess(deferred::complete)
            .onFailure(deferred::completeExceptionally)
            .getOrThrow()
    }

    private suspend fun fetchDescription(metadata: AudiobookLookupMetadata): FetchResult {
        if (!onlineServicesEnabled()) return FetchResult(null, cacheable = false)
        val google = googleBooks.lookup(metadata)
        if (!onlineServicesEnabled()) return FetchResult(null, cacheable = false)
        if (google is AudiobookDescriptionProviderResult.Found) {
            return FetchResult(google.description, cacheable = true)
        }
        if (!onlineServicesEnabled()) return FetchResult(null, cacheable = false)
        val openLibraryResult = openLibrary.lookup(metadata)
        if (!onlineServicesEnabled()) return FetchResult(null, cacheable = false)
        return when (openLibraryResult) {
            is AudiobookDescriptionProviderResult.Found -> FetchResult(openLibraryResult.description, true)
            AudiobookDescriptionProviderResult.NoMatch -> FetchResult(
                value = null,
                cacheable = google is AudiobookDescriptionProviderResult.NoMatch,
            )
            AudiobookDescriptionProviderResult.TemporaryFailure -> FetchResult(null, cacheable = false)
        }
    }

    private fun Audiobook.lookupMetadata(): AudiobookLookupMetadata {
        return AudiobookLookupMetadata(
            title = title.trim(),
            author = author.trim().takeIf { it.isMeaningfulBookAuthor() },
            releaseYear = uniqueReleaseYear(),
        )
    }

    private fun descriptionKey(metadata: AudiobookLookupMetadata): String = buildString {
        append(normalizeAudiobookMetadataText(metadata.title))
        append('|')
        append(normalizeAudiobookMetadataText(metadata.author.orEmpty()))
        append('|')
        append(metadata.releaseYear ?: 0)
        append('|')
        append(metadata.identifiers.sorted().joinToString(","))
    }

    private companion object {
        const val CACHE_CAPACITY = 32
    }
}

internal class GoogleBooksDescriptionProvider(
    private val transport: BoundedHttpTransport,
) : AudiobookDescriptionProvider {
    override suspend fun lookup(metadata: AudiobookLookupMetadata): AudiobookDescriptionProviderResult {
        val query = buildString {
            val isbn = metadata.identifiers.firstNotNullOfOrNull(::normalizeIsbn)
            if (isbn != null) {
                append("isbn:").append(isbn)
            } else {
                append("intitle:\"").append(metadata.title).append('\"')
                metadata.author?.takeIf(String::isMeaningfulBookAuthor)?.let { author ->
                    append(" inauthor:\"").append(author).append('\"')
                }
            }
        }
        val url = "https://www.googleapis.com/books/v1/volumes?q=${query.encodeQuery()}&maxResults=10&printType=books"
        return try {
            val response = transport.get(
                rawUrl = url,
                headers = mapOf(
                    "Accept" to "application/json",
                    "User-Agent" to "Elovaire/1.0",
                ),
                maxBytes = MAX_RESPONSE_BYTES,
                urlPolicy = PublicServiceUrlPolicy::audiobookMetadata,
            )
            if (response.statusCode !in 200..299) {
                AudiobookDescriptionProviderResult.TemporaryFailure
            } else {
                val candidate = AudiobookDescriptionMatcher.select(
                    metadata,
                    parseGoogleBooksCandidates(String(response.body, StandardCharsets.UTF_8)),
                )
                candidate?.description?.let(AudiobookDescriptionProviderResult::Found)
                    ?: AudiobookDescriptionProviderResult.NoMatch
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: JSONException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: SecurityException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: IllegalArgumentException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: IllegalStateException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 512 * 1024
    }
}

internal class OpenLibraryDescriptionProvider(
    private val transport: BoundedHttpTransport,
    private val onlineServicesEnabled: () -> Boolean = { true },
) : AudiobookDescriptionProvider {
    override suspend fun lookup(metadata: AudiobookLookupMetadata): AudiobookDescriptionProviderResult {
        if (!onlineServicesEnabled()) return AudiobookDescriptionProviderResult.TemporaryFailure
        val queryParameters = buildList {
            val isbn = metadata.identifiers.firstNotNullOfOrNull(::normalizeIsbn)
            if (isbn != null) {
                add("isbn=${isbn.encodeQuery()}")
            } else {
                add("title=${metadata.title.encodeQuery()}")
                metadata.author?.let { add("author=${it.encodeQuery()}") }
            }
            add("limit=8")
            add("fields=key,title,subtitle,author_name,first_publish_year")
        }.joinToString("&")
        return try {
            val search = transport.get(
                rawUrl = "https://openlibrary.org/search.json?$queryParameters",
                headers = mapOf("Accept" to "application/json", "User-Agent" to "Elovaire/1.0"),
                maxBytes = SEARCH_RESPONSE_BYTES,
                urlPolicy = PublicServiceUrlPolicy::audiobookMetadata,
            )
            if (search.statusCode !in 200..299) return AudiobookDescriptionProviderResult.TemporaryFailure
            val candidate = AudiobookDescriptionMatcher.selectWithoutDescription(
                metadata,
                parseOpenLibraryCandidates(String(search.body, StandardCharsets.UTF_8)),
            ) ?: return AudiobookDescriptionProviderResult.NoMatch
            val workKey = candidate.providerKey
                ?: return AudiobookDescriptionProviderResult.NoMatch
            if (!onlineServicesEnabled()) return AudiobookDescriptionProviderResult.TemporaryFailure
            val work = transport.get(
                rawUrl = "https://openlibrary.org$workKey.json",
                headers = mapOf("Accept" to "application/json", "User-Agent" to "Elovaire/1.0"),
                maxBytes = WORK_RESPONSE_BYTES,
                urlPolicy = PublicServiceUrlPolicy::audiobookMetadata,
            )
            if (work.statusCode !in 200..299) return AudiobookDescriptionProviderResult.TemporaryFailure
            parseOpenLibraryDescription(String(work.body, StandardCharsets.UTF_8), workKey)
                ?.let(AudiobookDescriptionProviderResult::Found)
                ?: AudiobookDescriptionProviderResult.NoMatch
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: JSONException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: SecurityException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: IllegalArgumentException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        } catch (_: IllegalStateException) {
            AudiobookDescriptionProviderResult.TemporaryFailure
        }
    }

    private companion object {
        const val SEARCH_RESPONSE_BYTES = 256 * 1024
        const val WORK_RESPONSE_BYTES = 256 * 1024
    }
}

internal object AudiobookDescriptionMatcher {
    fun select(
        metadata: AudiobookLookupMetadata,
        candidates: List<AudiobookDescriptionCandidate>,
    ): AudiobookDescriptionCandidate? = bestMatch(metadata, candidates, requireDescription = true)

    fun selectWithoutDescription(
        metadata: AudiobookLookupMetadata,
        candidates: List<AudiobookDescriptionCandidate>,
    ): AudiobookDescriptionCandidate? = bestMatch(metadata, candidates, requireDescription = false)

    private class Request(metadata: AudiobookLookupMetadata) {
        val identifiers = metadata.identifiers.mapNotNull(::normalizeIsbn).toSet()
        val title = normalizeAudiobookMetadataText(metadata.title)
        val author = metadata.author?.takeIf(String::isMeaningfulBookAuthor)?.let(::normalizeAudiobookMetadataText)
        val releaseYear = metadata.releaseYear
    }

    private fun bestMatch(
        metadata: AudiobookLookupMetadata,
        candidates: List<AudiobookDescriptionCandidate>,
        requireDescription: Boolean,
    ): AudiobookDescriptionCandidate? {
        val request = Request(metadata)
        var best: AudiobookDescriptionCandidate? = null
        var bestScore = Int.MIN_VALUE
        for (candidate in candidates) {
            if (requireDescription && candidate.description.isNullOrBlank()) continue
            val score = score(request, candidate) ?: continue
            if (score > bestScore || (score == bestScore && candidate.title > best?.title.orEmpty())) {
                best = candidate
                bestScore = score
            }
        }
        return best
    }

    private fun score(metadata: Request, candidate: AudiobookDescriptionCandidate): Int? {
        val requestedIdentifiers = metadata.identifiers
        val candidateIdentifier = candidate.identifier?.let(::normalizeIsbn)
        if (requestedIdentifiers.isNotEmpty() && candidateIdentifier != null) {
            if (candidateIdentifier in requestedIdentifiers) return 1_000
            return null
        }
        val requestedTitle = metadata.title
        val candidateTitle = normalizeAudiobookMetadataText(candidate.title)
        if (requestedTitle.isBlank() || candidateTitle.isBlank()) return null
        if (metadata.author == null && requestedTitle != candidateTitle) return null
        val editionText = if (candidate.subtitle.isNullOrEmpty()) candidateTitle
            else normalizeAudiobookMetadataText("${candidate.title} ${candidate.subtitle}")
        if (EDITION_WORDS.any { it in editionText && it !in requestedTitle }) return null

        val titleScore = titleScore(requestedTitle, candidateTitle, candidate) ?: return null
        val authorScore = scoreAuthorAndYear(metadata, candidate) ?: return null
        return titleScore + authorScore
    }

    private fun scoreAuthorAndYear(metadata: Request, candidate: AudiobookDescriptionCandidate): Int? {
        val requestedAuthor = metadata.author
        val candidateAuthors = candidate.authors.filter(String::isMeaningfulBookAuthor)
        val authorScore = when {
            requestedAuthor == null && candidateAuthors.isEmpty() -> 90
            requestedAuthor == null -> 0
            candidateAuthors.isEmpty() -> 0
            else -> candidateAuthors.maxOfOrNull { authorScore(requestedAuthor, it) } ?: 0
        }
        if (requestedAuthor != null && authorScore < MIN_AUTHOR_SCORE) return null
        if (metadata.releaseYear != null && candidate.releaseYear != null &&
            kotlin.math.abs(metadata.releaseYear.toLong() - candidate.releaseYear) > MAX_YEAR_DISTANCE
        ) return null
        if (requestedAuthor == null && candidateAuthors.isNotEmpty() &&
            (metadata.releaseYear == null || candidate.releaseYear == null)
        ) return null
        return authorScore
    }

    private fun titleScore(requested: String, candidate: String, book: AudiobookDescriptionCandidate): Int? {
        if (requested == candidate) return 100
        val candidateBase = book.title
            .substringBefore(':')
            .substringBefore(" - ")
        if (candidateBase != book.title && normalizeAudiobookMetadataText(candidateBase) == requested) {
            return if (book.subtitle.isNullOrBlank()) 95 else 98
        }
        if (requested.length == candidate.length && ' ' in requested &&
            requested.split(' ').sorted() == candidate.split(' ').sorted()
        ) return 96
        return null
    }

    private fun authorScore(first: String, candidate: String): Int {
        val second = normalizeAudiobookMetadataText(candidate)
        if (first == second) return 100
        val requested = first.split(' ')
        val actual = second.split(' ')
        if (requested.size != actual.size || requested.size < 2) return 0
        if (requested.sorted() == actual.sorted()) return 94
        if (requested.last() != actual.last()) return 0
        for (index in 0 until requested.lastIndex) {
            val left = requested[index]
            val right = actual[index]
            if (left != right && (left.firstOrNull() != right.firstOrNull() || minOf(left.length, right.length) != 1)) return 0
        }
        return 88
    }

    private const val MIN_AUTHOR_SCORE = 88
    private const val MAX_YEAR_DISTANCE = 2
    private val EDITION_WORDS = setOf(
        "study guide",
        "summary",
        "workbook",
        "companion",
        "analysis",
        "cliff notes",
        "cliffsnotes",
        "sparknotes",
        "boxed set",
        "box set",
    )
}

private fun Audiobook.uniqueReleaseYear(): Int? {
    var year: Int? = null
    for (part in parts) {
        val known = part.song.releaseYear?.takeIf { it in 1..9999 } ?: continue
        if (year != null && year != known) return null
        year = known
    }
    return year
}

internal fun parseGoogleBooksCandidates(body: String): List<AudiobookDescriptionCandidate> {
    val root = JSONObject(body)
    if (!root.has("items") && root.optString("totalItems") == "0") return emptyList()
    val items = root.getJSONArray("items")
    val candidates = (0 until items.length()).mapNotNull { index ->
        val volumeInfo = items.optJSONObject(index)?.optJSONObject("volumeInfo") ?: return@mapNotNull null
        if (!volumeInfo.isNull("description") && volumeInfo.opt("description") !is String) return@mapNotNull null
        AudiobookDescriptionCandidate(
            title = (volumeInfo.opt("title") as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
            subtitle = (volumeInfo.opt("subtitle") as? String)?.takeIf(String::isNotBlank),
            authors = volumeInfo.optStringArray("authors"),
            releaseYear = volumeInfo.optString("publishedDate").firstYear(),
            description = (volumeInfo.opt("description") as? String)?.let(::normalizeBookDescription),
            identifier = volumeInfo.optJSONArray("industryIdentifiers")
                ?.optJSONObject(0)
                ?.optString("identifier")
                ?.takeIf(String::isNotBlank),
        )
    }
    if (candidates.isEmpty() && (items.length() > 0 || (root.optLong("totalItems", 0) > 0))) {
        throw JSONException("Invalid Google Books results")
    }
    return candidates
}

private fun parseOpenLibraryCandidates(body: String): List<AudiobookDescriptionCandidate> {
    val root = JSONObject(body)
    val docs = root.getJSONArray("docs")
    if (docs.length() == 0 && root.optLong("numFound", 0L) > 0) throw JSONException("Incomplete Open Library page")
    val candidates = (0 until docs.length()).mapNotNull { index ->
        val doc = docs.optJSONObject(index) ?: return@mapNotNull null
        AudiobookDescriptionCandidate(
            title = (doc.opt("title") as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
            subtitle = (doc.opt("subtitle") as? String)?.takeIf(String::isNotBlank),
            authors = doc.optStringArray("author_name"),
            releaseYear = doc.optString("first_publish_year").toIntOrNull()?.takeIf { it in 1..9999 },
            providerKey = (doc.opt("key") as? String)?.takeIf(WORK_KEY_REGEX::matches) ?: return@mapNotNull null,
        )
    }
    if (docs.length() > 0 && candidates.isEmpty()) throw JSONException("Invalid Open Library results")
    return candidates
}

private fun parseOpenLibraryDescription(body: String, workKey: String): String? {
    val root = JSONObject(body)
    if (root.has("key") && root.opt("key") != workKey) throw JSONException("Unexpected Open Library work")
    if (root.isNull("description")) return null
    val value = root.opt("description")
    val description = (if (value is JSONObject) value.opt("value") else value) as? String
        ?: throw JSONException("Invalid Open Library description")
    return normalizeBookDescription(description)
}

private fun org.json.JSONObject.optStringArray(name: String): List<String> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { (array.opt(it) as? String)?.takeIf(String::isNotBlank) }
}

private val WORK_KEY_REGEX = Regex("^/works/[A-Za-z0-9_-]+$")
private val PUBLICATION_YEAR = Regex("\\b\\d{4}\\b")
private val COMBINING_MARKS = Regex("\\p{M}+")
private val WORD_SEPARATORS = Regex("[^\\p{L}\\p{Nd}]+")

private fun String.firstYear(): Int? = PUBLICATION_YEAR.find(this)?.value?.toIntOrNull()

internal fun normalizeAudiobookMetadataText(value: String): String {
    if (value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == ' ' } && "  " !in value) {
        return value.trim().lowercase(Locale.ROOT)
    }
    val unaccented = if (value.all { it.code < 128 }) value else {
        Normalizer.normalize(value, Normalizer.Form.NFKD).replace(COMBINING_MARKS, "")
    }
    return unaccented.lowercase(Locale.ROOT).replace(WORD_SEPARATORS, " ").trim()
}

private val DESCRIPTION_BREAK = Regex("""<br\s*/?>|</(?:p|div|li)>""", RegexOption.IGNORE_CASE)
private val DESCRIPTION_TAG = Regex("<[^<>]*>")
private val DESCRIPTION_ENTITY = Regex("""&(?:nbsp|amp|lt|gt|quot|apos|#(?:x[0-9a-f]+|[0-9]+));""", RegexOption.IGNORE_CASE)
private val DESCRIPTION_SPACES = Regex("""[ \t\x0B\f\r]+""")
private val DESCRIPTION_LINES = Regex("""\n{3,}""")

private fun normalizeBookDescription(value: String): String? {
    val plain = if ('<' in value) value.replace(DESCRIPTION_BREAK, "\n").replace(DESCRIPTION_TAG, " ") else value
    val decoded = if ('&' !in plain) plain else DESCRIPTION_ENTITY.replace(plain) { match ->
        when (val entity = match.value.lowercase(Locale.ROOT)) {
            "&nbsp;" -> " "
            "&amp;" -> "&"
            "&lt;" -> "<"
            "&gt;" -> ">"
            "&quot;" -> "\""
            "&apos;" -> "'"
            else -> {
                val hex = entity[2] == 'x'
                val point = entity.substring(if (hex) 3 else 2, entity.lastIndex).toIntOrNull(if (hex) 16 else 10)
                if (point == null || !Character.isValidCodePoint(point) || point in 0xD800..0xDFFF || point == 0) {
                    match.value
                } else String(Character.toChars(point))
            }
        }
    }
    val normalized = decoded.replace(DESCRIPTION_SPACES, " ").replace(DESCRIPTION_LINES, "\n\n").trim()
    val max = EmbeddedDescriptionMetadata.MAX_CHARACTERS
    val end = if (normalized.length > max && normalized[max - 1].isHighSurrogate()) max - 1 else max
    return normalized.take(end).trimEnd().takeIf(String::isNotBlank)
}

private fun String.encodeQuery(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.name())

private fun String.isMeaningfulBookAuthor(): Boolean = isNotBlank() &&
    !equals("Unknown Author", ignoreCase = true) &&
    !equals("Unknown Artist", ignoreCase = true)

private fun normalizeIsbn(value: String): String? {
    val normalized = value
        .replace("-", "")
        .replace(" ", "")
        .uppercase(Locale.ROOT)
    if (normalized.length == 10 && normalized.withIndex().all { (index, character) ->
            character.isDigit() || (character == 'X' && index == 9)
        }
    ) {
        val valid = normalized.mapIndexed { index, character ->
            (if (character == 'X') 10 else character.digitToInt()) * (10 - index)
        }.sum() % 11 == 0
        return normalized.takeIf { valid }
    }
    if (normalized.length == 13 && normalized.all(Char::isDigit)) {
        val checksum = normalized.mapIndexed { index, character ->
            character.digitToInt() * if (index % 2 == 0) 1 else 3
        }.sum()
        return normalized.takeIf { checksum % 10 == 0 }
    }
    return null
}
