package elovaire.music.droidbeauty.app.data.lyrics

import java.nio.charset.Charset
import java.util.Locale

private val LRC_TIME_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val LRC_METADATA_REGEX = Regex("""^\s*\[([a-zA-Z]+):(.*)]\s*$""")
private val METADATA_ONLY_LINE_REGEX = Regex("""^\s*\[?\s*(by|ar|ti|al|offset|length)\s*[:：].*\]?\s*$""", RegexOption.IGNORE_CASE)
private val SECTION_HEADER_REGEX = Regex("""^\s*\[[^\]]+]\s*$""")
private val WORD_TIME_REGEX = Regex("""<\d{1,3}:[0-5]\d(?:[.:]\d{1,3})?>""")
private val HTML_TAG_REGEX = Regex("""</?[a-zA-Z][^<>]*>|<!--[^<>]*-->""")
private val HTML_AMP_REGEX = Regex("""&amp;""", RegexOption.IGNORE_CASE)
private val HTML_QUOTE_REGEX = Regex("""&quot;""", RegexOption.IGNORE_CASE)
private val HTML_APOSTROPHE_REGEX = Regex("""&#39;|&apos;""", RegexOption.IGNORE_CASE)
private val REPEATED_WHITESPACE_REGEX = Regex("""\s{2,}""")
private val ESCAPED_BREAK_REGEX = Regex("""(?i)<\s*+br\s*+/?\s*+>""")
private val CLOSING_PARAGRAPH_REGEX = Regex("""(?i)</\s*p\s*>""")
private val BLOCK_TAG_REGEX = Regex("""(?i)<\s*+/?\s*+(div|p)\b[^>]*>""")
private val EXCESS_BREAKS_REGEX = Regex("""\n{3,}""")

private fun lrcOffsetMs(rawLines: Sequence<String>): Long = rawLines
    .filter { it.contains("offset", ignoreCase = true) }
    .mapNotNull { line ->
        LRC_METADATA_REGEX.matchEntire(line.trim())
            ?.takeIf { it.groupValues[1].equals("offset", ignoreCase = true) }
            ?.groupValues
            ?.get(2)
            ?.trim()
            ?.toLongOrNull()
            ?.takeIf { it in -MAX_LRC_OFFSET_MS..MAX_LRC_OFFSET_MS }
    }
    .lastOrNull()
    ?: 0L

internal fun parseLrcOrPlain(raw: String): LyricsPayload? {
    if (raw.isBlank() || raw.length > MAX_LYRICS_CHARACTERS) return null

    val normalizedRaw = raw.normalizeLyricBreaks()
    val offsetMs = if (normalizedRaw.contains("[o") || normalizedRaw.contains("[O")) {
        lrcOffsetMs(normalizedRaw.lineSequence())
    } else 0L
    val timed = mutableListOf<LyricsLine>()
    val plainLines = mutableListOf<LyricsLine>()
    val starts = LongArray(MAX_TIMESTAMPS_PER_LINE)
    val stripped = StringBuilder()
    var count = 0
    var end = 0
    val valid = normalizedRaw.scanLyrics(
        onTime = { line, timestamp ->
            stripped.append(line, end, timestamp.start())
            end = timestamp.end()
            timestamp.toTimeMs(line, offsetMs)?.let { starts[count++] = it }
        },
        onLine = { line ->
            val trimmed = line.trim()
            if (!(trimmed.startsWith('[') && trimmed.endsWith(']') && LRC_METADATA_REGEX.matches(trimmed))) {
                val rawText = when {
                    end == 0 -> trimmed
                    stripped.isEmpty() -> line.substring(end).trim()
                    else -> stripped.append(line, end, line.length).toString().trim()
                }
                val text = sanitizeLyricLine(rawText)
                if (count == 0) {
                    if (text != null) plainLines.add(LyricsLine(text, startTimeMs = null, index = plainLines.size))
                } else if (text != null || rawText.isBlank()) {
                    for (index in 0 until count) timed.add(LyricsLine(text = text.orEmpty(), startTimeMs = starts[index]))
                }
            }
            if (end != 0) stripped.clear()
            end = 0
            count = 0
        },
    )
    if (!valid) return null

    if (timed.none { it.text.isNotBlank() }) {
        return plainLines.takeIf { it.isNotEmpty() }?.let { lines ->
            LyricsPayload(
                lines = lines,
                isSynced = false,
                sourceTextForEmbedding = normalizedRaw.canonicalEmbeddedLyricsTextAfterBreakNormalization(),
            )
        }
    }

    return LyricsPayload(
        lines = indexTimedLines(timed),
        isSynced = true,
        sourceTextForEmbedding = normalizedRaw.canonicalEmbeddedLyricsTextAfterBreakNormalization(),
    )
}

