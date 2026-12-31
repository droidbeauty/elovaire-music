package elovaire.music.droidbeauty.app.data.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsNormalizerTest {
    @Test
    fun preservesUnicodeWordsAndCollapsesMixedNoiseAndPunctuation() {
        assertEquals("bjork 曲 live", normalizeForLyricsMatch("Björk / 曲 ,___ Live [Mix] feat. Guest"))
        assertEquals("a b", normalizeForLyricsMatch(" A & B (Demo) Official Audio "))
        assertEquals("first second", normalizeForLyricsMatch("First／—＆ Second ft. Guest"))
        assertEquals("", normalizeForLyricsMatch(" [HD] :  / "))
    }
}
