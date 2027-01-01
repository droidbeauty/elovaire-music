package elovaire.music.droidbeauty.app.data.playback.library

import android.net.Uri

internal sealed interface ElovaireMediaId {
    val value: String

    data object Root : ElovaireMediaId { override val value = "elovaire:root" }
    data object PermissionRequired : ElovaireMediaId { override val value = "elovaire:info:permission_required" }
    data object EmptyLibrary : ElovaireMediaId { override val value = "elovaire:info:empty_library" }
    data object Songs : ElovaireMediaId { override val value = "elovaire:songs" }
    data object Albums : ElovaireMediaId { override val value = "elovaire:albums" }
    data object Artists : ElovaireMediaId { override val value = "elovaire:artists" }
    data object Genres : ElovaireMediaId { override val value = "elovaire:genres" }
    data object Playlists : ElovaireMediaId { override val value = "elovaire:playlists" }
    data object Favorites : ElovaireMediaId { override val value = "elovaire:favorites" }
    data object RecentlyAdded : ElovaireMediaId { override val value = "elovaire:recently_added" }
    data object Audiobooks : ElovaireMediaId { override val value = "elovaire:audiobooks" }
    data class Song(val songId: Long) : ElovaireMediaId { override val value = "elovaire:song:$songId" }
    data class Album(val albumId: Long) : ElovaireMediaId { override val value = "elovaire:album:$albumId" }
    data class Artist(val encodedName: String) : ElovaireMediaId { override val value = "elovaire:artist:$encodedName" }
    data class Genre(val encodedName: String) : ElovaireMediaId { override val value = "elovaire:genre:$encodedName" }
    data class Playlist(val playlistId: Long) : ElovaireMediaId { override val value = "elovaire:playlist:$playlistId" }
    data class Audiobook(val stableKey: String) : ElovaireMediaId {
        override val value = "elovaire:audiobook:${Uri.encode(stableKey)}"
    }
    data class Bucket(val parent: String, val key: String) : ElovaireMediaId {
        override val value = "elovaire:bucket:$parent:${Uri.encode(key)}"
    }
}

internal object ElovaireMediaIds {
    fun song(id: Long): String = ElovaireMediaId.Song(id).value
    fun album(id: Long): String = ElovaireMediaId.Album(id).value
    fun artist(name: String): String = ElovaireMediaId.Artist(Uri.encode(name)).value
    fun genre(name: String): String = ElovaireMediaId.Genre(Uri.encode(name)).value
    fun playlist(id: Long): String = ElovaireMediaId.Playlist(id).value
    fun audiobook(stableKey: String): String = ElovaireMediaId.Audiobook(stableKey).value
    fun bucket(parent: String, key: String): String = ElovaireMediaId.Bucket(parent, key).value
    fun decodeName(encoded: String): String = Uri.decode(encoded).orEmpty()

    fun parse(value: String?): ElovaireMediaId? {
        if (value == null || value.length > MAX_MEDIA_ID_CHARACTERS) return null
        if (value.startsWith(SONG_PREFIX)) {
            return value.substring(SONG_PREFIX.length).toDomainIdOrNull()?.let(ElovaireMediaId::Song)
        }
        value.toDomainIdOrNull()?.let { return ElovaireMediaId.Song(it) }
        return when {
            value == ElovaireMediaId.Root.value -> ElovaireMediaId.Root
            value == ElovaireMediaId.PermissionRequired.value -> ElovaireMediaId.PermissionRequired
            value == ElovaireMediaId.EmptyLibrary.value -> ElovaireMediaId.EmptyLibrary
            value == ElovaireMediaId.Songs.value -> ElovaireMediaId.Songs
            value == ElovaireMediaId.Albums.value -> ElovaireMediaId.Albums
            value == ElovaireMediaId.Artists.value -> ElovaireMediaId.Artists
            value == ElovaireMediaId.Genres.value -> ElovaireMediaId.Genres
            value == ElovaireMediaId.Playlists.value -> ElovaireMediaId.Playlists
            value == ElovaireMediaId.Favorites.value -> ElovaireMediaId.Favorites
            value == ElovaireMediaId.RecentlyAdded.value -> ElovaireMediaId.RecentlyAdded
            value == ElovaireMediaId.Audiobooks.value -> ElovaireMediaId.Audiobooks
            value.startsWith(ALBUM_PREFIX) ->
                value.removePrefix(ALBUM_PREFIX).toDomainIdOrNull()?.let(ElovaireMediaId::Album)
            value.startsWith(ARTIST_PREFIX) ->
                value.removePrefix(ARTIST_PREFIX).takeIf { validatedName(it) != null }?.let(ElovaireMediaId::Artist)
            value.startsWith(GENRE_PREFIX) ->
                value.removePrefix(GENRE_PREFIX).takeIf { validatedName(it) != null }?.let(ElovaireMediaId::Genre)
            value.startsWith(PLAYLIST_PREFIX) ->
                value.removePrefix(PLAYLIST_PREFIX).toDomainIdOrNull()?.let(ElovaireMediaId::Playlist)
            value.startsWith(AUDIOBOOK_PREFIX) -> value
                .removePrefix(AUDIOBOOK_PREFIX)
                .let(::validatedName)
                ?.let(ElovaireMediaId::Audiobook)
            value.startsWith(BUCKET_PREFIX) -> {
                val parts = value.removePrefix(BUCKET_PREFIX).split(':', limit = 2)
                val parent = parts.getOrNull(0).orEmpty()
                if (parent !in BUCKET_PARENTS) return null
                val key = parts.getOrNull(1)?.let(::validatedName) ?: return null
                if (key.length <= MAX_BUCKET_KEY_CHARACTERS) {
                    ElovaireMediaId.Bucket(parent, key)
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private const val SONG_PREFIX = "elovaire:song:"
    private const val ALBUM_PREFIX = "elovaire:album:"
    private const val ARTIST_PREFIX = "elovaire:artist:"
    private const val GENRE_PREFIX = "elovaire:genre:"
    private const val PLAYLIST_PREFIX = "elovaire:playlist:"
    private const val AUDIOBOOK_PREFIX = "elovaire:audiobook:"
    private const val BUCKET_PREFIX = "elovaire:bucket:"
    private const val MAX_MEDIA_ID_CHARACTERS = 1_024
    private const val MAX_BUCKET_KEY_CHARACTERS = 8
    private val BUCKET_PARENTS = setOf(
        "songs",
        "albums",
        "artists",
    )

    private fun String.toDomainIdOrNull(): Long? = toLongOrNull()?.takeIf { it != 0L }

    private fun validatedName(value: String): String? {
        val decoded = if ('%' in value) decodeName(value) else value
        if (decoded.length > MAX_DECODED_NAME_CHARACTERS || decoded.isBlank() || decoded.any(Char::isISOControl)) return null
        // Uri.decode silently substitutes malformed escapes and invalid UTF-8.
        if ('\uFFFD' in decoded && '%' in value && !Uri.encode(decoded).equals(value, ignoreCase = true)) return null
        return decoded
    }

    private const val MAX_DECODED_NAME_CHARACTERS = 512
}
