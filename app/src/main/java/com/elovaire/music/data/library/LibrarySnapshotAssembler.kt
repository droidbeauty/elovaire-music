package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.LibrarySnapshot
import elovaire.music.droidbeauty.app.domain.model.Song
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HashMap
import java.util.HashSet
import java.util.Locale

internal object LibrarySnapshotAssembler {
    fun assemble(songs: List<Song>): LibrarySnapshot {
        return assembleCanonicalSongs(
            canonicalizeAlbumIds(LibrarySongDuplicateResolver.dedupeLoadedSnapshotSongs(songs)),
        )
    }

    /** Assembles a song list whose duplicate invariant was already established by its source. */
    internal fun assembleDeduplicatedSongs(songs: List<Song>): LibrarySnapshot {
        return assembleCanonicalSongs(canonicalizeAlbumIds(songs))
    }

    private fun assembleCanonicalSongs(canonicalSongs: List<Song>): LibrarySnapshot {
        val musicSongs = canonicalSongs.filter {
            it.mediaKind == elovaire.music.droidbeauty.app.domain.model.AudioMediaKind.Music
        }
        return LibrarySnapshot(
            songs = canonicalSongs,
            albums = buildAlbumsFromSongs(musicSongs),
            audiobooks = AudiobookCatalog.build(canonicalSongs),
            contentRevision = librarySongsContentRevision(canonicalSongs),
        )
    }

    /**
     * Album IDs from external providers are only source-local. Keep the existing ID when it is
     * unambiguous, but split colliding source groups before they reach routes or persistence.
     */
    internal fun canonicalizeAlbumIds(songs: List<Song>): List<Song> {
        if (songs.size < 2 || hasSingleMediaStoreVolume(songs)) return songs
        val firstGroupByOriginalId = HashMap<Long, AlbumGroupKey>(songs.size)
        val collidingOriginalIds = HashSet<Long>()
        val namespaces = HashMap<String, String>()
        val albumGroups = songs.map { song ->
            val volume = if (song.albumId >= 0L) MediaIdentityResolver.mediaStoreVolume(song.uri) else null
            val group = if (volume == null) albumGroupKey(song) else {
                val existing = firstGroupByOriginalId[song.albumId]
                val namespace = namespaces.getOrPut(volume) { "mediastore:$volume" }
                if (existing?.sourceNamespace == namespace) return@map existing
                AlbumGroupKey(song.albumId, namespace, "")
            }
            val first = firstGroupByOriginalId.putIfAbsent(group.originalId, group)
            when {
                first == null -> group
                first == group -> first
                else -> {
                    collidingOriginalIds += group.originalId
                    group
                }
            }
        }
        if (collidingOriginalIds.isEmpty()) return songs

        val collidingGroups = albumGroups.asSequence()
            .filter { it.originalId in collidingOriginalIds }
            .distinct()
            .groupBy(AlbumGroupKey::originalId)
            .values

        val usedIds = firstGroupByOriginalId.keys.toHashSet()
        val replacementIds = hashMapOf<AlbumGroupKey, Long>()
        collidingGroups.forEach { sameIdGroups ->
            sameIdGroups
                .sortedWith(
                    compareBy<AlbumGroupKey>(
                        { albumSourcePriority(it.sourceNamespace) },
                        { it.sourceNamespace },
                        { it.discriminator },
                    ),
                )
                .forEachIndexed { index, group ->
                    if (index == 0) {
                        replacementIds[group] = group.originalId
                    } else {
                        var attempt = 0
                        var replacement = stableNegativeAlbumId(group.stableKey, attempt)
                        while (replacement == 0L || replacement in usedIds) {
                            attempt += 1
                            replacement = stableNegativeAlbumId(group.stableKey, attempt)
                        }
                        usedIds += replacement
                        replacementIds[group] = replacement
                    }
                }
        }
        return songs.mapIndexed { index, song ->
            if (song.albumId !in collidingOriginalIds) return@mapIndexed song
            val replacement = replacementIds.getValue(albumGroups[index])
            if (replacement == song.albumId) song else song.copy(albumId = replacement)
        }
    }

