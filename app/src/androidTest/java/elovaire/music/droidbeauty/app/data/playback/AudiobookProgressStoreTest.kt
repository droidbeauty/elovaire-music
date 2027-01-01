package elovaire.music.droidbeauty.app.data.playback

import androidx.test.core.app.ApplicationProvider
import elovaire.music.droidbeauty.app.quality.SharedPreferencesSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test

class AudiobookProgressStoreTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val preferences = context.getSharedPreferences("audiobook_progress", 0)
    private var originalPreferences: SharedPreferencesSnapshot? = null

    @Before
    fun clearProgress() {
        originalPreferences = SharedPreferencesSnapshot.capture(preferences)
        preferences.edit().clear().commit()
    }

    @After
    fun restoreProgress() {
        originalPreferences?.restore(preferences)
        originalPreferences = null
    }

    @Test
    fun malformedNewerPositionsCannotDisplaceValidResumePoints() {
        val store = AudiobookProgressStore(context)
        for (bad in listOf("null", "1.5", "-1", "9223372036854775808")) {
            store.save("old", 1L, 500L, 1000L, nowMs = 10L)
            val raw = """{"songId":2,"positionMs":$bad,"updatedAtMs":20}"""
            preferences.edit().putString(hashedKey("new"), raw).commit()
            store.remapBookKey("old", "new")
            assertEquals(500L, store.load("new", Long.MAX_VALUE)?.positionMs)
        }
    }

    @Test
    fun remapIgnoresNewerCheckpointWithNoValidSong() {
        val store = AudiobookProgressStore(context)
        store.save("old", 1L, 100L, 1_000L, nowMs = 10L)
        preferences.edit().putString(hashedKey("new"), "{\"updatedAtMs\":20}").commit()
        store.remapBookKey("old", "new")
        assertEquals(1L, store.load("new")?.songId)
        assertNull(store.load("old"))
    }

    @Test
    fun remapBookKeyKeepsNewestCheckpointAndRemovesOldKey() {
        val store = AudiobookProgressStore(context)
        store.save("old", 1L, 100L, 1_000L, nowMs = 10L)
        store.save("new", 2L, 200L, 1_000L, nowMs = 20L)

        store.remapBookKey("old", "new")

        assertEquals(2L, store.load("new")?.songId)
        assertEquals(20L, store.load("new")?.updatedAtMs)
        assertNull(store.load("old"))
    }

    @Test
    fun remapBookKeyDoesNotDeleteOnlyValidCheckpointWhenReplacementIsMalformed() {
        val store = AudiobookProgressStore(context)
        store.save("old", 1L, 100L, 1_000L, nowMs = 10L)
        preferences.edit().putString(hashedKey("new"), "not-json").commit()

        store.remapBookKey("old", "new")

        assertEquals(1L, store.load("new")?.songId)
        assertNull(store.load("old"))
    }

    @Test
    fun negativeMediaIdsAndMissingBookElapsedSurviveLegacyStorageAndMigration() {
        val store = AudiobookProgressStore(context)
        store.save("network", -7L, 100L, 1_000L, nowMs = 10L)

        assertEquals(-7L, store.load("network")?.songId)
        assertNull(store.load("network")?.bookElapsedMs)
        assertNull(store.readLegacyRows().getValue(AudiobookProgressStore.storageKey("network")).bookElapsedMs)
        store.save("network2", AudiobookProgress(-8L, 50L, false, 20L))
        assertEquals(-8L, store.load("network2")?.songId)
    }

    private fun hashedKey(bookKey: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(bookKey.toByteArray(Charsets.UTF_8))
        return "book_" + digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}
