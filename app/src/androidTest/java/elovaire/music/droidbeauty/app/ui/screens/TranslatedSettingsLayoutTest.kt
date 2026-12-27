package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.domain.model.UpscalerSettings
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.commonUiCopy
import elovaire.music.droidbeauty.app.ui.i18n.libraryFoldersCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerCopy
import elovaire.music.droidbeauty.app.ui.i18n.upscalerSetToDefault
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TranslatedSettingsLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun libraryActionsAndRemovalNoticeFitInEveryLanguage() {
        var language by mutableStateOf(AppLanguage.English)
        rule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides language,
                LocalLayoutDirection provides if (language == AppLanguage.Urdu) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                    Box(Modifier.width(320.dp)) {
                        LibraryFoldersScreen(
                            language, emptyList(), emptyList(), emptyMap(), emptyList(), 0.dp,
                            onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> },
                            onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                        )
                    }
                }
            }
        }
        AppLanguage.entries.forEach { selected ->
            rule.runOnIdle { language = selected }
            val copy = libraryFoldersCopy(selected)
            val title = fullTextBounds(commonUiCopy(selected).library)
            val notice = fullTextBounds(copy.removalSafety.trimEnd('.'))
            val edit = rule.onNodeWithContentDescription(copy.edit).assertIsDisplayed()
            val action = edit.getUnclippedBoundsInRoot()
            assertTrue("$selected title overlaps edit", title.right <= action.left || title.left >= action.right)
            assertTrue("$selected notice overlaps header", notice.top >= maxOf(title.bottom, action.bottom))
        }
        val copy = libraryFoldersCopy(language)
        rule.onNodeWithContentDescription(copy.edit).performClick()
        rule.onNodeWithContentDescription(copy.done).assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription(copy.edit).assertIsDisplayed()
    }

    @Test
    fun longUpscalerExplanationScrollsClearOfReset() {
        val language = AppLanguage.Russian
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides language) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                    Box(Modifier.width(320.dp)) {
                        UpscalerScreen(UpscalerSettings(enabled = true), 0.dp, {}, {})
                    }
                }
            }
        }
        val copy = upscalerCopy(language)
        fullTextBounds(copy.title)
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(copy.explanation))
        val explanation = rule.onNodeWithText(copy.explanation).assertIsDisplayed()
        val reset = rule.onNodeWithText(upscalerSetToDefault(language)).assertIsDisplayed()
        assertTrue(explanation.getUnclippedBoundsInRoot().bottom <= reset.getUnclippedBoundsInRoot().top)
    }

    private fun fullTextBounds(text: String): androidx.compose.ui.unit.DpRect {
        val node = rule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> check(action(results)) }
        val result = results.single()
        assertTrue("Clipped text: $text", !result.didOverflowHeight && (0 until result.lineCount).none(result::isLineEllipsized))
        return node.getUnclippedBoundsInRoot()
    }
}
