package elovaire.music.droidbeauty.app.data.settings

import android.content.Context
import android.util.AtomicFile
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.library.MediaIdentityResolver
import elovaire.music.droidbeauty.app.data.library.PortableMediaIdentityProjection
import elovaire.music.droidbeauty.app.data.library.TrackMatchConfidence
import elovaire.music.droidbeauty.app.data.library.TrackMatchIdentity
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_COUNT
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_NAME_CHARS
import elovaire.music.droidbeauty.app.data.playlists.MAX_PLAYLIST_SONG_COUNT
import elovaire.music.droidbeauty.app.data.smartplaylists.MAX_SMART_PLAYLIST_COUNT
import elovaire.music.droidbeauty.app.data.playlists.generatePlaylistId
import elovaire.music.droidbeauty.app.data.playlists.normalizePlaylistName
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.deserializeSmartPlaylists
import elovaire.music.droidbeauty.app.platform.readBytesBounded
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.Song
import java.nio.charset.StandardCharsets
import java.io.File
import java.io.FileNotFoundException
import java.lang.ref.WeakReference
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Versioned user-data transfer format. Device-specific locators and credentials are excluded. */
@Suppress("TooGenericExceptionCaught")
internal class PortableUserDataBackup(
    context: Context,
    private val clock: AppClock = AndroidAppClock,
    private val fileName: String = DEFAULT_FILE_NAME,
) {
    private val atomicFile by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        allowStrictModeDiskReads {
            AtomicFile(context.applicationContext.filesDir.resolve(fileName))
        }
    }
    private val lock = Any()
    private var projectedSongs: WeakReference<List<Song>>? = null
    private var preparedMediaIdentityProjection: PortableMediaIdentityProjection? = null

    fun write(
        snapshot: UserDataSnapshot,
        songs: List<Song>,
        appVersion: String = BuildConfig.VERSION_NAME,
        userDataRevision: Long = 0L,
        contentRevision: String = "",
    ) = synchronized(lock) {
        val bytes = encodeLocked(
            snapshot = snapshot,
            songs = songs,
            createdAtMs = clock.wallTimeMs(),
            appVersion = appVersion,
            userDataRevision = userDataRevision,
            contentRevision = contentRevision,
        )
        val output = atomicFile.startWrite()
        try {
            output.write(bytes)
            output.flush()
            atomicFile.finishWrite(output)
        } catch (failure: Throwable) {
            atomicFile.failWrite(output)
            throw failure
        }
    }

    fun encode(
        snapshot: UserDataSnapshot,
        songs: List<Song>,
        createdAtMs: Long,
        appVersion: String = BuildConfig.VERSION_NAME,
        userDataRevision: Long = 0L,
        contentRevision: String = "",
    ): ByteArray = synchronized(lock) {
        encodeLocked(snapshot, songs, createdAtMs, appVersion, userDataRevision, contentRevision)
    }

    private fun encodeLocked(
        snapshot: UserDataSnapshot,
        songs: List<Song>,
        createdAtMs: Long,
        appVersion: String,
        userDataRevision: Long,
        contentRevision: String,
    ): ByteArray {
        val identityProjection = contentRevision.takeIf(String::isNotBlank)?.let { revision ->
            preparedMediaIdentityProjection?.takeIf { it.revision == revision }
                ?: MediaIdentityResolver.portableIdentityProjection(
                    songs = songs,
                    revision = revision,
                ).also {
                    preparedMediaIdentityProjection = it
                    projectedSongs = WeakReference(songs)
                }
        }
        if (identityProjection != null && projectedSongs?.get() !== songs) {
            // A replacement snapshot must agree with the revision before we reuse its identities.
            check(identityProjection == MediaIdentityResolver.portableIdentityProjection(songs, contentRevision))
            projectedSongs = WeakReference(songs)
        }
        return encodePortableUserData(
            snapshot = snapshot,
            songs = songs,
            createdAtMs = createdAtMs,
            appVersion = appVersion,
            userDataRevision = userDataRevision,
            preparedSongIdentities = identityProjection?.identitiesBySongId,
        )
    }

    fun readBytes(): ByteArray? = synchronized(lock) {
        try {
            atomicFile.openRead().use { input ->
                input.readBytesBounded(MAX_FILE_BYTES.toInt())
            }
        } catch (failure: FileNotFoundException) {
            val base = atomicFile.baseFile
            if (base.exists() || File(base.path + ".bak").exists()) throw failure
            null
        }
    }

    fun read(): PortableUserData? = readBytes()?.let(::decodePortableUserData)

    fun restore(
        current: UserDataSnapshot,
        songs: List<Song>,
    ): PortableUserDataImport? = read()?.mergeInto(current, songs)
}

