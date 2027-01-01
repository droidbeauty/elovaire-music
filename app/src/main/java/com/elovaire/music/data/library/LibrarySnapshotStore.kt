package elovaire.music.droidbeauty.app.data.library

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import android.util.MalformedJsonException
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.LibrarySnapshot
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.sumDurationMs
import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import elovaire.music.droidbeauty.app.domain.model.VolumeNormalizationMetadata
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.Writer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class LibrarySignature(
    val songCount: Int,
    val newestDateAddedSeconds: Long,
    val idChecksum: Long,
    val filterFingerprint: String = "",
)

internal data class CachedLibrarySnapshot(
    val snapshot: LibrarySnapshot,
    val signature: LibrarySignature,
    val syncState: LibraryMediaStoreSyncState?,
)

internal class LibrarySnapshotStore(
    appContext: Context,
    atomicFileFactory: (File) -> AtomicFile = ::AtomicFile,
) {
    private val snapshotFile = allowStrictModeDiskReads {
        // Snapshot loading is explicit and off-main; construction only resolves the app-private file.
        appContext.filesDir.resolve(SNAPSHOT_FILE_NAME)
    }
    private val atomicFile = atomicFileFactory(snapshotFile)
    private val snapshotLock = Any()
    private var lastSaved: SnapshotSaveKey? = null

    fun load(): CachedLibrarySnapshot? = load(songsOnly = false)

    fun loadSongs(): List<Song>? = load(songsOnly = true)?.snapshot?.songs

    private fun load(songsOnly: Boolean): CachedLibrarySnapshot? = synchronized(snapshotLock) {
        try {
            val parsed = try {
                atomicFile.openRead().use { input ->
                    if (input.channel.size() <= STREAMING_SNAPSHOT_THRESHOLD_BYTES) {
                        readSnapshotLegacy(JSONObject(input.readBytes().toString(StandardCharsets.UTF_8)))
                    } else {
                        input.bufferedReader(StandardCharsets.UTF_8).use(::readSnapshotStreaming)
                    }
                }
            } catch (failure: IOException) {
                // Older snapshots can contain syntax accepted by JSONObject but rejected by JsonReader.
                if (failure !is MalformedJsonException && failure !is EOFException) throw failure
                atomicFile.openRead().use { input ->
                    readSnapshotLegacy(JSONObject(input.readBytes().toString(StandardCharsets.UTF_8)))
                }
            }
            val root = parsed.first
            if (root.optInt("version", 0) !in 7..SNAPSHOT_VERSION) {
                discardSnapshot()
                return@synchronized null
            }
            val signature = LibrarySignature(
                songCount = root.optInt("songCount", 0),
                newestDateAddedSeconds = root.optLong("newestDateAddedSeconds", 0L),
                idChecksum = root.optLong("idChecksum", 0L),
                filterFingerprint = root.optString("filterFingerprint"),
            )
            val syncState = root.optJSONObject("mediaStoreSyncState")?.toLibraryMediaStoreSyncState()
            val decodedSongs = parsed.second.filter(::isValidSnapshotSong)
            if (!isLibrarySignatureValid(signature, decodedSongs)) {
                discardSnapshot()
                return@synchronized null
            }
            val loadedSongs = decodedSongs
            val songs = LibrarySongDuplicateResolver.dedupeLoadedSnapshotSongs(loadedSongs)
            if (songsOnly && songs.size == loadedSongs.size) {
                lastSaved = null
                return@synchronized CachedLibrarySnapshot(
                    snapshot = LibrarySnapshot(
                        songs = LibrarySnapshotAssembler.canonicalizeAlbumIds(songs),
                        albums = emptyList(),
                    ),
                    signature = signature,
                    syncState = syncState,
                )
            }

            val cachedSnapshot = CachedLibrarySnapshot(
                snapshot = LibrarySnapshotAssembler.assembleDeduplicatedSongs(songs),
                signature = if (songs.size == signature.songCount) signature else signatureFromSongs(
                    songs = songs,
                    filterFingerprint = signature.filterFingerprint,
                ),
                syncState = syncState,
            )
            if (songs.size != loadedSongs.size) {
                save(
                    snapshot = cachedSnapshot.snapshot,
                    filterFingerprint = cachedSnapshot.signature.filterFingerprint,
                    syncState = cachedSnapshot.syncState,
                )
            }
            lastSaved = cachedSnapshot.snapshot.saveKey(cachedSnapshot.signature.filterFingerprint, syncState)
            cachedSnapshot
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: org.json.JSONException) {
            discardSnapshot()
            null
        } catch (_: IllegalArgumentException) {
            discardSnapshot()
            null
        } catch (_: IllegalStateException) {
            discardSnapshot()
            null
        } catch (_: RuntimeException) {
            discardSnapshot()
            null
        }
    }

    private fun readSnapshotStreaming(input: Reader): Pair<JSONObject, List<Song>> {
        val reader = JsonReader(input)
        val root = JSONObject()
        var songs: List<Song> = emptyList()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (name == "songs" && reader.peek() == JsonToken.BEGIN_ARRAY) {
                songs = buildList {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val value = reader.readJsonValue()
                        if (value is JSONObject) add(decodeSnapshotSong(value))
                    }
                    reader.endArray()
                }
            } else {
                val value = reader.readJsonValue()
                if (name == "songs") songs = emptyList() else root.put(name, value)
            }
        }
        reader.endObject()
        if (reader.peek() != JsonToken.END_DOCUMENT) throw MalformedJsonException("Trailing data")
        return root to songs
    }

    private fun readSnapshotLegacy(root: JSONObject): Pair<JSONObject, List<Song>> {
        val rows = root.optJSONArray("songs") ?: JSONArray()
        return root to buildList {
            repeat(rows.length()) { index ->
                rows.optJSONObject(index)?.let { add(decodeSnapshotSong(it)) }
            }
        }
    }

    private fun JsonReader.readJsonValue(): Any = when (peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also { obj ->
            beginObject()
            while (hasNext()) obj.put(nextName(), readJsonValue())
            endObject()
        }
        JsonToken.BEGIN_ARRAY -> JSONArray().also { array ->
            beginArray()
            while (hasNext()) array.put(readJsonValue())
            endArray()
        }
        JsonToken.STRING -> nextString()
        JsonToken.NUMBER -> {
            val literal = nextString()
            val integer = literal.toLongOrNull()
            when {
                integer == null -> JSONTokener(literal).nextValue()
                integer in Int.MIN_VALUE..Int.MAX_VALUE -> integer.toInt()
                else -> integer
            }
        }
        JsonToken.BOOLEAN -> nextBoolean()
        JsonToken.NULL -> {
            nextNull()
            JSONObject.NULL
        }
        else -> throw MalformedJsonException("Unexpected token")
    }

    private fun decodeSnapshotSong(songJson: JSONObject): Song {
        val libraryPath = songJson.optString("libraryPath")
        val mediaKind = if (
            songJson.optString("mediaKind") == AudioMediaKind.Audiobook.name ||
            AudioMediaKindClassifier.classify(
                isAudiobook = null,
                extension = songJson.optString("fileName").substringAfterLast('.', ""),
                relativePath = libraryPath,
                absolutePath = null,
            ) == AudioMediaKind.Audiobook
        ) AudioMediaKind.Audiobook else AudioMediaKind.Music
        return Song(
            id = songJson.optLong("id"),
            title = songJson.optString("title"),
            isExplicit = songJson.optBoolean("isExplicit"),
            artist = songJson.optString("artist"),
            albumArtist = songJson.optString("albumArtist").takeIf { it.isNotBlank() },
            album = songJson.optString("album"),
            description = songJson.optString("description").takeIf { it.isNotBlank() },
            releaseYear = songJson.optInt("releaseYear").takeIf { it > 0 },
            genre = songJson.optString("genre"),
            audioFormat = songJson.optString("audioFormat"),
            audioQuality = songJson.optString("audioQuality").takeIf { it.isNotBlank() },
            fileName = songJson.optString("fileName"),
            albumId = songJson.optLong("albumId"),
            durationMs = songJson.optLong("durationMs"),
            trackNumber = songJson.optInt("trackNumber"),
            discNumber = songJson.optInt("discNumber", 1).coerceAtLeast(1),
            dateAddedSeconds = songJson.optLong("dateAddedSeconds"),
            dateModifiedSeconds = songJson.optLong("dateModifiedSeconds")
                .takeIf { it > 0L },
            libraryPath = libraryPath.takeIf { it.isNotBlank() },
            uri = Uri.parse(songJson.optString("uri")),
            artUri = songJson.optString("artUri").takeIf { it.isNotBlank() }?.let(Uri::parse),
            metadataResolved = songJson.optBoolean("metadataResolved", false),
            volumeNormalization = songJson.optJSONObject("volumeNormalization")?.toVolumeNormalizationMetadata(),
            mediaKind = mediaKind,
            bookmarkMs = songJson.optLong("bookmarkMs").takeIf { songJson.has("bookmarkMs") && it >= 0L },
        )
    }

    @Suppress("TooGenericExceptionCaught")
    fun save(
        snapshot: LibrarySnapshot,
        filterFingerprint: String,
        syncState: LibraryMediaStoreSyncState? = null,
    ) = synchronized(snapshotLock) {
        // Scans already apply this predicate. Keep the defensive filter for untrusted callers,
        // but avoid allocating a second full song list on the normal save path.
        val songs = if (snapshot.songs.all(::isSupportedLibrarySong)) {
            snapshot.songs
        } else {
            snapshot.songs.filter(::isSupportedLibrarySong)
        }
        val revisionSnapshot = if (songs.size == snapshot.songs.size) {
            snapshot
        } else {
            LibrarySnapshotAssembler.assembleDeduplicatedSongs(songs)
        }
        val saveKey = revisionSnapshot.saveKey(filterFingerprint, syncState)
        if (lastSaved == saveKey && snapshotFile.length() > 0L) return@synchronized
        val signature = signatureFromSongs(
            songs = songs,
            filterFingerprint = filterFingerprint,
        )
        val output = atomicFile.startWrite()
        try {
            val writer = JsonWriter(SnapshotWriter(output.writer(StandardCharsets.UTF_8)))
            writer.beginObject()
            writer.name("version").value(SNAPSHOT_VERSION.toLong())
            writer.name("songCount").value(signature.songCount.toLong())
            writer.name("newestDateAddedSeconds").value(signature.newestDateAddedSeconds)
            writer.name("idChecksum").value(signature.idChecksum)
            writer.name("filterFingerprint").value(signature.filterFingerprint)
            syncState?.let { state ->
                writer.name("mediaStoreSyncState").beginObject()
                writer.name("filterFingerprint").value(state.filterFingerprint)
                writer.name("volumes").beginArray()
                state.volumes.forEach { volume ->
                    writer.beginObject()
                    writer.name("volumeName").value(volume.volumeName)
                    writer.name("version").value(volume.version)
                    writer.name("generation").value(volume.generation)
                    writer.endObject()
                }
                writer.endArray().endObject()
            }
            writer.name("songs").beginArray()
            songs.forEach { song -> writer.writeSnapshotSong(song) }
            writer.endArray().endObject()
            writer.flush()
            atomicFile.finishWrite(output)
            lastSaved = saveKey
        } catch (failure: Throwable) {
            atomicFile.failWrite(output)
            throw failure
        }
    }

    private companion object {
        const val SNAPSHOT_FILE_NAME = "library_snapshot_v7.json"
        const val SNAPSHOT_VERSION = 8
        // Keep the faster whole-document parser when its temporary buffers are small.
        const val STREAMING_SNAPSHOT_THRESHOLD_BYTES = 4L * 1024L * 1024L
    }

    private fun discardSnapshot() {
        lastSaved = null
        try {
            atomicFile.delete()
        } catch (_: Exception) {
            // A corrupt snapshot is already unusable; a later scan can replace it.
        }
    }
}

