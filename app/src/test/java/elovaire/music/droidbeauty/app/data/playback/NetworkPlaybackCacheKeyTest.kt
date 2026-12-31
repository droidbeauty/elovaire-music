package elovaire.music.droidbeauty.app.data.playback

import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkReadIdentity
import elovaire.music.droidbeauty.app.data.library.network.NetworkSmbRevision
import elovaire.music.droidbeauty.app.data.library.network.NetworkWebDavRevision
import elovaire.music.droidbeauty.app.data.library.network.NetworkServerRevision
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkPlaybackCacheKeyTest {
    private val source = NetworkLibrarySource("source", "NAS", NetworkLibraryProtocol.WebDav,
        "https://private.example/base", "Music", "private-user", "credential-key")
    private val revision = NetworkWebDavRevision("\"private-etag\"", 500, "https://private.example/base/Music/song.mp3")
    private val identity = NetworkReadIdentity(source, 1, 1, revision)

    @Test
    fun isolatesAccountLocationResourceAndRevisionWithoutPersistingTheirText() {
        val key = networkPlaybackCacheKey(identity, "Music/song.mp3")
        assertEquals(
            "41cf6794ba4200b839c53531555f0f3998df4cbb01a4d5cb0b94e3ca5e23947d." +
                "c5bac5b1a488d79fa4ea9ceb08b8e4f1674550bda789333d246c669235a1d264",
            key,
        )
        assertEquals(129, key.length)
        assertTrue(key.matches(Regex("[0-9a-f]{64}\\.[0-9a-f]{64}")))
        assertEquals(key, networkPlaybackCacheKey(identity.copy(sourceGeneration = 9, credentialGeneration = 7), "Music/song.mp3"))
        assertNotEquals(key, networkPlaybackCacheKey(identity.copy(source = source.copy(credentialKey = "another-key")), "Music/song.mp3"))
        assertNotEquals(key, networkPlaybackCacheKey(identity.copy(source = source.copy(server = "https://other.example/base")), "Music/song.mp3"))
        assertNotEquals(key, networkPlaybackCacheKey(identity, "Music/other.mp3"))
        assertNotEquals(key, networkPlaybackCacheKey(identity.copy(revision = revision.copy(etag = "\"changed\"")), "Music/song.mp3"))
        assertNotEquals(key, networkPlaybackCacheKey(identity.copy(revision = revision.copy(resourceUrl = "https://private.example/other")), "Music/song.mp3"))
        assertNotEquals(key, networkPlaybackCacheKey(identity.copy(revision = NetworkSmbRevision(1, 2, 3, 4, 500)), "Music/song.mp3"))
    }

    @Test
    fun serverCacheKeysBindTheOpaqueItemAndItsRevision() {
        val item = NetworkResourceReference.ServerItem("../opaque/track")
        val serverIdentity = identity.copy(source = source.copy(protocol = NetworkLibraryProtocol.Jellyfin),
            revision = NetworkServerRevision(item.itemId, "\"version\"", 500))
        val key = networkPlaybackCacheKey(serverIdentity, item)
        assertTrue(key.matches(Regex("[0-9a-f]{64}\\.[0-9a-f]{64}")))
        assertNotEquals(key, networkPlaybackCacheKey(serverIdentity.copy(
            revision = NetworkServerRevision(item.itemId, "\"other\"", 500)), item))
        assertThrows(IllegalArgumentException::class.java) {
            networkPlaybackCacheKey(serverIdentity, NetworkResourceReference.ServerItem("another"))
        }
    }
}