internal fun UserDataSnapshot.hasMissingPortableSongReferences(availableSongIds: Set<Long>): Boolean =
    playlists.any { playlist -> !playlist.isSystem && playlist.songIds.any { it !in availableSongIds } } ||
        favoriteSongIds.any { it !in availableSongIds } ||
        songPlayCounts.keys.any { it !in availableSongIds } ||
        recentSongIds.any { it !in availableSongIds }

internal data class PortableUserData(
    val createdAtMs: Long,
    val appVersion: String,
    val userDataRevision: Long = 0L,
    val playlists: List<PortablePlaylist>,
    val smartPlaylists: List<SmartPlaylist>,
    val favoriteSongs: List<TrackMatchIdentity>,
    val songPlayCounts: List<PortableSongPlayCount>,
    val recentSongs: List<TrackMatchIdentity>,
)

internal data class PortablePlaylist(
    val id: Long,
    val name: String,
    val songs: List<TrackMatchIdentity>,
)

internal data class PortableSongPlayCount(
    val song: TrackMatchIdentity,
    val count: Int,
)

internal data class PortableUserDataImport(
    val snapshot: UserDataSnapshot,
    val unresolvedReferenceCount: Int,
)

internal fun encodePortableUserData(
    snapshot: UserDataSnapshot,
    songs: List<Song>,
    createdAtMs: Long,
    appVersion: String,
    userDataRevision: Long = 0L,
    preparedSongIdentities: Map<Long, TrackMatchIdentity>? = null,
): ByteArray {
    require(appVersion.length <= MAX_APP_VERSION_CHARS)
    snapshot.requireBackupPlaylistLimits()
    require(snapshot.recentSongIds.size <= MAX_RECENT_ITEMS)
    val ids = HashSet<Long>()
    for (playlist in snapshot.playlists) {
        if (!playlist.isSystem) require(playlist.id > 0L && ids.add(playlist.id) && playlist.name.isNotBlank())
    }
    // Each serialized identity uses more than 100 bytes for field names and delimiters
    // alone. Also charge repeated metadata before constructing the checksum string.
    val count = snapshot.playlists.sumOf { if (it.isSystem) 0L else it.songIds.size.toLong() } +
        snapshot.favoriteSongIds.size + snapshot.songPlayCounts.size + snapshot.recentSongIds.size
    var remaining = MAX_FILE_BYTES - count * 100L
    require(remaining >= 0L) { "Portable user-data backup is too large." }
    val songsById = if (preparedSongIdentities == null) songs.associateBy(Song::id) else null
    check(!snapshot.hasMissingPortableSongReferences(preparedSongIdentities?.keys ?: checkNotNull(songsById).keys)) {
        "Some referenced songs are unavailable for portable backup."
    }
    val references = HashMap<Long, JSONObject>()
    fun encodeReference(songId: Long): JSONObject {
        val identity = if (preparedSongIdentities != null) {
            checkNotNull(preparedSongIdentities[songId]) { "Missing prepared backup identity." }
        } else {
            val song = checkNotNull(songsById?.get(songId)) { "Missing backup song." }
            MediaIdentityResolver.trackMatchIdentity(song, includeSourceStableKey = false)
        }
        check(identity.normalizedTitle.isNotBlank()) {
            "A referenced song lacks a restorable backup identity."
        }
        return identity.toJson()
    }
    fun reference(songId: Long): JSONObject {
        val row = references.getOrPut(songId) { encodeReference(songId) }
        remaining -= row.getString(KEY_TITLE).length.toLong() + row.getString(KEY_ARTIST).length +
            row.getString(KEY_ALBUM).length + row.optString(KEY_ALBUM_ARTIST, "").length +
            row.optString(KEY_FILE_NAME, "").length
        require(remaining >= 0L) { "Portable user-data backup is too large." }
        return row
    }
    fun JSONArray.putReferences(songIds: Iterable<Long>) {
        songIds.forEach { songId -> put(reference(songId)) }
    }

    val root = JSONObject()
        .put(KEY_SCHEMA_VERSION, FORMAT_VERSION)
        .put(KEY_CREATED_AT_MS, createdAtMs.coerceAtLeast(0L))
        .put(KEY_APP_VERSION, appVersion)
        .put(KEY_USER_DATA_REVISION, userDataRevision.coerceAtLeast(0L))
        .put(
            KEY_PLAYLISTS,
            JSONArray().apply {
                snapshot.playlists.filterNot(Playlist::isSystem).forEach { playlist ->
                    put(
                        JSONObject()
                            .put(KEY_ID, playlist.id)
                            .put(KEY_NAME, normalizePlaylistName(playlist.name))
                            .put(KEY_SONGS, JSONArray().apply { putReferences(playlist.songIds) }),
                    )
                }
            },
        )
        .put(KEY_SMART_PLAYLISTS, snapshot.encodeBackupSmartPlaylists())
        .put(KEY_FAVORITES, JSONArray().apply { putReferences(snapshot.favoriteSongIds) })
        .put(
            KEY_SONG_COUNTS,
            JSONArray().apply {
                snapshot.songPlayCounts.forEach { (songId, count) ->
                    put(JSONObject().put(KEY_SONG, reference(songId)).put(KEY_COUNT, count.coerceAtLeast(0)))
                }
            },
        )
        .put(KEY_RECENT_SONGS, JSONArray().apply { putReferences(snapshot.recentSongIds) })
    val withChecksum = root.put(KEY_CHECKSUM, portableUserDataChecksum(root, CHECKSUM_KEYS_V2))
    return withChecksum.toString().toByteArray(StandardCharsets.UTF_8).also { bytes ->
        require(bytes.size <= MAX_FILE_BYTES) { "Portable user-data backup is too large." }
    }
}