internal fun indexTimedLines(timed: MutableList<LyricsLine>): List<LyricsLine> {
    timed.sortBy { it.startTimeMs }
    return buildList(timed.size) {
        var first = 0
        while (first < timed.size) {
            var next = first + 1
            while (next < timed.size && timed[next].startTimeMs == timed[first].startTimeMs) next++
            val end = timed.getOrNull(next)?.startTimeMs?.minus(1L)
            for (index in first until next) {
                val line = timed[index]
                if (line.text.isNotBlank()) add(line.copy(index = size, endTimeMs = end))
            }
            first = next
        }
    }
}

internal fun sanitizeLyricLine(line: String): String? {
    // Enhanced LRC timestamps can split a word. Only markup creates a word boundary.
    val withoutTags = if ('<' in line && '>' in line) {
        val text = if (':' in line) line.replace(WORD_TIME_REGEX, "") else line
        text.replaceClosedTags(HTML_TAG_REGEX, " ")
    } else line
    val decoded = if ('&' in withoutTags) {
        withoutTags.replace(HTML_AMP_REGEX, "&")
            .replace(HTML_QUOTE_REGEX, "\"")
            .replace(HTML_APOSTROPHE_REGEX, "'")
    } else withoutTags

    val cleaned = if ("  " !in decoded && decoded.all { it in ' '..'~' }) {
        decoded.trim()
    } else {
        decoded.replace('\u00A0', ' ').replace(REPEATED_WHITESPACE_REGEX, " ").trim()
    }

    if (cleaned.isEmpty()) return null
    when (cleaned.first().lowercaseChar()) {
        'n' -> if (cleaned.length == 4 && cleaned.lowercase(Locale.US) == "null") return null
        'e' -> if (cleaned.length == 5 && cleaned.lowercase(Locale.US) == "embed") return null
        't' -> if (cleaned.lowercase(Locale.US).startsWith("translations")) return null
        'y' -> if (cleaned.lowercase(Locale.US).startsWith("you might also like")) return null
        's' -> if (cleaned.lowercase(Locale.US).startsWith("submit corrections")) return null
        'c' -> if (cleaned.lowercase(Locale.US).startsWith("contributors")) return null
    }
    if (cleaned.startsWith('[') && SECTION_HEADER_REGEX.matches(cleaned)) return null
    if ((':' in cleaned || '：' in cleaned) && METADATA_ONLY_LINE_REGEX.matches(cleaned)) return null
    return cleaned
}

// A run of unfinished tags otherwise makes each opening bracket rescan the entire suffix.
private fun String.replaceClosedTags(pattern: Regex, replacement: String): String {
    val end = lastIndexOf('>') + 1
    if (end == 0) return this
    if (end == length || indexOf('<', end) < 0) return replace(pattern, replacement)
    return substring(0, end).replace(pattern, replacement) + substring(end)
}

internal fun String.normalizeLyricBreaks(): String {
    var text = removeBom()
    if ('\r' in text) text = text.replace("\r\n", "\n").replace('\r', '\n')
    if ('\\' in text) text = text.replace("\\r\\n", "\n").replace("\\n", "\n")
    if ('<' !in text) return text
    return text.replace(ESCAPED_BREAK_REGEX, "\n")
        .replace(CLOSING_PARAGRAPH_REGEX, "\n")
        .replaceClosedTags(BLOCK_TAG_REGEX, "\n")
}

internal fun String.canonicalEmbeddedLyricsText(): String =
    normalizeLyricBreaks().canonicalEmbeddedLyricsTextAfterBreakNormalization()

private fun String.canonicalEmbeddedLyricsTextAfterBreakNormalization(): String =
    if ("\n\n\n" in this) replace(EXCESS_BREAKS_REGEX, "\n\n").trimEnd() else trimEnd()

internal fun LyricsPayload.toEmbeddedLyricsText(): String =
    (sourceTextForEmbedding ?: lines.joinToString("\n") { it.text })
        .canonicalEmbeddedLyricsText()

