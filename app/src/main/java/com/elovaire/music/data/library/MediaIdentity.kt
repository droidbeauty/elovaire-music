package elovaire.music.droidbeauty.app.data.library

import android.net.Uri
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.network.NetworkPathPolicy
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import java.util.Locale
import java.security.MessageDigest

internal sealed interface MediaSourceIdentity {
    val stableKey: String

    data class MediaStoreItem(
        val volumeName: String,
        val mediaId: Long,
    ) : MediaSourceIdentity {
        override val stableKey: String = "mediastore:$volumeName:$mediaId"
    }

    data class SafDocument(
        val authority: String,
        val documentId: String,
        val treeId: String?,
    ) : MediaSourceIdentity {
        override val stableKey: String = "saf:$authority:$documentId"
    }

    data class DirectFile(
        val canonicalPath: String,
    ) : MediaSourceIdentity {
        override val stableKey: String = "file:$canonicalPath"
    }

    data class NetworkFile(
        val sourceId: String,
        val relativePath: String,
    ) : MediaSourceIdentity {
        override val stableKey: String = "network:$sourceId:${NetworkPathPolicy.normalizeRelativePath(relativePath)}"
    }

    data class NetworkServerItem(val sourceId: String, val itemId: String) : MediaSourceIdentity {
        override val stableKey: String = "network-item:${sourceId.length}:$sourceId${itemId.length}:$itemId"
    }
}

internal data class MediaRevision(
    val modifiedAtMs: Long?,
    val sizeBytes: Long?,
    val providerGeneration: Long?,
    val metadataRevision: Long,
) {
    val stableKey: String = "${modifiedAtMs.orEmptyRevisionPart()}:${sizeBytes.orEmptyRevisionPart()}:" +
        "${providerGeneration.orEmptyRevisionPart()}:$metadataRevision"
}

/**
 * Portable identity for user-owned references. It deliberately contains no MediaStore/SAF
 * locator, because those identifiers are allowed to change when storage is rebuilt or moved.
 */
internal data class TrackMatchIdentity(
    val version: Int = TRACK_MATCH_IDENTITY_VERSION,
    val sizeBytes: Long?,
    val durationMs: Long?,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val normalizedAlbum: String,
    val normalizedAlbumArtist: String?,
    val normalizedFileName: String?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val sourceStableKey: String? = null,
)

internal data class PortableMediaIdentityProjection(
    val revision: String,
    val identitiesBySongId: Map<Long, TrackMatchIdentity>,
)

internal enum class TrackMatchConfidence {
    Exact,
    Strong,
    Probable,
    Ambiguous,
    NoMatch,
}

internal data class TrackMatchResolution(
    val confidence: TrackMatchConfidence,
    val song: Song? = null,
)

internal object MediaIdentityResolver {
    fun mediaStore(volumeName: String?, mediaId: Long?): MediaSourceIdentity.MediaStoreItem? =
        withMediaStoreIdentity(volumeName, mediaId, MediaSourceIdentity::MediaStoreItem)

    private inline fun <T> withMediaStoreIdentity(
        volumeName: String?,
        mediaId: Long?,
        result: (String, Long) -> T,
    ): T? {
        val volume = volumeName.normalizedIdentityPart() ?: return null
        val id = mediaId?.takeIf { it > 0L } ?: return null
        return result(volume, id)
    }

    fun mediaStoreVolume(uri: Uri): String? {
        if (!uri.scheme.equals("content", ignoreCase = true) || !uri.authority.equals("media", ignoreCase = true)) return null
        return audioIdentity(uri) { volume, _ -> volume }
    }

    private inline fun <T> audioIdentity(uri: Uri, result: (String, Long) -> T): T? {
        val segments = uri.pathSegments
        if (segments.size != 4 || segments[1] != "audio" || segments[2] != "media") return null
        return withMediaStoreIdentity(segments[0], segments[3].toLongOrNull(), result)
    }