internal fun decodePortableUserData(bytes: ByteArray): PortableUserData? {
    val root = parseBackupRoot(bytes) ?: return null
    val schemaVersion = root.opt(KEY_SCHEMA_VERSION) as? Int ?: return null
    val checksumKeys = when (schemaVersion) {
        LEGACY_FORMAT_VERSION -> CHECKSUM_KEYS_V1
        FORMAT_VERSION -> CHECKSUM_KEYS_V2
        else -> return null
    }
    if (root.optString(KEY_CHECKSUM) != portableUserDataChecksum(root, checksumKeys)) return null
    val appVersion = (root.opt(KEY_APP_VERSION) as? String)?.takeIf { it.length <= MAX_APP_VERSION_CHARS } ?: return null
    val playlists = decodePortablePlaylists(root) ?: return null
    val encodedSmart = root.opt(KEY_SMART_PLAYLISTS) as? String ?: return null
    val smartPlaylists = deserializeSmartPlaylists(encodedSmart)
    if (encodedSmart.isNotEmpty() && encodedSmart != "v1:" &&
        smartPlaylists.size != 1 + encodedSmart.count { it == '\u001e' }
    ) return null
    val favoriteSongs = decodeIdentityArray(root.optJSONArray(KEY_FAVORITES)) ?: return null
    val counts = root.optJSONArray(KEY_SONG_COUNTS) ?: return null
    if (counts.length() > MAX_REFERENCE_COUNT) return null
    val songPlayCounts = List(counts.length()) { index ->
        val item = counts.optJSONObject(index) ?: return null
        val identity = item.optJSONObject(KEY_SONG)?.toTrackMatchIdentity() ?: return null
        val count = item.opt(KEY_COUNT) as? Int ?: return null
        if (count < 0) return null
        PortableSongPlayCount(identity, count)
    }
    val recentSongs = decodeIdentityArray(root.optJSONArray(KEY_RECENT_SONGS), MAX_RECENT_ITEMS) ?: return null
    return PortableUserData(
        createdAtMs = root.optLong(KEY_CREATED_AT_MS, 0L).coerceAtLeast(0L),
        appVersion = appVersion,
        userDataRevision = if (schemaVersion == LEGACY_FORMAT_VERSION) {
            0L
        } else {
            root.exactLong(KEY_USER_DATA_REVISION)?.takeIf { it >= 0L } ?: return null
        },
        playlists = playlists,
        smartPlaylists = smartPlaylists,
        favoriteSongs = favoriteSongs,
        songPlayCounts = songPlayCounts,
        recentSongs = recentSongs,
    )
}

