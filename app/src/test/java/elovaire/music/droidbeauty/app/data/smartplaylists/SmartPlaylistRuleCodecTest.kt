package elovaire.music.droidbeauty.app.data.smartplaylists

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Test

class SmartPlaylistRuleCodecTest {
    private fun record(vararg rules: String): String {
        val raw = rules.joinToString("\u001d").toByteArray()
        val block = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        return listOf("v1:7", "QQ", "All", block, "Title", "Ascending", "", "1", "2").joinToString("\u001f")
    }

    @Test
    fun preservesVersionOneFormatForEveryRuleAndEmptyBounds() {
        val rules = listOf(
            SmartPlaylistRule.TitleContains("", true),
            SmartPlaylistRule.ArtistContains("A"),
            SmartPlaylistRule.AlbumContains("B"),
            SmartPlaylistRule.GenreMatches("C", TextRuleMode.Is),
            SmartPlaylistRule.FavoriteIs(false),
            SmartPlaylistRule.DurationBetween(maxMs = 91),
            SmartPlaylistRule.DurationBetween(minMs = 10),
            SmartPlaylistRule.PlayCount(NumericOperator.LessThan, 12),
            SmartPlaylistRule.FileFormatIs("D"),
            SmartPlaylistRule.FolderContains("E"),
        )
        val list = SmartPlaylist(7L, "A", rules = rules, createdAtMs = 1, updatedAtMs = 2)
        val encoded = record(
            "title::true", "artist:QQ:false", "album:Qg:false", "genre:Qw:Is", "favorite:false",
            "duration::91", "duration:10:", "play_count:LessThan:12", "format:RA", "folder:RQ",
        )
        assertEquals(encoded, serializeSmartPlaylists(listOf(list)))
        assertEquals(listOf(list), deserializeSmartPlaylists(encoded))
    }

    @Test
    fun rejectsMissingAndExtraFieldsWithoutReturningPartialRules() {
        for (invalid in listOf("title:QQ", "artist::false:", "duration:1", "favorite:true:", "folder:QQ:x", "play_count::2")) {
            assertEquals(emptyList<SmartPlaylist>(), deserializeSmartPlaylists(record("favorite:true", invalid)))
        }
    }
}