    fun safDocument(
        authority: String?,
        documentId: String?,
        treeId: String? = null,
    ): MediaSourceIdentity.SafDocument? {
        val normalizedAuthority = authority.normalizedIdentityPart() ?: return null
        val normalizedDocumentId = documentId.opaqueIdentityPart() ?: return null
        return MediaSourceIdentity.SafDocument(
            authority = normalizedAuthority,
            documentId = normalizedDocumentId,
            treeId = treeId.opaqueIdentityPart(),
        )
    }

    fun directFile(path: String?): MediaSourceIdentity.DirectFile? {
        val normalizedPath = LibrarySongDuplicateResolver.normalizedRealPath(path) ?: return null
        return MediaSourceIdentity.DirectFile(normalizedPath)
    }

    fun resolve(song: Song): MediaSourceIdentity? {
        if (NetworkResourceUri.isNetworkUri(song.uri)) {
            val sourceId = NetworkResourceUri.sourceId(song.uri)
            val path = NetworkResourceUri.path(song.uri)
            if (sourceId != null && path != null) return MediaSourceIdentity.NetworkFile(sourceId, path)
            val itemId = NetworkResourceUri.itemId(song.uri)
            if (sourceId != null && itemId != null) return MediaSourceIdentity.NetworkServerItem(sourceId, itemId)
        }
        resolveContentUri(song.uri)?.let { return it }
        if (!song.uri.scheme.isNullOrEmpty() && !song.uri.scheme.equals("file", ignoreCase = true)) return null
        return directFile(song.libraryPath ?: song.uri.path)
    }

    fun trackMatchIdentity(
        song: Song,
        sizeBytes: Long? = null,
        includeSourceStableKey: Boolean = true,
    ): TrackMatchIdentity = trackMatchIdentity(song, sizeBytes, includeSourceStableKey, String::matchIdentityText)

    private inline fun trackMatchIdentity(
        song: Song,
        sizeBytes: Long?,
        includeSourceStableKey: Boolean,
        normalizeMetadata: (String) -> String,
    ): TrackMatchIdentity {
        return TrackMatchIdentity(
            sizeBytes = sizeBytes?.takeIf { it >= 0L },
            durationMs = song.durationMs.takeIf { it > 0L },
            normalizedTitle = song.title.matchIdentityText(),
            normalizedArtist = normalizeMetadata(song.artist),
            normalizedAlbum = normalizeMetadata(song.album),
            normalizedAlbumArtist = song.albumArtist?.let(normalizeMetadata),
            normalizedFileName = song.fileName.matchIdentityText().takeIf(String::isNotBlank),
            trackNumber = song.trackNumber.takeIf { it > 0 },
            discNumber = song.discNumber.takeIf { it > 0 },
            sourceStableKey = if (includeSourceStableKey) stableKey(song) else null,
        )
    }

    /** Revision for the exact locator-free projection consumed by portable user-data backup. */
    fun portableIdentityRevision(songs: List<Song>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val appender = PortableIdentityDigestAppender(digest)
        val metadata = HashMap<String, String>()
        fun normalize(value: String): String = metadata.getOrPut(value) { value.matchIdentityText() }

        songs.sortedWith { left, right ->
            val order = left.id.compareTo(right.id)
            if (order != 0) order else stableKey(left).compareTo(stableKey(right))
        }.forEach { song ->
            appender.appendLong(song.id)
            appender.appendInt(TRACK_MATCH_IDENTITY_VERSION)
            appender.appendNullableLong(null)
            appender.appendNullableLong(song.durationMs.takeIf { it > 0L })
            appender.appendString(song.title.matchIdentityText())
            appender.appendString(normalize(song.artist))
            appender.appendString(normalize(song.album))
            appender.appendString(song.albumArtist?.let(::normalize).orEmpty())
            appender.appendString(song.fileName.matchIdentityText().takeIf(String::isNotBlank).orEmpty())
            appender.appendNullableInt(song.trackNumber.takeIf { it > 0 })
            appender.appendNullableInt(song.discNumber.takeIf { it > 0 })
        }
        appender.finish()
        return digest.digest().let { bytes ->
            buildString(bytes.size * 2) {
                bytes.forEach { byte ->
                    val value = byte.toInt() and 0xff
                    append(HEX_DIGITS[value ushr 4])
                    append(HEX_DIGITS[value and 0x0f])
                }
            }
        }
    }

