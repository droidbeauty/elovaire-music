package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import android.os.Debug
import android.util.Log
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.quality.captureParity
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.playlistAccessibilityCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PickerDrillParityTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun albumSearchAndBack() = exercise("Albums", "Amber", "Zulu Album 0000")

    @Test
    fun artistSearchAndBack() = exercise("Artists", "Aurora", "Zulu Artist 0000")

    private fun exercise(tab: String, group: String, other: String) {
        val timing = InstrumentationRegistry.getArguments().getString("drillTiming") == "true"
        val songs = mutableStateOf(catalog(10))
        val events = mutableListOf<String>()
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    AddSongsToPlaylistOverlay(
                        availableSongs = songs.value,
                        existingSongIds = setOf(13L),
                        onDismiss = { events += "dismiss" },
                        onAddSongs = { events += "add=${it.joinToString()}" },
                    )
                }
            }
        }
        rule.onNodeWithText(tab).performClick()
        rule.onNodeWithText(tab).assertIsSelected()
        rule.onNodeWithText(group, useUnmergedTree = true).performClick()
        track("Take 01").assertIsDisplayed()
        if (timing) {
            for (count in listOf(10, 1000, 5000)) {
                val next = catalog(count)
                rule.runOnIdle { songs.value = next }
                rule.waitForIdle()
                measureEdits(tab, count)
            }
            return
        }

        val prefix = "drill_$tab"
        captureParity(rule, "${prefix}_entered")
        edit("take")
        edit("take 12")
        track("Take 12").assertIsDisplayed().performClick()
        captureParity(rule, "${prefix}_selected")
        edit("excluded")
        track("Excluded").assertDoesNotExist()
        edit("take 12")
        val refreshed = songs.value.map { if (it.id == 12L) it.copy(title = "Updated") else it }
        rule.runOnIdle { songs.value = refreshed }
        track("Take 12").assertDoesNotExist()
        edit("updated")
        track("Updated").assertIsDisplayed()
        captureParity(rule, "${prefix}_refreshed")
        edit("")
        track("Take 01").assertIsDisplayed().performClick()
        edit("zulu")
        track(other).assertDoesNotExist()
        rule.runOnIdle { songs.value = refreshed.filter { it.albumId != 1L } }
        if (tab == "Albums") track(other).assertIsDisplayed() else track(other).assertDoesNotExist()
        captureParity(rule, "${prefix}_removed")
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        track(other).assertIsDisplayed()
        captureParity(rule, "${prefix}_back")
        rule.onNodeWithContentDescription(playlistAccessibilityCopy(AppLanguage.English).confirmSongs).performClick()
        rule.runOnIdle { assertEquals(listOf("add=12, 1"), events) }
        if (InstrumentationRegistry.getArguments().getString("parity") == "true") {
            val directory = InstrumentationRegistry.getInstrumentation().targetContext.filesDir.resolve("parity")
            directory.resolve("${prefix}_actions.txt").writeText(events.joinToString("\n"))
        }
    }

    private fun track(title: String) = rule.onNodeWithText(title, useUnmergedTree = true)

    private fun edit(value: String) {
        rule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) {
            assertTrue(it(AnnotatedString(value)))
        }
    }

    private fun measureEdits(tab: String, count: Int) {
        val queries = listOf("ta", "take", "take 1", "take", "", "11")
        for (sample in -2..6) {
            val start = rule.runOnIdle { Debug.threadCpuTimeNanos() }
            queries.forEach(::edit)
            val elapsed = rule.runOnIdle { Debug.threadCpuTimeNanos() } - start
            if (sample >= 0) Log.i("UiProbe", "overlay_${tab}_$count,$sample,$elapsed")
        }
        edit("")
    }

    private fun catalog(unrelated: Int): List<Song> = List(13 + unrelated) { index ->
        val id = index + 1L
        val child = index < 13
        val suffix = (index - 13).toString().padStart(4, '0')
        Song(
            id = id,
            title = if (id == 13L) "Excluded" else "Take ${id.toString().padStart(2, '0')}",
            isExplicit = false,
            artist = if (child) "Aurora" else "Zulu Artist $suffix",
            album = if (child) "Amber" else "Zulu Album $suffix",
            releaseYear = null, genre = "", audioFormat = "mp3", audioQuality = null,
            fileName = "$id.mp3", albumId = if (child) 1L else id, durationMs = 180000L,
            trackNumber = index + 1, discNumber = 1, dateAddedSeconds = id,
            uri = Uri.parse("content://drill/$id"), artUri = null,
        )
    }
}