internal fun ByteArray.hasValidBackupSize(): Boolean = isNotEmpty() && size <= MAX_FILE_BYTES

private fun parseBackupRoot(bytes: ByteArray): JSONObject? {
    if (!bytes.hasValidBackupSize()) return null
    return try {
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        if ('\u0000' in text) return null
        val parser = org.json.JSONTokener(text)
        val value = parser.nextValue() as? JSONObject ?: return null
        while (parser.more()) if (!parser.next().isWhitespace()) return null
        value
    } catch (_: org.json.JSONException) {
        return null
    } catch (_: java.nio.charset.CharacterCodingException) {
        return null
    } catch (_: StackOverflowError) {
        return null
    }
}

private fun decodePortablePlaylists(root: JSONObject): List<PortablePlaylist>? {
    val rows = root.optJSONArray(KEY_PLAYLISTS) ?: return null
    if (rows.length() > MAX_PLAYLIST_COUNT) return null
    val ids = HashSet<Long>()
    return List(rows.length()) { index ->
        val item = rows.optJSONObject(index) ?: return null
        val id = item.exactLong(KEY_ID)?.takeIf { it > 0L && ids.add(it) } ?: return null
        val name = normalizePlaylistName(item.opt(KEY_NAME) as? String ?: return null)
        if (name.isBlank() || name.length > MAX_PLAYLIST_NAME_CHARS) return null
        PortablePlaylist(id, name, decodeIdentityArray(item.optJSONArray(KEY_SONGS)) ?: return null)
    }
}

internal fun PortableUserData.completeRestore(current: UserDataSnapshot, songs: List<Song>): UserDataSnapshot? =
    mergeInto(current, songs).takeIf { it.unresolvedReferenceCount == 0 }?.snapshot?.takeIf { merged ->
        merged.playlists.count { !it.isSystem } <= MAX_PLAYLIST_COUNT &&
            merged.playlists.none { !it.isSystem && it.songIds.size > MAX_PLAYLIST_SONG_COUNT } &&
            merged.smartPlaylists.count { !it.isBuiltIn } <= MAX_SMART_PLAYLIST_COUNT &&
            merged.favoriteSongIds.size <= MAX_REFERENCE_COUNT && merged.songPlayCounts.size <= MAX_REFERENCE_COUNT
    }

