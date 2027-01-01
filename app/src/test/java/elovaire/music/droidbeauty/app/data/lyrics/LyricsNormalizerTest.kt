package elovaire.music.droidbeauty.app.data.lyrics

import elovaire.music.droidbeauty.app.testing.testSong
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsNormalizerTest {
    @Test
    fun lyricsKeysKeepAllFieldsForSinglesAndSelfTitledAlbums() {
        val song = testSong(title = "Björk [Live]", artist = "Múm", album = "Björk [Live]")
        assertEquals("mum::bjork::180::bjork", song.toLyricsIdentity().normalizedLookupKey)
        assertEquals("mum::bjork::180::mum", song.copy(album = song.artist).toLyricsIdentity().normalizedLookupKey)
        assertEquals("mum::bjork::180::other", song.copy(album = "Other").toLyricsIdentity().normalizedLookupKey)
    }

    @Test
    fun plainKeysStillRemoveEveryNoiseAndFeaturePrefix() {
        for (noise in listOf("official audio", "official video", "lyric video", "lyrics video", "visualizer",
            "audio", "video", "explicit", "clean", "hi res", "hires", "hq", "hd", "feat Guest", "ft Guest", "featuring Guest")) {
            assertEquals("song", normalizeForLyricsMatch("Song $noise"))
        }
        assertEquals("song 123", normalizeForLyricsMatch("Song 123"))
        assertEquals("song 123", normalizeForLyricsMatch("  Song  123 "))
    }

    @Test
    fun unmatchedDelimitersDoNotHideLaterWords() {
        val huge = "(".repeat(20_000)
        assertEquals("hello world", normalizeForLyricsMatch("Hello $huge [Mix] World"))
        assertEquals("hello world", normalizeForLyricsMatch("Hello (" + "[".repeat(20_000) + ") World"))
    }

    @Test
    fun preservesUnicodeWordsAndCollapsesMixedNoiseAndPunctuation() {
        assertEquals("bjork 曲 live", normalizeForLyricsMatch("Björk / 曲 ,___ Live [Mix] feat. Guest"))
        assertEquals("a b", normalizeForLyricsMatch(" A & B (Demo) Official Audio "))
        assertEquals("first second", normalizeForLyricsMatch("First／—＆ Second ft. Guest"))
        assertEquals("", normalizeForLyricsMatch(" [HD] :  / "))
    }
}