    fun portableIdentityProjection(
        songs: List<Song>,
        revision: String = portableIdentityRevision(songs),
    ): PortableMediaIdentityProjection {
        val metadata = HashMap<String, String>()
        val identities = songs.associateBy(Song::id) { song ->
            trackMatchIdentity(song, sizeBytes = null, includeSourceStableKey = false) { value ->
                metadata.getOrPut(value) { value.matchIdentityText() }
            }
        }
        return PortableMediaIdentityProjection(revision, identities)
    }

    fun portableIdentityChanged(before: Song, after: Song): Boolean {
        return before.id != after.id ||
            before.durationMs.takeIf { it > 0L } != after.durationMs.takeIf { it > 0L } ||
            !before.title.hasSameMatchIdentity(after.title) ||
            !before.artist.hasSameMatchIdentity(after.artist) ||
            !before.album.hasSameMatchIdentity(after.album) ||
            !before.albumArtist.orEmpty().hasSameMatchIdentity(after.albumArtist.orEmpty()) ||
            (before.fileName != after.fileName &&
                before.fileName.matchIdentityText().takeIf(String::isNotBlank).orEmpty() !=
                after.fileName.matchIdentityText().takeIf(String::isNotBlank).orEmpty()) ||
            before.trackNumber.takeIf { it > 0 } != after.trackNumber.takeIf { it > 0 } ||
            before.discNumber.takeIf { it > 0 } != after.discNumber.takeIf { it > 0 }
    }

    /** Resolves only a unique candidate; an equally good duplicate remains ambiguous. */
    fun resolveTrackMatch(
        identity: TrackMatchIdentity,
        songs: List<Song>,
    ): TrackMatchResolution {
        if (identity.version != TRACK_MATCH_IDENTITY_VERSION) {
            return TrackMatchResolution(TrackMatchConfidence.NoMatch)
        }
        identity.sourceStableKey?.let { sourceKey ->
            var exactSong: Song? = null
            val mediaId = if (sourceKey.startsWith("mediastore:")) sourceKey.substringAfterLast(':').toLongOrNull() else null
            for (song in songs) {
                if (mediaId != null && song.uri.lastPathSegment?.toLongOrNull() != mediaId) continue
                if (stableKey(song) != sourceKey) continue
                if (exactSong != null) return TrackMatchResolution(TrackMatchConfidence.Ambiguous)
                exactSong = song
            }
            if (exactSong != null) return TrackMatchResolution(TrackMatchConfidence.Exact, exactSong)
        }
        var bestSong: Song? = null
        var bestScore: Int? = null
        var tied = false
        for (song in songs) {
            val score = trackMatchScore(identity, song) ?: continue
            when {
                bestScore == null || score > bestScore -> {
                    bestSong = song
                    bestScore = score
                    tied = false
                }
                score == bestScore -> tied = true
            }
        }
        if (bestSong == null || tied) {
            return if (bestSong == null) {
                TrackMatchResolution(TrackMatchConfidence.NoMatch)
            } else {
                TrackMatchResolution(TrackMatchConfidence.Ambiguous)
            }
        }
        val confidence = trackMatchConfidence(bestScore ?: return TrackMatchResolution(TrackMatchConfidence.NoMatch))
        return TrackMatchResolution(confidence, bestSong.takeIf { confidence != TrackMatchConfidence.NoMatch })
    }

    fun prepareTrackMatcher(songs: List<Song>, checkCancellation: () -> Unit = {}): PreparedTrackMatcher =
        PreparedTrackMatcher(songs, checkCancellation)