internal fun PortableUserData.mergeInto(
    current: UserDataSnapshot,
    songs: List<Song>,
): PortableUserDataImport {
    var unresolved = 0
    val trackMatcher = MediaIdentityResolver.prepareTrackMatcher(songs)
    fun resolve(identity: TrackMatchIdentity): Long? {
        val result = trackMatcher.resolve(identity)
        when (result.confidence) {
            TrackMatchConfidence.Exact,
            TrackMatchConfidence.Strong,
            -> result.song?.id?.let { return it }
            TrackMatchConfidence.Probable,
            TrackMatchConfidence.Ambiguous,
            TrackMatchConfidence.NoMatch,
            -> Unit
        }
        unresolved += 1
        return null
    }

    val mergedPlaylists = current.playlists.toMutableList()
    // Reserve ID-and-name matches before falling back to names. Each local playlist
    // can absorb at most one backup row, even when Room returns them in a different order.
    val names = playlists.map { normalizePlaylistName(it.name) }
    val incomingKeys = playlists.indices.mapTo(hashSetOf()) { playlists[it].id to names[it] }
    val exactMatches = hashMapOf<Pair<Long, String>, Int>()
    val availableByName = hashMapOf<String, LinkedHashSet<Int>>()
    val occupiedUserDataIds = hashSetOf<Long>()
    mergedPlaylists.forEachIndexed { index, playlist ->
        occupiedUserDataIds += playlist.id
        if (!playlist.isSystem) {
            val name = normalizePlaylistName(playlist.name)
            val key = playlist.id to name
            if (key in incomingKeys) exactMatches[key] = index
            else availableByName.getOrPut(name) { linkedSetOf() }.add(index)
        }
    }
    current.smartPlaylists.forEach { occupiedUserDataIds += it.id }
    val allocatedIds = occupiedUserDataIds.toHashSet()
    playlists.mapTo(allocatedIds, PortablePlaylist::id)
    smartPlaylists.mapTo(allocatedIds, SmartPlaylist::id)
    var nextUserDataId = sequenceOf(
        mergedPlaylists.maxOfOrNull(Playlist::id),
        current.smartPlaylists.maxOfOrNull(SmartPlaylist::id),
        playlists.maxOfOrNull(PortablePlaylist::id),
        smartPlaylists.maxOfOrNull(SmartPlaylist::id),
    ).filterNotNull().maxOrNull()?.let { if (it == Long.MAX_VALUE) 1L else it + 1L } ?: 1L
    fun allocateUserDataId(preferredId: Long): Long {
        val id = preferredId.takeIf { it > 0L && it !in occupiedUserDataIds }
            ?: generatePlaylistId(allocatedIds, nextUserDataId)
        occupiedUserDataIds += id
        allocatedIds += id
        nextUserDataId = if (id == Long.MAX_VALUE) 1L else id + 1L
        return id
    }
    val resolved = playlists.map { it.songs.mapNotNull(::resolve) }
    // Reserve identical content first so a different list with the same name cannot consume it.
    val matches = playlists.mapIndexed { index, portable ->
        val name = names[index]
        exactMatches.remove(portable.id to name) ?: availableByName[name]?.let { candidates ->
            candidates.firstOrNull { mergedPlaylists[it].songIds == resolved[index] }?.also { candidates.remove(it) }
        }
    }
    playlists.forEachIndexed { index, portable ->
        val resolvedSongs = resolved[index]
        val existingIndex = matches[index] ?: availableByName[names[index]]?.let { candidates ->
            candidates.firstOrNull()?.also { candidates.remove(it) }
        }
        if (existingIndex != null) {
            val existing = mergedPlaylists[existingIndex]
            if (existing.songIds == resolvedSongs) return@forEachIndexed
            val remaining = existing.songIds.groupingBy { it }.eachCountTo(hashMapOf())
            val additional = resolvedSongs.filter { id ->
                val count = remaining[id] ?: 0
                if (count > 0) {
                    remaining[id] = count - 1
                    false
                } else true
            }
            if (additional.isNotEmpty()) {
                mergedPlaylists[existingIndex] = existing.copy(songIds = existing.songIds + additional)
            }
        } else {
            val id = allocateUserDataId(portable.id)
            mergedPlaylists += Playlist(id = id, name = portable.name, songIds = resolvedSongs)
        }
    }

    val mergedSmartPlaylists = current.smartPlaylists.toMutableList()
    // Generated IDs and edit times can change across devices. Preserve distinct rules
    // and the number of copies of each definition across repeated imports.
    fun SmartPlaylist.definition() = copy(id = 0L, createdAtMs = 0L, updatedAtMs = 0L)
    val existingDefinitions = current.smartPlaylists.groupingBy { it.definition() }.eachCountTo(hashMapOf())
    smartPlaylists.forEach { imported ->
        val definition = imported.definition()
        val remaining = existingDefinitions[definition] ?: 0
        if (remaining > 0) {
            existingDefinitions[definition] = remaining - 1
        } else {
            mergedSmartPlaylists += imported.copy(id = allocateUserDataId(imported.id))
        }
    }

    val favoriteIds = linkedSetOf<Long>().apply { addAll(current.favoriteSongIds) }
    favoriteSongs.forEach { identity -> resolve(identity)?.let(favoriteIds::add) }
    val mergedCounts = current.songPlayCounts.toMutableMap()
    songPlayCounts.forEach { item ->
        resolve(item.song)?.let { songId ->
            mergedCounts[songId] = maxOf(mergedCounts[songId] ?: 0, item.count)
        }
    }
    val recentIds = linkedSetOf<Long>()
    recentSongs.forEach { identity ->
        if (recentIds.size < MAX_RECENT_ITEMS) resolve(identity)?.let(recentIds::add)
    }
    current.recentSongIds.forEach { songId ->
        if (recentIds.size < MAX_RECENT_ITEMS) recentIds += songId
    }
    return PortableUserDataImport(
        snapshot = current.copy(
            playlists = mergedPlaylists,
            smartPlaylists = mergedSmartPlaylists,
            favoriteSongIds = favoriteIds.toList(),
            songPlayCounts = mergedCounts,
            recentSongIds = recentIds.toList(),
        ),
        unresolvedReferenceCount = unresolved,
    )
}