internal fun libraryContentRevision(
    songs: List<Song>,
    filterFingerprint: String,
    syncState: LibraryMediaStoreSyncState?,
): String {
    val digest = MessageDigest.getInstance("SHA-256")

    digest.appendRevisionValue(filterFingerprint)
    digest.appendRevisionValue(syncState?.filterFingerprint)
    syncState?.volumes?.forEach { volume ->
        digest.appendRevisionValue(volume.volumeName)
        digest.appendRevisionValue(volume.version)
        digest.appendRevisionValue(volume.generation)
    }
    digest.appendSongRecords(songs) { it }

    return digest.digest().toHexString()
}

// These fields are compared only in memory. Keep the revision and the complete sync
// metadata separate instead of hashing them together on every completed scan.
private data class SnapshotSaveKey(
    val contentRevision: String,
    val computedFromSongs: Boolean,
    val filterFingerprint: String,
    val syncState: LibraryMediaStoreSyncState?,
)

private fun LibrarySnapshot.saveKey(
    filterFingerprint: String,
    syncState: LibraryMediaStoreSyncState?,
): SnapshotSaveKey {
    val missingRevision = contentRevision.isBlank()
    return SnapshotSaveKey(
        contentRevision = if (missingRevision) libraryContentRevision(songs, filterFingerprint, syncState) else contentRevision,
        computedFromSongs = missingRevision,
        filterFingerprint = filterFingerprint,
        syncState = syncState?.copy(volumes = syncState.volumes.toList()),
    )
}