    private fun hasSingleMediaStoreVolume(songs: List<Song>): Boolean {
        var volume: String? = null
        for (song in songs) {
            if (song.albumId < 0L) return false
            val current = MediaIdentityResolver.mediaStoreVolume(song.uri) ?: return false
            if (volume != null && volume != current) return false
            volume = current
        }
        return true
    }

    internal fun canonicalizeAlbumIdsAfterPatch(
        previousSongs: List<Song>,
        updatedSongs: List<Song>,
        changedPositions: List<Int>,
    ): List<Song> {
        if (changedPositions.none { position ->
                val before = previousSongs[position]
                val after = updatedSongs[position]
                // Nonnegative album IDs on content providers depend only on the provider URI and ID.
                val unchanged = before.albumId >= 0L && before.albumId == after.albumId &&
                    before.uri == after.uri && before.uri.scheme.equals("content", ignoreCase = true)
                !unchanged && albumGroupKey(before) != albumGroupKey(after)
            }
        ) {
            return updatedSongs
        }
        return canonicalizeAlbumIds(updatedSongs)
    }

    private fun albumGroupKey(song: Song): AlbumGroupKey {
        val source = MediaIdentityResolver.resolve(song)
        val sourceNamespace = when (source) {
            is MediaSourceIdentity.MediaStoreItem -> "mediastore:${source.volumeName}"
            is MediaSourceIdentity.SafDocument ->
                "saf:${source.authority}:${source.treeId.orEmpty()}"
            is MediaSourceIdentity.NetworkFile -> "network:${source.sourceId}"
            is MediaSourceIdentity.NetworkServerItem -> "network:${source.sourceId}"
            is MediaSourceIdentity.DirectFile -> "file"
            null -> fallbackUriSourceNamespace(song.uri)
        }
        val discriminator = if (source is MediaSourceIdentity.MediaStoreItem && song.albumId < 0L) {
            val albumArtist = song.albumArtist.orEmpty().trim().lowercase(Locale.ROOT)
            val artist = song.artist.trim().lowercase(Locale.ROOT)
            val album = song.album.trim().lowercase(Locale.ROOT)
            "$albumArtist\u0000$artist\u0000$album"
        } else {
            ""
        }
        return AlbumGroupKey(
            originalId = song.albumId,
            sourceNamespace = sourceNamespace,
            discriminator = discriminator,
        )
    }

    private fun albumSourcePriority(sourceNamespace: String): Int {
        return when {
            sourceNamespace == "mediastore:${android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY}" -> 0
            sourceNamespace.startsWith("mediastore:") -> 1
            else -> 2
        }
    }

    private fun fallbackUriSourceNamespace(uri: android.net.Uri): String {
        val raw = uri.toString().trim()
        val mediaPrefix = "content://media/"
        if (raw.startsWith(mediaPrefix, ignoreCase = true)) {
            val volume = raw.substring(mediaPrefix.length)
                .substringBefore('/')
                .trim()
                .lowercase(Locale.ROOT)
                .ifBlank { "external" }
            return "mediastore:$volume"
        }
        val authorityPart = raw.substringAfter("://", "")
        val authorityEnd = authorityPart.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = authorityPart
            .substring(0, if (authorityEnd >= 0) authorityEnd else authorityPart.length)
            .lowercase(Locale.ROOT)
            .ifBlank { uri.authority.orEmpty().lowercase(Locale.ROOT) }
        return "uri:$authority"
    }

    private fun stableNegativeAlbumId(stableKey: String, attempt: Int): Long {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$stableKey#$attempt".toByteArray(StandardCharsets.UTF_8))
        val positive = digest.take(8).fold(0L) { value, byte ->
            (value shl 8) or (byte.toLong() and 0xffL)
        } and Long.MAX_VALUE
        return -positive.coerceAtLeast(1L)
    }

    private data class AlbumGroupKey(
        val originalId: Long,
        val sourceNamespace: String,
        val discriminator: String,
    ) {
        val stableKey: String
            get() = "$sourceNamespace\u0000$originalId\u0000$discriminator"
    }
}
