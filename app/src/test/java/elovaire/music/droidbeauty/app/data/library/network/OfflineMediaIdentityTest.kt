package elovaire.music.droidbeauty.app.data.library.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OfflineMediaIdentityTest {
    @Test
    fun scopesAndRevisionsAreStableAcrossProcessGenerationsAndIsolateAccounts() {
        val source = NetworkLibrarySource("source", "NAS", NetworkLibraryProtocol.WebDav,
            "https://example.test/music", "", "listener", "credential-key")
        val revision = NetworkWebDavRevision("\"etag-secret\"", 123, "https://example.test/music/song?token=secret")
        val first = NetworkReadIdentity(source, 1, 2, revision, 3)
        val restarted = NetworkReadIdentity(source, 20, 30, revision, 40)
        val key = OfflineMediaIdentity.revisionKey(first, "album/song.flac")
        assertEquals(key, OfflineMediaIdentity.revisionKey(restarted, "album/song.flac"))
        assertEquals(64, key.length)
        assertFalse(key.contains("secret"))
        assertNotEquals(key, OfflineMediaIdentity.revisionKey(first.copy(revision = revision.copy(etag = "\"changed\"")), "album/song.flac"))
        assertNotEquals(key, OfflineMediaIdentity.revisionKey(first.copy(source = source.copy(credentialKey = "other")), "album/song.flac"))
        assertNotEquals(OfflineMediaIdentity.itemKey(source, "album/song.flac"), OfflineMediaIdentity.itemKey(source, "album/other.flac"))
        assertThrows(IllegalArgumentException::class.java) { OfflineMediaIdentity.itemKey(source, "../escape") }
    }
}