    internal fun trackMatchConfidence(score: Int): TrackMatchConfidence = when {
        score >= STRONG_TRACK_MATCH_SCORE -> TrackMatchConfidence.Strong
        score >= PROBABLE_TRACK_MATCH_SCORE -> TrackMatchConfidence.Probable
        else -> TrackMatchConfidence.NoMatch
    }

    fun stableKey(song: Song): String = stableKey(song, resolve(song))

    fun stableKey(song: Song, source: MediaSourceIdentity?): String {
        return source?.stableKey
            ?: song.uri
                .takeIf { !it.scheme.isNullOrEmpty() && !it.scheme.equals("file", ignoreCase = true) }
                ?.canonicalOpaqueIdentity()
                ?.let { "uri:$it" }
            ?: LibrarySongDuplicateResolver.normalizedRealPath(song.libraryPath)?.let { "file:$it" }
            ?: song.uri.canonicalOpaqueIdentity().let { "uri:$it" }
    }

    /** Source-local key used by scanner caches; unlike [stableKey], it never follows a path. */
    fun sourceKey(song: Song): String {
        return resolve(song)?.stableKey
            ?: song.uri.canonicalOpaqueIdentity().let { "uri:$it" }
    }

    fun revision(song: Song, sizeBytes: Long? = null, providerGeneration: Long? = null): MediaRevision {
        val modifiedAtMs = song.dateModifiedSeconds
            ?.takeIf { it in 0L..Long.MAX_VALUE / 1_000L }
            ?.times(1_000L)
        return MediaRevision(
            modifiedAtMs = modifiedAtMs,
            sizeBytes = sizeBytes?.takeIf { it >= 0L },
            providerGeneration = providerGeneration?.takeIf { it >= 0L },
            metadataRevision = if (song.metadataResolved) 1L else 0L,
        )
    }

    fun sourceRevisionKey(
        modifiedAtMs: Long?,
        sizeBytes: Long?,
        providerGeneration: Long? = null,
    ): String {
        return MediaRevision(
            modifiedAtMs = modifiedAtMs?.takeIf { it >= 0L },
            sizeBytes = sizeBytes?.takeIf { it >= 0L },
            providerGeneration = providerGeneration?.takeIf { it >= 0L },
            metadataRevision = 0L,
        ).stableKey
    }

    private fun resolveContentUri(uri: Uri): MediaSourceIdentity? {
        if (uri.scheme.equals("file", ignoreCase = true)) return directFile(uri.path)
        if (!uri.scheme.equals("content", ignoreCase = true)) return null
        if (uri.authority.equals("media", ignoreCase = true)) {
            return audioIdentity(uri, MediaSourceIdentity::MediaStoreItem)
        }
        val parts = uri.pathSegments
        return when {
            parts.size == 2 && parts[0] == "document" -> safDocument(uri.authority, parts[1])
            parts.size == 4 && parts[0] == "tree" && parts[2] == "document" ->
                safDocument(uri.authority, parts[3], parts[1])
            else -> null
        }
    }
}

