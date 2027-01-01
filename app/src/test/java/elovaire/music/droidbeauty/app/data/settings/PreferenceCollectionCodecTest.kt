package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryEntry
import elovaire.music.droidbeauty.app.domain.model.SearchHistoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferenceCollectionCodecTest {
    @Test
    fun playCountLimitIncludesSkippedMalformedEntries() {
        val invalid = ",".repeat(PreferenceCollectionCodec.MAX_PLAY_COUNT_ENTRIES - 1)
        assertEquals(mapOf(7L to 1), PreferenceCollectionCodec.deserializePlayCounts(invalid + "7:1"))
        assertTrue(PreferenceCollectionCodec.deserializePlayCounts(invalid + ",7:1").isEmpty())
    }

    @Test
    fun countsRetainSignedAndUnicodeParsingAndRejectOverflow() {
        val counts = PreferenceCollectionCodec.deserializePlayCounts(
            "-9223372036854775808:+4,２:３,4:-2147483648,5:2147483648,6:-2147483649,7:999999999999999999",
        )
        assertEquals(mapOf(Long.MIN_VALUE to 4, 2L to 3, 4L to 0), counts)
    }

    @Test
    fun independentlyBoundedUnicodeFieldsSurviveRoundTrip() {
        val text = "界".repeat(12_000)
        val search = SearchHistoryEntry("key", SearchHistoryKind.Album, text, text, null, null, null)
        val folder = LibraryFolderSelection(null, "/$text", text)
        with(PreferenceCollectionCodec) {
            assertEquals(search, deserializeSearchHistory(serializeSearchHistory(search)))
            assertEquals(folder, deserializeLibraryFolder(serializeLibraryFolder(folder)))
            assertEquals(null, deserializeSearchHistory(serializeSearchHistory(search.copy(title = "a".repeat(16_385)))))
        }
    }

    @Test
    fun damagedFolderFieldsCannotChangeScanScope() {
        val clean = PreferenceCollectionCodec.serializeLibraryFolder(LibraryFolderSelection(null, "/music", "Music"))
        val fields = clean.split('\u001f')
        for ((index, replacement) in listOf(1 to "_w", 1 to "YQBi", 3 to "bm8")) {
            val damaged = fields.toMutableList().apply { set(index, replacement) }.joinToString("\u001f")
            assertEquals(null, PreferenceCollectionCodec.deserializeLibraryFolder(damaged))
        }
    }

    @Test
    fun playCountsPreserveOrderAndSignedIdentifiers() {
        val counts = linkedMapOf(9L to 0, -23L to Int.MAX_VALUE)
        val encoded = PreferenceCollectionCodec.serializePlayCounts(counts)
        assertEquals("9:0,-23:2147483647", encoded)
        assertEquals(counts, PreferenceCollectionCodec.deserializePlayCounts(encoded))
        assertEquals("", PreferenceCollectionCodec.serializePlayCounts(emptyMap()))
    }

    @Test
    fun corruptPlayCountsAreDiscardedWithoutLosingValidEntries() {
        val decoded = PreferenceCollectionCodec.deserializePlayCounts("1:3,broken,2:-4,-1:9,0:7,3:x")

        assertEquals(mapOf(1L to 3, 2L to 0, -1L to 9), decoded)
    }

    @Test
    fun corruptSearchHistoryIsRejected() {
        assertEquals(null, PreferenceCollectionCodec.deserializeSearchHistory("broken"))
    }

    @Test
    fun corruptLibraryFolderIsRejected() {
        assertEquals(null, PreferenceCollectionCodec.deserializeLibraryFolder("broken"))
    }

    @Test
    fun extraFieldsAreRejectedForLegacyAndVersionedRecords() {
        val search = SearchHistoryEntry("key", SearchHistoryKind.Album, "title", "subtitle", null, null, null)
        val folder = LibraryFolderSelection(null, "/music", "Music", false)
        val records = listOf(
            "key\u001fAlbum\u001ftitle\u001fsubtitle\u001f\u001f\u001f" to true,
            PreferenceCollectionCodec.serializeSearchHistory(search) to true,
            "\u001f/music\u001fMusic\u001ffalse" to false,
            PreferenceCollectionCodec.serializeLibraryFolder(folder) to false,
        )
        records.forEach { (record, isSearch) ->
            val decode: (String) -> Any? = if (isSearch) PreferenceCollectionCodec::deserializeSearchHistory
                else PreferenceCollectionCodec::deserializeLibraryFolder
            assertTrue(decode(record) != null)
            assertEquals(null, decode("$record\u001f"))
            assertEquals(null, decode(record + "\u001f".repeat(20_000)))
        }
    }

    @Test
    fun emptyPlayCountsRemainEmpty() {
        assertTrue(PreferenceCollectionCodec.deserializePlayCounts("").isEmpty())
    }

    @Test
    fun separatorCharactersRoundTripInSearchAndFolderFields() {
        val search = SearchHistoryEntry(
            key = "key\u001E\u001F",
            kind = SearchHistoryKind.Album,
            title = "title\u001F",
            subtitle = "subtitle\u001E",
            artUri = null,
            albumId = -7L,
            query = "query\u001E\u001F",
        )
        val folder = LibraryFolderSelection(
            uri = null,
            path = "path\u001F\u001E",
            displayName = "display\u001E\u001F",
            isDefaultMusicFolder = true,
        )

        assertEquals(search, PreferenceCollectionCodec.deserializeSearchHistory(
            PreferenceCollectionCodec.serializeSearchHistory(search),
        ))
        assertEquals(folder, PreferenceCollectionCodec.deserializeLibraryFolder(
            PreferenceCollectionCodec.serializeLibraryFolder(folder),
        ))
    }

    @Test
    fun folderUrisRequireAContentProviderAuthority() {
        val invalid = listOf(
            "file:///storage/emulated/0/Music\u001F/path\u001FMusic\u001Ffalse",
            "javascript:alert(1)\u001Fpath\u001FMusic\u001Ffalse",
        )

        invalid.forEach { assertEquals(null, PreferenceCollectionCodec.deserializeLibraryFolder(it)) }
    }

    @Test
    fun playCountDuplicateIdsAreRejectedInsteadOfBeingMapOrderDependent() {
        assertTrue(PreferenceCollectionCodec.deserializePlayCounts("1:2,1:3").isEmpty())
    }

    @Test
    fun playCountsKeepEntryLimitAndMalformedFieldSemantics() {
        val atLimit = (1..100_000).joinToString(",") { "$it:1" }
        assertEquals(100_000, PreferenceCollectionCodec.deserializePlayCounts(atLimit).size)
        assertTrue(PreferenceCollectionCodec.deserializePlayCounts("$atLimit,").isEmpty())
        assertEquals(
            mapOf(4L to 2, -5L to 0),
            PreferenceCollectionCodec.deserializePlayCounts(",1:2:3,:4,2:,3:2147483648,4:2,-5:-1,"),
        )
    }
}
