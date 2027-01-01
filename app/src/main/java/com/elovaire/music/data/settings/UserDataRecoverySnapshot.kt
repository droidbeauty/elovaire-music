package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.core.performance.ElovaireTrace
import elovaire.music.droidbeauty.app.platform.readBytesBounded
import elovaire.music.droidbeauty.app.data.playback.PlaybackCollectionKind
import elovaire.music.droidbeauty.app.data.library.isValidMediaId
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_COUNT
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_NAME_CHARS
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_SONG_COUNT
import elovaire.music.droidbeauty.app.data.playlists.deserializePlaylists
import elovaire.music.droidbeauty.app.data.playlists.serializePlaylists
import elovaire.music.droidbeauty.app.data.smartplaylists.MAX_SMART_PLAYLIST_COUNT
import elovaire.music.droidbeauty.app.data.smartplaylists.deserializeSmartPlaylists
import elovaire.music.droidbeauty.app.data.smartplaylists.serializeSmartPlaylists
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONObject

/**
 * A bounded, app-private recovery copy of user-owned state.
 *
 * This is not a second live store: Room remains authoritative whenever it can be read. The
 * copy is used only after a completed Room migration and a later Room read fail, so rebuildable
 * library/index data can never overwrite healthy or intentionally empty user data.
 */