internal class PreparedTrackMatcher(
    songs: List<Song>,
    private val checkCancellation: () -> Unit = {},
    metadataOnlyFor: List<Song>? = null,
) {
    private val indexSources = metadataOnlyFor == null
    private val candidatesByTitle = HashMap<String, MutableList<Lazy<PreparedTrackCandidate>>>()
    private val uniqueBySourceKey = HashMap<String, Song>(if (indexSources) songs.size else 0)
    private val ambiguousSourceKeys = HashSet<String>()

    init {
        val wanted = metadataOnlyFor?.takeIf { it.size < songs.size / 2 }?.mapIndexedTo(hashSetOf()) { index, song ->
            if (index and 127 == 0) checkCancellation()
            song.title.matchIdentityText()
        }
        songs.forEachIndexed { index, song ->
            if (index and 127 == 0) checkCancellation()
            // Only local library rows are eligible for queue recovery by metadata.
            if (metadataOnlyFor != null && !song.uri.isLocalLocator()) return@forEachIndexed
            val title = song.title.matchIdentityText()
            if ((wanted == null || title in wanted) && title.isNotBlank()) {
                candidatesByTitle.getOrPut(title) { ArrayList(1) }.add(lazy { PreparedTrackCandidate(song) })
            }
            if (!indexSources) return@forEachIndexed
            val sourceKey = MediaIdentityResolver.stableKey(song)
            if (sourceKey in ambiguousSourceKeys) return@forEachIndexed
            val previous = uniqueBySourceKey.putIfAbsent(sourceKey, song)
            if (previous != null) {
                uniqueBySourceKey.remove(sourceKey)
                ambiguousSourceKeys += sourceKey
            }
        }
    }

    fun resolve(
        identity: TrackMatchIdentity,
        mediaKind: AudioMediaKind? = null,
    ): TrackMatchResolution {
        if (identity.version != TRACK_MATCH_IDENTITY_VERSION) {
            return TrackMatchResolution(TrackMatchConfidence.NoMatch)
        }
        identity.sourceStableKey?.let { sourceKey ->
            check(indexSources) { "Source lookup requires a source index" }
            uniqueBySourceKey[sourceKey]?.let { song ->
                return TrackMatchResolution(TrackMatchConfidence.Exact, song)
            }
            if (sourceKey in ambiguousSourceKeys) {
                return TrackMatchResolution(TrackMatchConfidence.Ambiguous)
            }
        }
        var bestCandidate: PreparedTrackCandidate? = null
        var bestScore: Int? = null
        var tied = false
        candidatesByTitle[identity.normalizedTitle]?.forEachIndexed { index, pending ->
            if (index and 127 == 0) checkCancellation()
            val candidate = pending.value
            if (mediaKind != null && candidate.song.mediaKind != mediaKind) return@forEachIndexed
            val score = candidate.score(identity) ?: return@forEachIndexed
            when {
                bestScore == null || score > bestScore -> {
                    bestCandidate = candidate
                    bestScore = score
                    tied = false
                }
                score == bestScore -> tied = true
            }
        }
        if (bestCandidate == null || tied) {
            return if (bestCandidate == null) {
                TrackMatchResolution(TrackMatchConfidence.NoMatch)
            } else {
                TrackMatchResolution(TrackMatchConfidence.Ambiguous)
            }
        }
        val confidence = MediaIdentityResolver.trackMatchConfidence(
            bestScore ?: return TrackMatchResolution(TrackMatchConfidence.NoMatch),
        )
        return TrackMatchResolution(
            confidence,
            bestCandidate.song.takeIf { confidence != TrackMatchConfidence.NoMatch },
        )
    }
}

private class PreparedTrackCandidate(val song: Song) {
    private val normalizedArtist = song.artist.matchIdentityText()
    private val normalizedAlbum = song.album.matchIdentityText()
    private val normalizedAlbumArtist = song.albumArtist?.matchIdentityText()
    private val normalizedFileName = song.fileName.matchIdentityText()

    fun score(identity: TrackMatchIdentity): Int? {
        var score = 5
        if (identity.normalizedArtist.isNotBlank() && normalizedArtist == identity.normalizedArtist) score += 4
        else if (identity.normalizedArtist.isNotBlank()) return null

        if (identity.normalizedAlbum.isNotBlank() && normalizedAlbum == identity.normalizedAlbum) score += 2
        if (!identity.normalizedAlbumArtist.isNullOrBlank() && normalizedAlbumArtist == identity.normalizedAlbumArtist) score += 1

        identity.durationMs?.let { duration ->
            if (song.durationMs <= 0L || kotlin.math.abs(duration - song.durationMs) > DURATION_TOLERANCE_MS) return null
            score += if (duration == song.durationMs) 4 else 2
        }
        identity.trackNumber?.let { track ->
            if (song.trackNumber == track) score += 1 else if (song.trackNumber > 0) return null
        }
        identity.discNumber?.let { disc ->
            if (song.discNumber == disc) score += 1 else if (song.discNumber > 0) return null
        }
        if (!identity.normalizedFileName.isNullOrBlank() && normalizedFileName == identity.normalizedFileName) score += 2
        return score
    }
}