internal fun librarySongsContentRevision(songs: List<Song>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val keyed = songs.mapTo(ArrayList(songs.size)) { it to MediaIdentityResolver.stableKey(it) }
    keyed.sortBy { it.second }
    digest.appendSongRecords(keyed) { it.first }
    return digest.digest().toHexString()
}

internal fun libraryPatchedContentRevision(
    previousRevision: String,
    patches: List<LibrarySongPatch>,
): String {
    if (patches.isEmpty()) return previousRevision
    val digest = MessageDigest.getInstance("SHA-256")
    digest.appendRevisionValue(previousRevision)
    val record = StringBuilder()
    fun appendPatch(patch: LibrarySongPatch, sortedKey: String? = null) {
        val beforeKey = if (sortedKey != null && patch.before.uri == patch.after.uri &&
            patch.before.libraryPath == patch.after.libraryPath
        ) sortedKey else MediaIdentityResolver.stableKey(patch.before)
        record.append(beforeKey).append(FIELD_SEPARATOR)
        record.appendSongRecord(patch.after)
        if (record.length >= REVISION_BUFFER_CHARS) digest.updateRecords(record)
    }
    if (patches.size == 1) {
        appendPatch(patches.single())
    } else {
        val ordered = patches.mapTo(ArrayList(patches.size)) { patch -> MediaIdentityResolver.stableKey(patch.after) to patch }
        ordered.sortBy { it.first }
        ordered.forEach { (key, patch) -> appendPatch(patch, key) }
    }
    if (record.isNotEmpty()) digest.updateRecords(record)
    return digest.digest().toHexString()
}

