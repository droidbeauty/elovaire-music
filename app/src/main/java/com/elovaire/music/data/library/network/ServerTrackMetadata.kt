package elovaire.music.droidbeauty.app.data.library.network

import org.json.JSONArray
import org.json.JSONObject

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