internal fun LyricsPayload.toDisplayPayload(): LyricsPayload {
    var changed: ArrayList<LyricsLine>? = null
    lines.forEachIndexed { index, line ->
        val raw = if ('[' in line.text) line.text.replace(LRC_TIME_REGEX, "") else line.text
        val text = sanitizeLyricLine(raw.trim())
        if (text == line.text) {
            changed?.add(line)
        } else {
            val result = changed ?: ArrayList<LyricsLine>(lines.size).also {
                it.addAll(lines.subList(0, index))
                changed = it
            }
            if (text != null) result.add(line.copy(text = text))
        }
    }
    return changed?.let { copy(lines = it) } ?: this
}

internal fun decodeBestEffortText(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    if (bytes.startsWith(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))) {
        return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }
    if (bytes.startsWith(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }
    if (bytes.startsWith(byteArrayOf(0xFE.toByte(), 0xFF.toByte()))) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    return try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: java.nio.charset.CharacterCodingException) {
        bytes.toString(Charset.forName("windows-1252"))
    }
}

// Android's digit matcher accepts supplementary characters spanning two UTF-16 units.
private fun String.timestampDigits(start: Int, end: Int, padTo: Int = 0): Int? {
    var value = 0
    var index = start
    var digits = 0
    while (index < end) {
        val point = codePointAt(index)
        val digit = Character.digit(point, 10)
        if (digit < 0) return null
        value = value * 10 + digit
        index += Character.charCount(point)
        digits++
    }
    while (digits++ < padTo) value *= 10
    return value
}

private fun java.util.regex.Matcher.toTimeMs(line: String, offsetMs: Long): Long? {
    val min = line.timestampDigits(start(1), end(1)) ?: return null
    val sec = line.timestampDigits(start(2), end(2)) ?: return null
    if (sec > 59) return null
    val fraction = start(3)
    val ms = if (fraction < 0) 0 else line.timestampDigits(fraction, end(3), padTo = 3) ?: return null
    val baseMs = min * 60_000L + sec * 1_000L + ms
    val adjusted = if (offsetMs >= 0L && baseMs > Long.MAX_VALUE - offsetMs) {
        Long.MAX_VALUE
    } else if (offsetMs < 0L && baseMs < Long.MIN_VALUE - offsetMs) {
        Long.MIN_VALUE
    } else {
        baseMs + offsetMs
    }
    return adjusted.coerceAtLeast(0L)
}

private fun ByteArray.startsWith(other: ByteArray): Boolean {
    if (size < other.size) return false
    return other.indices.all { index -> this[index] == other[index] }
}

private fun String.removeBom(): String = removePrefix("\uFEFF")

internal fun String.isLyricsTextWithinBounds(): Boolean = scanLyrics({ _, _ -> }, {})

// Share the exact same expansion limits with the writer and parse each timestamp once.
private inline fun String.scanLyrics(
    onTime: (String, java.util.regex.Matcher) -> Unit,
    onLine: (String) -> Unit,
): Boolean {
    if (length > MAX_LYRICS_CHARACTERS) return false
    var lineCount = 0
    var expandedLines = 0
    var expandedCharacters = 0
    val timestamp = LRC_TIME_REGEX.toPattern().matcher("")
    for (line in lineSequence()) {
        lineCount += 1
        if (lineCount > MAX_LYRICS_LINES || line.length > MAX_LYRIC_LINE_CHARACTERS) return false
        if ('[' !in line) {
            onLine(line)
            continue
        }
        timestamp.reset(line)
        var timestamps = 0
        var textLength = line.length
        while (timestamp.find()) {
            if (++timestamps > MAX_TIMESTAMPS_PER_LINE) return false
            textLength -= timestamp.end() - timestamp.start()
            onTime(line, timestamp)
        }
        // Each timestamp produces a separate display row and serialized cache entry.
        expandedLines += timestamps
        expandedCharacters += timestamps * textLength
        if (expandedLines > MAX_LYRICS_LINES || expandedCharacters > MAX_LYRICS_CHARACTERS) return false
        onLine(line)
    }
    return true
}

internal const val MAX_LYRICS_CHARACTERS = 512 * 1024
internal const val MAX_LYRICS_LINES = 20_000
internal const val MAX_LYRIC_LINE_CHARACTERS = 16 * 1024
private const val MAX_TIMESTAMPS_PER_LINE = 64
private const val MAX_LRC_OFFSET_MS = 24L * 60L * 60L * 1_000L