@Suppress("TooGenericExceptionCaught")
internal class UserDataRecoverySnapshot(
    context: Context,
    private val clock: AppClock = AndroidAppClock,
    fileName: String = DEFAULT_FILE_NAME,
) {
    private val atomicFile by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        allowStrictModeDiskReads {
            AtomicFile(context.applicationContext.filesDir.resolve(fileName))
        }
    }
    private val lock = Any()
    private class Encoded<T>(val values: List<T>, val text: String)
    private var playlists: Encoded<Playlist>? = null
    private var smartPlaylists: Encoded<SmartPlaylist>? = null
    private var favorites: Encoded<Long>? = null
    private var history: Encoded<SearchHistoryEntry>? = null

    fun read(): UserDataSnapshot? = ElovaireTrace.section("user_recovery_checkpoint") {
        synchronized(lock) {
            return@synchronized try {
                val root = atomicFile.openRead().use { input ->
                    JSONObject(input.readBytesBounded(MAX_FILE_BYTES.toInt()).toString(StandardCharsets.UTF_8))
                }
                if (root.optInt(KEY_VERSION, 0) != FORMAT_VERSION) return@synchronized null
                if (root.optString(KEY_CHECKSUM) != checksum(root)) return@synchronized null
                decode(root)
            } catch (_: FileNotFoundException) {
                null
            } catch (failure: Exception) {
                Log.w(TAG, safePrivacyFailureMessage("Ignoring invalid user-data recovery snapshot.", failure))
                null
            }
        }
    }

    fun write(snapshot: UserDataSnapshot) = ElovaireTrace.section("user_recovery_checkpoint") {
        synchronized(lock) {
            // Reject unrepresentable state before replacing the last recoverable checkpoint.
            snapshot.requireBackupPlaylistLimits()
            require(snapshot.favoriteSongIds.size <= MAX_RECOVERY_ID_COUNT)
            require(snapshot.songPlayCounts.size <= PreferenceCollectionCodec.MAX_PLAY_COUNT_ENTRIES)
            require(snapshot.albumPlayCounts.size <= PreferenceCollectionCodec.MAX_PLAY_COUNT_ENTRIES)
            require(snapshot.recentSongIds.size <= MAX_RECENT_ITEMS && snapshot.recentAlbumIds.size <= MAX_RECENT_ITEMS)
            require(0L !in snapshot.recentSongIds && 0L !in snapshot.recentAlbumIds && snapshot.lastPlayedCollectionId != 0L)
            require(snapshot.searchHistory.size <= MAX_SEARCH_HISTORY_ITEMS)
            // Detach nested lists too. Import and migration callers may reuse mutable collections.
            val ordinary = playlists?.takeIf { it.values == snapshot.playlists } ?: Encoded(
                snapshot.playlists.map { it.copy(songIds = it.songIds.toList()) }, snapshot.encodeRecoveryPlaylists(),
            )
            val smart = smartPlaylists?.takeIf { it.values == snapshot.smartPlaylists } ?: Encoded(
                snapshot.smartPlaylists.map { it.copy(rules = it.rules.toList()) }, snapshot.encodeBackupSmartPlaylists(),
            )
            val pinned = favorites?.takeIf { it.values == snapshot.favoriteSongIds }
                ?: run {
                    require(0L !in snapshot.favoriteSongIds)
                    Encoded(snapshot.favoriteSongIds.toList(), snapshot.favoriteSongIds.joinToString(","))
                }
            val searches = history?.takeIf { it.values == snapshot.searchHistory } ?: run {
                val entries = snapshot.searchHistory.toList()
                val keys = HashSet<String>(entries.size)
                val text = entries.joinToString(PreferenceCollectionCodec.RECORD_SEPARATOR) { entry ->
                    require(keys.add(entry.key))
                    val encoded = PreferenceCollectionCodec.serializeSearchHistory(entry)
                    require(PreferenceCollectionCodec.deserializeSearchHistory(encoded) == entry)
                    encoded
                }
                Encoded(entries, text)
            }
            val root = encode(snapshot, ordinary.text, smart.text, pinned.text, searches.text)
            val bytes = root.toString().toByteArray(StandardCharsets.UTF_8)
            require(bytes.size <= MAX_FILE_BYTES) { "User-data recovery snapshot is too large." }
            val output = atomicFile.startWrite()
            try {
                output.write(bytes)
                output.flush()
                atomicFile.finishWrite(output)
                playlists = ordinary
                smartPlaylists = smart
                favorites = pinned
                history = searches
            } catch (failure: Throwable) {
                atomicFile.failWrite(output)
                throw failure
            }
        }
    }

    private fun encode(
        snapshot: UserDataSnapshot,
        ordinary: String,
        smart: String,
        pinned: String,
        searches: String,
    ): JSONObject {
        val root = JSONObject()
            .put(KEY_VERSION, FORMAT_VERSION)
            .put(KEY_PLAYLISTS, ordinary)
            .put(KEY_SMART_PLAYLISTS, smart)
            .put(KEY_FAVORITES, pinned)
            .put(KEY_SONG_COUNTS, PreferenceCollectionCodec.serializePlayCounts(snapshot.songPlayCounts))
            .put(KEY_ALBUM_COUNTS, PreferenceCollectionCodec.serializePlayCounts(snapshot.albumPlayCounts))
            .put(KEY_RECENT_SONGS, snapshot.recentSongIds.joinToString(","))
            .put(KEY_RECENT_ALBUMS, snapshot.recentAlbumIds.joinToString(","))
            .put(KEY_COLLECTION_KIND, snapshot.lastPlayedCollectionKind?.name.orEmpty())
            .put(KEY_COLLECTION_ID, snapshot.lastPlayedCollectionId ?: JSONObject.NULL)
            .put(KEY_SEARCH_HISTORY, searches)
            .put(KEY_SAVED_AT, clock.wallTimeMs())
        return root.put(KEY_CHECKSUM, checksum(root))
    }

    private fun decode(root: JSONObject): UserDataSnapshot? {
        val playlists = deserializePlaylists(root.optString(KEY_PLAYLISTS))
            .filterNot(Playlist::isSystem)
            .distinctBy(Playlist::id)
        val smartPlaylists = deserializeSmartPlaylists(root.optString(KEY_SMART_PLAYLISTS))
            .distinctBy { it.id }
        val collectionKind = root.optString(KEY_COLLECTION_KIND)
            .takeIf(String::isNotBlank)
            ?.let { value -> PlaybackCollectionKind.entries.firstOrNull { it.name == value } }
        val collectionId = if (root.isNull(KEY_COLLECTION_ID)) {
            null
        } else {
            root.optString(KEY_COLLECTION_ID).toLongOrNull()?.takeIf(::isValidMediaId)
        }
        return UserDataSnapshot(
            playlists = playlists,
            smartPlaylists = smartPlaylists,
            favoriteSongIds = parseIds(root.optString(KEY_FAVORITES)),
            songPlayCounts = decodeCounts(root.optString(KEY_SONG_COUNTS)) ?: return null,
            albumPlayCounts = decodeCounts(root.optString(KEY_ALBUM_COUNTS)) ?: return null,
            recentSongIds = parseIds(root.optString(KEY_RECENT_SONGS)).take(MAX_RECENT_ITEMS),
            recentAlbumIds = parseIds(root.optString(KEY_RECENT_ALBUMS)).take(MAX_RECENT_ITEMS),
            lastPlayedCollectionKind = collectionKind,
            lastPlayedCollectionId = collectionId,
            searchHistory = root.optString(KEY_SEARCH_HISTORY)
                .split(PreferenceCollectionCodec.RECORD_SEPARATOR)
                .mapNotNull(PreferenceCollectionCodec::deserializeSearchHistory)
                .distinctBy(SearchHistoryEntry::key)
                .take(MAX_SEARCH_HISTORY_ITEMS),
        )
    }

    private fun checksum(root: JSONObject): String {
        val digest = MessageDigest.getInstance("SHA-256")
        RECOVERY_KEYS.forEachIndexed { index, key ->
            if (index > 0) digest.update(10.toByte())
            val value = root.opt(key)?.toString().orEmpty()
            digest.update("$key:${value.length}:".toByteArray(StandardCharsets.UTF_8))
            digest.update(value.toByteArray(StandardCharsets.UTF_8))
        }
        return digest.digest().toHexString()
    }

    private companion object {
        const val TAG = "UserDataRecovery"
        const val DEFAULT_FILE_NAME = "user_data_recovery_v1.json"
        const val FORMAT_VERSION = 1
        const val MAX_FILE_BYTES = 4L * 1024L * 1024L
        const val MAX_RECENT_ITEMS = 24
        const val MAX_SEARCH_HISTORY_ITEMS = 6
        const val KEY_VERSION = "version"
        const val KEY_PLAYLISTS = "playlists"
        const val KEY_SMART_PLAYLISTS = "smart_playlists"
        const val KEY_FAVORITES = "favorites"
        const val KEY_SONG_COUNTS = "song_counts"
        const val KEY_ALBUM_COUNTS = "album_counts"
        const val KEY_RECENT_SONGS = "recent_songs"
        const val KEY_RECENT_ALBUMS = "recent_albums"
        const val KEY_COLLECTION_KIND = "collection_kind"
        const val KEY_COLLECTION_ID = "collection_id"
        const val KEY_SEARCH_HISTORY = "search_history"
        const val KEY_SAVED_AT = "saved_at"
        const val KEY_CHECKSUM = "checksum"
        val RECOVERY_KEYS = listOf(
            KEY_VERSION,
            KEY_PLAYLISTS,
            KEY_SMART_PLAYLISTS,
            KEY_FAVORITES,
            KEY_SONG_COUNTS,
            KEY_ALBUM_COUNTS,
            KEY_RECENT_SONGS,
            KEY_RECENT_ALBUMS,
            KEY_COLLECTION_KIND,
            KEY_COLLECTION_ID,
            KEY_SEARCH_HISTORY,
            KEY_SAVED_AT,
        )
    }
}