private const val FIELD_SEPARATOR = '\u0000'
private const val NULL_MARKER = '\u0001'

private const val REVISION_BUFFER_CHARS = 4096

private inline fun <T> MessageDigest.appendSongRecords(items: List<T>, song: (T) -> Song) {
    val records = StringBuilder()
    items.forEach {
        records.appendSongRecord(song(it))
        if (records.length >= REVISION_BUFFER_CHARS) updateRecords(records)
    }
    if (records.isNotEmpty()) updateRecords(records)
}

private fun MessageDigest.updateRecords(records: StringBuilder) {
    update(records.toString().toByteArray(StandardCharsets.UTF_8))
    records.clear()
}

private fun StringBuilder.appendSongRecord(song: Song) {
    append(song.id).append(FIELD_SEPARATOR)
    append(song.title).append(FIELD_SEPARATOR)
    append(song.isExplicit).append(FIELD_SEPARATOR)
    append(song.artist).append(FIELD_SEPARATOR)
    append(song.albumArtist.orEmpty()).append(FIELD_SEPARATOR)
    append(song.album).append(FIELD_SEPARATOR)
    append(song.description.orEmpty()).append(FIELD_SEPARATOR)
    append(song.releaseYear ?: 0).append(FIELD_SEPARATOR)
    append(song.genre).append(FIELD_SEPARATOR)
    append(song.audioFormat).append(FIELD_SEPARATOR)
    append(song.audioQuality.orEmpty()).append(FIELD_SEPARATOR)
    append(song.fileName).append(FIELD_SEPARATOR)
    append(song.albumId).append(FIELD_SEPARATOR)
    append(song.durationMs).append(FIELD_SEPARATOR)
    append(song.trackNumber).append(FIELD_SEPARATOR)
    append(song.discNumber).append(FIELD_SEPARATOR)
    append(song.dateAddedSeconds).append(FIELD_SEPARATOR)
    append(song.dateModifiedSeconds ?: 0L).append(FIELD_SEPARATOR)
    append(song.libraryPath.orEmpty()).append(FIELD_SEPARATOR)
    append(song.uri).append(FIELD_SEPARATOR)
    append(song.artUri?.toString().orEmpty()).append(FIELD_SEPARATOR)
    append(song.metadataResolved).append(FIELD_SEPARATOR)
    append(song.volumeNormalization?.trackGainDb ?: NULL_MARKER).append(FIELD_SEPARATOR)
    append(song.volumeNormalization?.albumGainDb ?: NULL_MARKER).append(FIELD_SEPARATOR)
    append(song.volumeNormalization?.trackPeak ?: NULL_MARKER).append(FIELD_SEPARATOR)
    append(song.volumeNormalization?.albumPeak ?: NULL_MARKER).append(FIELD_SEPARATOR)
    append(song.mediaKind).append(FIELD_SEPARATOR)
    append(song.bookmarkMs ?: 0L).append(FIELD_SEPARATOR)
}