private fun TrackMatchIdentity.toJson(): JSONObject = JSONObject()
    .put(KEY_VERSION, version)
    .put(KEY_SIZE_BYTES, sizeBytes ?: JSONObject.NULL)
    .put(KEY_DURATION_MS, durationMs ?: JSONObject.NULL)
    .put(KEY_TITLE, normalizedTitle)
    .put(KEY_ARTIST, normalizedArtist)
    .put(KEY_ALBUM, normalizedAlbum)
    .put(KEY_ALBUM_ARTIST, normalizedAlbumArtist ?: JSONObject.NULL)
    .put(KEY_FILE_NAME, normalizedFileName ?: JSONObject.NULL)
    .put(KEY_TRACK, trackNumber ?: JSONObject.NULL)
    .put(KEY_DISC, discNumber ?: JSONObject.NULL)

private fun JSONObject.toTrackMatchIdentity(): TrackMatchIdentity? {
    val version = (opt(KEY_VERSION) as? Int)?.takeIf { it > 0 } ?: return null
    val title = (opt(KEY_TITLE) as? String)?.takeIf(String::isNotBlank) ?: return null
    if (!isNull(KEY_TRACK) && opt(KEY_TRACK) !is Int || !isNull(KEY_DISC) && opt(KEY_DISC) !is Int) return null
    if (!isNull(KEY_DURATION_MS) && exactLong(KEY_DURATION_MS) == null ||
        !isNull(KEY_SIZE_BYTES) && exactLong(KEY_SIZE_BYTES) == null
    ) return null
    return TrackMatchIdentity(
        version = version,
        sizeBytes = optLong(KEY_SIZE_BYTES, Long.MIN_VALUE).takeIf { it >= 0L },
        durationMs = optLong(KEY_DURATION_MS, Long.MIN_VALUE).takeIf { it > 0L },
        normalizedTitle = title,
        normalizedArtist = opt(KEY_ARTIST) as? String ?: return null,
        normalizedAlbum = opt(KEY_ALBUM) as? String ?: return null,
        normalizedAlbumArtist = optNullableString(KEY_ALBUM_ARTIST),
        normalizedFileName = optNullableString(KEY_FILE_NAME),
        trackNumber = optInt(KEY_TRACK, Int.MIN_VALUE).takeIf { it > 0 },
        discNumber = optInt(KEY_DISC, Int.MIN_VALUE).takeIf { it > 0 },
    )
}

