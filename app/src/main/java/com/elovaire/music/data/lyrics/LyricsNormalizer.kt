package elovaire.music.droidbeauty.app.data.lyrics

import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import java.text.Normalizer
import java.util.Locale

internal fun Song.toLyricsIdentity(): LyricsIdentity {
    val normalizedTitle = normalizeForLyricsMatch(title)
    val normalizedArtist = normalizeForLyricsMatch(artist)
    val normalizedAlbum = when (album) {
        title -> normalizedTitle
        artist -> normalizedArtist
        else -> normalizeForLyricsMatch(album)
    }
    val durationBucketSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val normalizedLookupKey = "$normalizedArtist::$normalizedTitle::$durationBucketSeconds::$normalizedAlbum"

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
    if (ascii && text.isSimpleLyricsKey()) return text
    var result = text.replace('&', ' ').replace(NOISE_REGEX, " ")
    if ('(' in result || '[' in result) result = result.removeBracketedNoise()
    if (!ascii || 'f' in result) result = result.replace(FEAT_TRAILING_REGEX, " ")
    // One run of non-letters and non-numbers includes all punctuation and adjacent spaces.
    return result.replace(NON_ALNUM_REGEX, " ").trim()
}

// Plain, single-spaced words need no regex work unless a noise or feature token can start here.
private fun String.isSimpleLyricsKey(): Boolean {
    var wordStart = true
    for (ch in this) {
        when (ch) {
            ' ' -> {
                if (wordStart) return false
                wordStart = true
            }
            in 'a'..'z', in '0'..'9' -> {
                if (wordStart && ch in "acefhlov") return false
                wordStart = false
            }
            else -> return false
        }
    }
    return !wordStart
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
// Do not rescan the remaining string for every unmatched opening delimiter.
private fun String.removeBracketedNoise(): String = buildString {
    val source = this@removeBracketedNoise
    val lastRound = source.lastIndexOf(')')
    val lastSquare = source.lastIndexOf(']')
    var index = 0
    while (index < source.length) {
        val ch = source[index]
        val close = when {
            ch == '(' && index < lastRound -> ')'
            ch == '[' && index < lastSquare -> ']'
            else -> null
        }
        if (close == null) {
            append(ch)
            index++
        } else {
            append(' ')
            index = source.indexOf(close, index + 1) + 1
        }
    }
}
private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
private val NOISE_REGEX = Regex(
    """(?i)\b(official audio|official video|lyric video|lyrics video|visualizer|audio|video|explicit|clean|hi[- ]?res|hq|hd)\b""",
)