private const val TRACK_MATCH_IDENTITY_VERSION = 1
private const val STRONG_TRACK_MATCH_SCORE = 12
private const val PROBABLE_TRACK_MATCH_SCORE = 8
private const val DURATION_TOLERANCE_MS = 2_000L
private val MATCH_IDENTITY_WHITESPACE = Regex("\\s+")
private const val DIGEST_STRING_TAG: Byte = 1
private const val DIGEST_INT_TAG: Byte = 2
private const val DIGEST_LONG_TAG: Byte = 3
private const val DIGEST_NULL_TAG: Byte = 4
private const val HEX_DIGITS = "0123456789abcdef"

private class PortableIdentityDigestAppender(
    private val digest: MessageDigest,
) {
    private val buffer = ByteArray(1024)
    private var bufferedBytes = 0

    fun appendInt(value: Int) {
        put(DIGEST_INT_TAG)
        appendFixedInt(value)
    }

    fun appendNullableInt(value: Int?) {
        if (value == null) {
            put(DIGEST_NULL_TAG)
        } else {
            appendInt(value)
        }
    }

    fun appendLong(value: Long) {
        put(DIGEST_LONG_TAG)
        appendFixedLong(value)
    }

    fun appendNullableLong(value: Long?) {
        if (value == null) {
            put(DIGEST_NULL_TAG)
        } else {
            appendLong(value)
        }
    }

    fun appendString(value: String) {
        put(DIGEST_STRING_TAG)
        appendFixedInt(utf8Length(value))
        var index = 0
        while (index < value.length) {
            val character = value[index]
            if (character.isHighSurrogate() && index + 1 < value.length && value[index + 1].isLowSurrogate()) {
                appendCodePoint(Character.toCodePoint(character, value[index + 1]))
                index += 2
            } else {
                appendCodePoint(if (character.isSurrogate()) 0xfffd else character.code)
                index += 1
            }
        }
    }

    private fun appendFixedInt(value: Int) {
        put((value ushr 24).toByte())
        put((value ushr 16).toByte())
        put((value ushr 8).toByte())
        put(value.toByte())
    }

    private fun appendFixedLong(value: Long) {
        put((value ushr 56).toByte())
        put((value ushr 48).toByte())
        put((value ushr 40).toByte())
        put((value ushr 32).toByte())
        put((value ushr 24).toByte())
        put((value ushr 16).toByte())
        put((value ushr 8).toByte())
        put(value.toByte())
    }

    private fun appendCodePoint(codePoint: Int) {
        when {
            codePoint <= 0x7f -> put(codePoint.toByte())
            codePoint <= 0x7ff -> {
                put((0xc0 or (codePoint ushr 6)).toByte())
                put((0x80 or (codePoint and 0x3f)).toByte())
            }
            codePoint <= 0xffff -> {
                put((0xe0 or (codePoint ushr 12)).toByte())
                put((0x80 or ((codePoint ushr 6) and 0x3f)).toByte())
                put((0x80 or (codePoint and 0x3f)).toByte())
            }
            else -> {
                put((0xf0 or (codePoint ushr 18)).toByte())
                put((0x80 or ((codePoint ushr 12) and 0x3f)).toByte())
                put((0x80 or ((codePoint ushr 6) and 0x3f)).toByte())
                put((0x80 or (codePoint and 0x3f)).toByte())
            }
        }
    }

    private fun put(value: Byte) {
        buffer[bufferedBytes++] = value
        if (bufferedBytes == buffer.size) flush()
    }

    private fun flush() {
        if (bufferedBytes == 0) return
        digest.update(buffer, 0, bufferedBytes)
        bufferedBytes = 0
    }

    fun finish() = flush()
}