private fun JSONObject.exactLong(key: String): Long? = when (val value = opt(key)) {
    is Long -> value
    is Int -> value.toLong()
    else -> null
}

private fun decodeIdentityArray(array: JSONArray?, limit: Int = MAX_REFERENCE_COUNT): List<TrackMatchIdentity>? {
    if (array == null || array.length() > limit) return null
    return List(array.length()) { index ->
        array.optJSONObject(index)?.toTrackMatchIdentity() ?: return null
    }
}

private fun JSONObject.optNullableString(key: String): String? {
    return if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)
}

private fun portableUserDataChecksum(root: JSONObject, keys: List<String>): String {
    val canonical = keys.joinToString("\n") { key ->
        val value = root.opt(key)?.toString().orEmpty()
        "$key:${value.length}:$value"
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(canonical.toByteArray(StandardCharsets.UTF_8))
    return buildString(digest.size * 2) {
        digest.forEach { byte ->
            val value = byte.toInt() and 0xff
            append("0123456789abcdef"[value ushr 4])
            append("0123456789abcdef"[value and 0x0f])
        }
    }
}

private const val DEFAULT_FILE_NAME = "portable_user_data_v1.json"
private const val LEGACY_FORMAT_VERSION = 1
private const val FORMAT_VERSION = 2
private const val MAX_FILE_BYTES = 4L * 1024L * 1024L
private const val MAX_REFERENCE_COUNT = 100_000
private const val MAX_RECENT_ITEMS = 24
private const val MAX_APP_VERSION_CHARS = 128
private const val KEY_SCHEMA_VERSION = "schema_version"
private const val KEY_CREATED_AT_MS = "created_at_ms"
private const val KEY_APP_VERSION = "app_version"
private const val KEY_USER_DATA_REVISION = "user_data_revision"
private const val KEY_PLAYLISTS = "playlists"
private const val KEY_SMART_PLAYLISTS = "smart_playlists"
private const val KEY_FAVORITES = "favorites"
private const val KEY_SONG_COUNTS = "song_counts"
private const val KEY_RECENT_SONGS = "recent_songs"
private const val KEY_CHECKSUM = "checksum"
private const val KEY_ID = "id"
private const val KEY_NAME = "name"
private const val KEY_SONGS = "songs"
private const val KEY_SONG = "song"
private const val KEY_COUNT = "count"
private const val KEY_VERSION = "version"
private const val KEY_SIZE_BYTES = "size_bytes"
private const val KEY_DURATION_MS = "duration_ms"
private const val KEY_TITLE = "title"
private const val KEY_ARTIST = "artist"
private const val KEY_ALBUM = "album"
private const val KEY_ALBUM_ARTIST = "album_artist"
private const val KEY_FILE_NAME = "file_name"
private const val KEY_TRACK = "track"
private const val KEY_DISC = "disc"
private val CHECKSUM_KEYS_V1 = listOf(
    KEY_SCHEMA_VERSION,
    KEY_CREATED_AT_MS,
    KEY_APP_VERSION,
    KEY_PLAYLISTS,
    KEY_SMART_PLAYLISTS,
    KEY_FAVORITES,
    KEY_SONG_COUNTS,
    KEY_RECENT_SONGS,
)
private val CHECKSUM_KEYS_V2 = CHECKSUM_KEYS_V1 + KEY_USER_DATA_REVISION
