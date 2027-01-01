package elovaire.music.droidbeauty.app.data.library.network

import java.io.IOException
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private const val MAX_JSON_BYTES = 4L * 1024 * 1024

// A partial page can look like a complete inventory. Validate the entire document before publishing IDs.
internal fun Response.serverDocument(): JSONObject {
    if (code != 200 || header("Content-Range") != null) throw IOException("Incomplete server document")
    val length = body.contentLength()
    if (length > MAX_JSON_BYTES) throw IOException("Server document is too large")
    val source = body.source()
    sanitizedServerRead { source.request(MAX_JSON_BYTES + 1) }
    val size = source.buffer.size
    if (size > MAX_JSON_BYTES || (length >= 0L && length != size)) throw IOException("Invalid server document length")
    val text = source.buffer.readByteArray().decodeToString(throwOnInvalidSequence = true)
    if ('\u0000' in text) throw IOException("Invalid server document")
    val tokens = JSONTokener(text)
    val document = JSONObject(tokens)
    if (tokens.nextClean() != '\u0000') throw IOException("Trailing server document data")
    return document
}

internal fun JSONObject.optionalString(name: String): String? =
    (opt(name) as? String)?.takeIf(String::isNotBlank)

internal fun JSONObject.optionalIdentifier(name: String): String? = when (val value = opt(name)) {
    is String -> value.takeIf(String::isNotBlank)
    is Int, is Long -> value.toString()
    else -> null
}

internal fun JSONObject.nonNegativeLong(name: String): Long? = when (val value = opt(name)) {
    is Int -> value.toLong()
    is Long -> value
    is Double -> value.toLong().takeIf { value < Long.MAX_VALUE.toDouble() && it.toDouble() == value }
    is String -> value.toLongOrNull()
    else -> null
}?.takeIf { it >= 0L }

// JSONObject.optInt can narrow large Longs and truncate fractional strings.
internal fun JSONObject.trackNumberField(name: String): Int? {
    val number = when (val value = opt(name)) {
        is Int -> value
        is Long -> if (value in 1L..Int.MAX_VALUE.toLong()) value.toInt() else null
        is Double -> value.toInt().takeIf { it.toDouble() == value }
        is String -> value.toIntOrNull()
        else -> null
    }
    return number?.takeIf { it > 0 }
}

internal fun JSONArray?.metadataStrings(field: String? = null): List<String> {
    if (this == null) return emptyList()
    val values = this
    return buildList(length()) {
        for (index in 0 until values.length()) {
            val value = if (field == null) values.opt(index) else values.optJSONObject(index)?.opt(field)
            if (value is String && value.isNotBlank()) add(value)
        }
    }
}
