package elovaire.music.droidbeauty.app.data.lyrics

import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import java.text.Normalizer
import java.util.Locale

internal fun Song.toLyricsIdentity(): LyricsIdentity {
    val normalizedTitle = normalizeForLyricsMatch(title)
    val normalizedArtist = normalizeForLyricsMatch(artist)
    val normalizedAlbum = normalizeForLyricsMatch(album)
    val durationBucketSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val normalizedLookupKey = listOf(
        normalizedArtist,
        normalizedTitle,
        durationBucketSeconds.toString(),
        normalizedAlbum,
    ).joinToString("::")

    val sourceRevision = MediaIdentityResolver.revision(this)
    val cacheKeys = listOf(
        "source::${MediaIdentityResolver.stableKey(this)}::${sourceRevision.stableKey}::$normalizedLookupKey",
    )

    return LyricsIdentity(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        mediaId = id.takeIf(::isValidMediaId)?.toString(),
        contentUri = uri.toString().takeIf { it.isNotBlank() },
        normalizedTitle = normalizedTitle,
        normalizedArtist = normalizedArtist,
        normalizedAlbum = normalizedAlbum,
        normalizedLookupKey = normalizedLookupKey,
        cacheKeys = cacheKeys,
    )
}

internal fun normalizeForLyricsMatch(value: String): String {
    val ascii = value.all { it.code < 128 }
    val text = if (ascii) value.lowercase(Locale.US) else value.normalizeUnicodeForLyrics()
    var result = text.replace('&', ' ').replace(NOISE_REGEX, " ")
    if ('(' in result || '[' in result) result = result.replace(BRACKETED_NOISE_REGEX, " ")
    if (!ascii || 'f' in result) result = result.replace(FEAT_TRAILING_REGEX, " ")
    // One run of non-letters and non-numbers includes all punctuation and adjacent spaces.
    return result.replace(NON_ALNUM_REGEX, " ").trim()
}

internal fun String.normalizeDiacritics(): String {
    return Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(COMBINING_DIACRITICS_REGEX, "")
}

private fun String.normalizeUnicodeForLyrics(): String {
    return normalizeDiacritics()
        .lowercase(Locale.US)
        .replace('’', '\'')
        .replace('`', '\'')
        .replace('“', '"')
        .replace('”', '"')
        .replace('–', '-')
        .replace('—', '-')
        .replace('／', '/')
        .replace('＆', '&')
}

private val FEAT_TRAILING_REGEX = Regex("""(?i)\b(feat\.?|ft\.?|featuring)\b.*$""")
private val COMBINING_DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
private val BRACKETED_NOISE_REGEX = Regex("""\([^)]*\)|\[[^]]*]""")
private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
private val NOISE_REGEX = Regex(
    """(?i)\b(official audio|official video|lyric video|lyrics video|visualizer|audio|video|explicit|clean|hi[- ]?res|hq|hd)\b""",
)
