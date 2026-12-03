package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.integrityWarningCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IntegrityStartupSurfaceTest {
    @get:Rule val composeRule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun blockedPresentationExcludesAllowedContent() {
        val copy = integrityWarningCopy(AppLanguage.English)
        composeRule.setContent {
            ElovaireTheme(ThemeMode.System, TextSizePreset.Default) {
                IntegrityStartupSurface(IntegrityDecision.DisallowedTool, AppLanguage.English) {
                    Text("Allowed content")
                }
            }
        }
        composeRule.onNodeWithText(copy.title).assertIsDisplayed()
        composeRule.onNode(isHeading()).assertExists()
        composeRule.onNodeWithText(copy.detectedTool).assertIsDisplayed()
        composeRule.onNodeWithText("Allowed content").assertDoesNotExist()
        val directory = requireNotNull(composeRule.activity.getExternalFilesDir(null))
        directory.resolve("integrity-warning.png").outputStream().use { output ->
            check(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }
}
