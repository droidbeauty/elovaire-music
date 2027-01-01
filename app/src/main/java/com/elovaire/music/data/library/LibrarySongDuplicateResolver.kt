package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.Song

/** Resolves duplicate scan results while preserving MediaStore as the preferred source. */
internal object LibrarySongDuplicateResolver {
    fun mergeMediaStoreAndSafSongs(
        mediaStoreSongs: List<Song>,
        safSongs: List<Song>,
    ): List<Song> {
        val accepted = ArrayList<Song>(mediaStoreSongs.size + safSongs.size)
        val mediaKeys = HashSet<String>(mediaStoreSongs.size * 3)
        mediaStoreSongs.forEach { song ->
            if (mediaKeys.accept(song)) accepted += song
        }
        appendSafSongs(safSongs, mediaKeys, accepted)
        return accepted
    }

    fun dedupeLoadedSnapshotSongs(songs: List<Song>): List<Song> {
        val accepted = ArrayList<Song>(songs.size)
        val mediaKeys = HashSet<String>(songs.size * 3)
        val safSongs = ArrayList<Song>()
        for (song in songs) {
            // Only a MediaStore URI can promote a nonpositive ID to the preferred pass.
            if (song.id <= 0L &&
                (!song.uri.scheme.equals("content", ignoreCase = true) ||
                    !song.uri.authority.equals("media", ignoreCase = true))
            ) {
                safSongs += song
                continue
            }
            val source = MediaIdentityResolver.resolve(song)
            if (source is MediaSourceIdentity.MediaStoreItem || (source == null && song.id > 0L)) {
                if (mediaKeys.accept(song, source)) accepted += song
            } else {
                safSongs += song
            }
        }
        appendSafSongs(safSongs, mediaKeys, accepted)
        return accepted
    }

    private fun appendSafSongs(songs: List<Song>, mediaKeys: Set<String>, accepted: MutableList<Song>) {
        if (songs.isEmpty()) return
        val safKeys = HashSet<String>(songs.size * 3)
        for (song in songs) {
            if (safKeys.accept(song, preferredKeys = mediaKeys)) accepted += song
        }
    }

    private fun MutableSet<String>.accept(
        song: Song,
        source: MediaSourceIdentity? = MediaIdentityResolver.resolve(song),
        preferredKeys: Set<String> = emptySet(),
    ): Boolean {
        val stable = MediaIdentityResolver.stableKey(song, source)
        val path = realPath(song)?.let { "path:$it" }
        val uri = song.uri.canonicalOpaqueIdentity().takeIf(String::isNotBlank)?.let { "uri:$it" }
        if (stable in this || path in this || uri in this) return false

        // The first SAF match reserves its keys even when MediaStore wins across sources.
        add(stable)
        path?.let(::add)
        uri?.let(::add)
        return stable !in preferredKeys && path !in preferredKeys && uri !in preferredKeys
    }

    fun realPath(song: Song): String? =
        if (song.libraryPath == null || !song.uri.isLocalLocator()) null else normalizedRealPath(song.libraryPath)

    internal fun normalizedRealPath(path: String?): String? {
        if (path == null) return null
        if (path.startsWith('/') && path.last() != '/' && !path.last().isWhitespace() && '\\' !in path) return path
        val value = path
            .trim()
            .replace('\\', '/')
            .takeUnless { "://" in it }
            ?.trimEnd('/')
            ?.takeIf { it.isNotBlank() }
            ?: return null
        if (value.startsWith("saf/", ignoreCase = true) ||
            value.startsWith("network/", ignoreCase = true)
        ) {
            return null
        }
        return value
    }
}