private fun UserDataSnapshot.encodeRecoveryPlaylists(): String {
    val ids = HashSet<Long>(playlists.size)
    for (playlist in playlists) {
        if (playlist.isSystem) continue
        require(playlist.id > 0 && ids.add(playlist.id))
        require(playlist.name.isNotBlank() && 0L !in playlist.songIds)
    }
    return serializePlaylists(playlists)
}

internal fun UserDataSnapshot.encodeBackupSmartPlaylists(): String {
    val encoded = serializeSmartPlaylists(smartPlaylists)
    require(deserializeSmartPlaylists(encoded) == smartPlaylists.filterNot { it.isBuiltIn }) {
        "Smart playlists cannot be restored from this backup."
    }
    return encoded
}

internal fun UserDataSnapshot.requireBackupPlaylistLimits() {
    require(playlists.count { !it.isSystem } <= MAX_PLAYLIST_COUNT)
    require(playlists.all { it.isSystem || (it.songIds.size <= MAX_PLAYLIST_SONG_COUNT && it.name.length <= MAX_PLAYLIST_NAME_CHARS) })
    require(smartPlaylists.count { !it.isBuiltIn } <= MAX_SMART_PLAYLIST_COUNT)
}

private fun decodeCounts(value: String): Map<Long, Int>? =
    PreferenceCollectionCodec.deserializePlayCounts(value).takeIf { value.isEmpty() || it.isNotEmpty() }

private fun parseIds(value: String): List<Long> {
    if (value.isBlank()) return emptyList()
    return value.splitToSequence(',')
        .mapNotNull(String::toLongOrNull)
        .filter(::isValidMediaId)
        .take(MAX_RECOVERY_ID_COUNT + 1)
        .toList()
        .also { require(it.size <= MAX_RECOVERY_ID_COUNT) }
}

private const val MAX_RECOVERY_ID_COUNT = 100_000