private fun utf8Length(value: String): Int {
    var length = 0
    var index = 0
    while (index < value.length) {
        val character = value[index]
        when {
            character.code <= 0x7f -> length += 1
            character.code <= 0x7ff -> length += 2
            character.isHighSurrogate() && index + 1 < value.length && value[index + 1].isLowSurrogate() -> {
                length += 4
                index += 1
            }
            character.isSurrogate() -> length += 3
            else -> length += 3
        }
        index += 1
    }
    return length
}

private fun String.matchIdentityText(): String {
    val normalized = trim().lowercase(Locale.ROOT)
    if (normalized.all { it in ' '..'~' || it.isLetterOrDigit() } && "  " !in normalized) return normalized
    return normalized.replace(MATCH_IDENTITY_WHITESPACE, " ")
}

private fun String.hasSameMatchIdentity(other: String): Boolean =
    this == other || matchIdentityText() == other.matchIdentityText()

private fun trackMatchScore(identity: TrackMatchIdentity, song: Song): Int? {
    val title = song.title.matchIdentityText()
    if (identity.normalizedTitle.isBlank() || title != identity.normalizedTitle) return null

    var score = 5
    val artist = song.artist.matchIdentityText()
    if (identity.normalizedArtist.isNotBlank() && artist == identity.normalizedArtist) score += 4
    else if (identity.normalizedArtist.isNotBlank()) return null

    val album = song.album.matchIdentityText()
    if (identity.normalizedAlbum.isNotBlank() && album == identity.normalizedAlbum) score += 2
    val albumArtist = song.albumArtist?.matchIdentityText()
    if (!identity.normalizedAlbumArtist.isNullOrBlank() && albumArtist == identity.normalizedAlbumArtist) score += 1

    val candidateDuration = song.durationMs
    identity.durationMs?.let { duration ->
        if (candidateDuration <= 0L || kotlin.math.abs(duration - candidateDuration) > DURATION_TOLERANCE_MS) return null
        score += if (duration == candidateDuration) 4 else 2
    }
    identity.trackNumber?.let { track ->
        if (song.trackNumber == track) score += 1 else if (song.trackNumber > 0) return null
    }
    identity.discNumber?.let { disc ->
        if (song.discNumber == disc) score += 1 else if (song.discNumber > 0) return null
    }
    if (!identity.normalizedFileName.isNullOrBlank() && song.fileName.matchIdentityText() == identity.normalizedFileName) {
        score += 2
    }
    return score
}

private fun Long?.orEmptyRevisionPart(): String = this?.toString() ?: "-"

private fun String?.normalizedIdentityPart(): String? {
    return this?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
}

private fun String?.opaqueIdentityPart(): String? {
    return this?.takeIf { it.isNotBlank() }
}

internal fun Uri.isLocalLocator(): Boolean {
    val scheme = scheme
    return scheme.isNullOrEmpty() || scheme.equals("file", true) || scheme.equals("content", true)
}

internal fun Uri.canonicalOpaqueIdentity(): String {
    val raw = toString().trim()
    if (raw.startsWith("content://media/")) return raw
    val schemeEnd = raw.indexOf(':')
    if (schemeEnd <= 0) return raw
    val hierarchical = raw.startsWith("//", schemeEnd + 1)
    val authorityStart = schemeEnd + 3
    var canonical = raw.startsWith("elovaire-network:") ||
        (0 until schemeEnd).all { raw[it].code < 128 && raw[it] !in 'A'..'Z' }
    var end = schemeEnd
    if (hierarchical) {
        end = authorityStart
        while (end < raw.length) {
            val c = raw[end]
            if (c == '/' || c == '?' || c == '#') break
            if (c.code >= 128 || c in 'A'..'Z') canonical = false
            end++
        }
    }
    if (canonical) return raw
    val scheme = raw.substring(0, schemeEnd).lowercase(Locale.ROOT)
    if (!hierarchical) return scheme + raw.substring(schemeEnd)
    return buildString(raw.length) {
        append(scheme)
        append("://")
        append(raw.substring(authorityStart, end).lowercase(Locale.ROOT))
        append(raw, end, raw.length)
    }
}
