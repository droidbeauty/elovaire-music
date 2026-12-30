package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import android.content.SharedPreferences
import elovaire.music.droidbeauty.app.data.settings.commitChanges
import org.json.JSONException
import org.json.JSONObject

/** Durable source invalidations; values distinguish a later invalidation from one being cleaned. */
internal class NetworkCacheCleanupJournal(
    private val preferences: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("network_cache_cleanup_v1", Context.MODE_PRIVATE),
    )

    fun read(): Map<String, String> {
        val raw = preferences.getString(KEY, "{}") ?: throw IllegalStateException("Cache cleanup journal is unreadable")
        val objectValue = try {
            JSONObject(raw)
        } catch (failure: JSONException) {
            throw IllegalStateException("Cache cleanup journal is unreadable", failure)
        }
        check(objectValue.length() <= MAX_ENTRIES) { "Cache cleanup journal exceeds its safety bound" }
        val entries = mutableMapOf<String, String>()
        val keys = objectValue.keys()
        while (keys.hasNext()) {
            val sourceId = keys.next()
            val token = objectValue.opt(sourceId) as? String
            check(sourceId.isNotBlank() && !token.isNullOrBlank()) { "Invalid cache cleanup marker" }
            entries[sourceId] = token
        }
        return entries
    }

    fun write(entries: Map<String, String>) {
        check(entries.size <= MAX_ENTRIES) { "Cache cleanup journal is full" }
        val value = JSONObject()
        entries.forEach { (sourceId, token) -> value.put(sourceId, token) }
        check(preferences.edit().commitChanges { putString(KEY, value.toString()) }) {
            "Unable to persist cache cleanup marker"
        }
    }

    private companion object {
        const val KEY = "pending_sources"
        const val MAX_ENTRIES = 4_096
    }
}