private fun MessageDigest.appendRevisionValue(value: Any?) {
    update(value?.toString()?.toByteArray(StandardCharsets.UTF_8) ?: NULL_VALUE)
    update(VALUE_SEPARATOR)
}

private fun ByteArray.toHexString(): String {
    val digits = "0123456789abcdef"
    return buildString(size * 2) {
        this@toHexString.forEach { byte ->
            val value = byte.toInt() and 0xFF
            append(digits[value ushr 4])
            append(digits[value and 0x0F])
        }
    }
}

private val VALUE_SEPARATOR = byteArrayOf(FIELD_SEPARATOR.code.toByte())
private val NULL_VALUE = byteArrayOf(NULL_MARKER.code.toByte())

// JsonWriter emits strings one character at a time. This buffer belongs to one save
// under snapshotLock, so only complete chunks need to enter the synchronized encoder.
private class SnapshotWriter(private val encoder: Writer) : Writer() {
    private val buffer = CharArray(DEFAULT_BUFFER_SIZE)
    private var size = 0

    override fun write(c: Int) {
        if (size == buffer.size) drain()
        buffer[size++] = c.toChar()
    }

    override fun write(str: String, off: Int, len: Int) {
        for (index in off until off + len) write(str[index].code)
    }

    override fun write(chars: CharArray, off: Int, len: Int) {
        for (index in off until off + len) write(chars[index].code)
    }

    private fun drain() {
        encoder.write(buffer, 0, size)
        size = 0
    }

    override fun flush() {
        drain()
        encoder.flush()
    }

    override fun close() {
        drain()
        encoder.close()
    }
}

private fun JsonWriter.writeSnapshotSong(song: Song) {
    // Omit values that decodeSnapshotSong already supplies for absent fields.
    beginObject()
    name("id").value(song.id)
    name("title").value(song.title)
    if (song.isExplicit) name("isExplicit").value(song.isExplicit)
    name("artist").value(song.artist)
    song.albumArtist?.let { name("albumArtist").value(it) }
    name("album").value(song.album)
    song.description?.let { name("description").value(it) }
    song.releaseYear?.let { name("releaseYear").value(it.toLong()) }
    if (song.genre.isNotEmpty()) name("genre").value(song.genre)
    name("audioFormat").value(song.audioFormat)
    song.audioQuality?.let { name("audioQuality").value(it) }
    name("fileName").value(song.fileName)
    name("albumId").value(song.albumId)
    name("durationMs").value(song.durationMs)
    name("trackNumber").value(song.trackNumber.toLong())
    if (song.discNumber != 1) name("discNumber").value(song.discNumber.toLong())
    name("dateAddedSeconds").value(song.dateAddedSeconds)
    song.dateModifiedSeconds?.let { name("dateModifiedSeconds").value(it) }
    song.libraryPath?.let { name("libraryPath").value(it) }
    name("uri").value(song.uri.toString())
    song.artUri?.let { name("artUri").value(it.toString()) }
    if (song.metadataResolved) name("metadataResolved").value(song.metadataResolved)
    if (song.mediaKind != AudioMediaKind.Music) name("mediaKind").value(song.mediaKind.name)
    song.bookmarkMs?.let { name("bookmarkMs").value(it) }
    song.volumeNormalization?.let { normalization ->
        if (normalization.trackGainDb?.isFinite() == true || normalization.albumGainDb?.isFinite() == true ||
            normalization.trackPeak?.isFinite() == true || normalization.albumPeak?.isFinite() == true
        ) {
            name("volumeNormalization").beginObject()
            writeFinite("trackGainDb", normalization.trackGainDb)
            writeFinite("albumGainDb", normalization.albumGainDb)
            writeFinite("trackPeak", normalization.trackPeak)
            writeFinite("albumPeak", normalization.albumPeak)
            endObject()
        }
    }
    endObject()
}

private fun JsonWriter.writeFinite(key: String, number: Float?) {
    number?.takeIf(Float::isFinite)?.let { value ->
        // JSONObject's previous number encoding normalized negative zero.
        name(key).value(if (value == 0f) 0.0 else value.toDouble())
    }
}

private fun JSONObject.toVolumeNormalizationMetadata(): VolumeNormalizationMetadata {
    fun optionalFloat(name: String): Float? {
        return takeIf { has(name) && !isNull(name) }
            ?.optDouble(name)
            ?.let(::finiteFloatOrNull)
    }
    return VolumeNormalizationMetadata(
        trackGainDb = optionalFloat("trackGainDb"),
        albumGainDb = optionalFloat("albumGainDb"),
        trackPeak = optionalFloat("trackPeak"),
        albumPeak = optionalFloat("albumPeak"),
    )
}

internal fun finiteFloatOrNull(value: Double): Float? {
    return value.takeIf(Double::isFinite)?.toFloat()?.takeIf(Float::isFinite)
}

private fun JSONObject.toLibraryMediaStoreSyncState(): LibraryMediaStoreSyncState {
    val volumesArray = optJSONArray("volumes") ?: JSONArray()
    return LibraryMediaStoreSyncState(
        filterFingerprint = optString("filterFingerprint"),
        volumes = buildList {
            repeat(volumesArray.length()) { index ->
                val volume = volumesArray.optJSONObject(index) ?: return@repeat
                val volumeName = volume.optString("volumeName").takeIf { it.isNotBlank() } ?: return@repeat
                val version = volume.optString("version").takeIf { it.isNotBlank() } ?: return@repeat
                add(
                    LibraryMediaStoreVolumeSyncState(
                        volumeName = volumeName,
                        version = version,
                        generation = volume.optLong("generation", -1L),
                    ),
                )
            }
        },
    )
}

internal fun signatureFromSongs(
    songs: List<Song>,
    filterFingerprint: String = "",
): LibrarySignature {
    var newest = Long.MIN_VALUE
    var checksum = 0L
    for (song in songs) {
        newest = maxOf(newest, song.dateAddedSeconds)
        checksum = checksum xor songSignatureChecksum(
            id = song.id,
            dateAddedSeconds = song.dateAddedSeconds,
            dateModifiedSeconds = song.dateModifiedSeconds,
        )
    }
    return LibrarySignature(
        songCount = songs.size,
        newestDateAddedSeconds = if (songs.isEmpty()) 0L else newest,
        idChecksum = checksum,
        filterFingerprint = filterFingerprint,
    )
}

internal fun isLibrarySignatureValid(
    signature: LibrarySignature,
    songs: List<Song>,
): Boolean {
    return signature == signatureFromSongs(songs, signature.filterFingerprint)
}

internal fun isValidSnapshotSong(song: Song): Boolean {
    val uriScheme = song.uri.scheme
    return song.id != 0L && song.durationMs >= 0L &&
        (uriScheme.equals("content", ignoreCase = true) ||
            uriScheme.equals("file", ignoreCase = true) ||
            uriScheme.equals("elovaire-network", ignoreCase = true)) &&
        isSupportedLibrarySong(song)
}

internal fun songSignatureChecksum(
    id: Long,
    dateAddedSeconds: Long,
    dateModifiedSeconds: Long?,
): Long {
    val modified = dateModifiedSeconds ?: 0L
    return (id shl 1) xor dateAddedSeconds xor (modified shl 7)
}

internal fun buildAlbumsFromSongs(
    songs: List<Song>,
): List<Album> {
    if (songs.isEmpty()) return emptyList()
    val groups = linkedMapOf<Long, MutableList<Song>>()
    var lastId = 0L
    var group: MutableList<Song>? = null
    for (song in songs) {
        if (group == null || song.albumId != lastId) {
            lastId = song.albumId
            group = groups.getOrPut(lastId) { ArrayList() }
        }
        group.add(song)
    }
    if (groups.size == 1) return listOf(buildAlbum(groups.values.first()))
    val entries = ArrayList<AlbumSortEntry>(groups.size)
    for (tracks in groups.values) {
        val album = buildAlbum(tracks)
        entries.add(AlbumSortEntry(album, album.artist.lowercase(Locale.ROOT), album.title.lowercase(Locale.ROOT)))
    }
    entries.sortWith(compareBy(AlbumSortEntry::artistKey, AlbumSortEntry::titleKey))
    return entries.map(AlbumSortEntry::album)
}

internal fun buildAlbum(songs: List<Song>): Album {
    val sorted = sortAlbumSongs(songs)
    val first = sorted.first()
    return Album(
        id = first.albumId,
        title = first.album,
        artist = first.albumArtist?.takeIf(String::isNotBlank) ?: first.artist,
        artUri = first.artUri,
        songCount = sorted.size,
        durationMs = sorted.sumDurationMs(),
        songs = sorted,
    )
}

private data class AlbumSortEntry(
    val album: Album,
    val artistKey: String,
    val titleKey: String,
)
