package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import android.content.res.Configuration
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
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
    fun warningRemainsReadableWithRtlAndLargeTextInShortWindow() {
        val copy = integrityWarningCopy(AppLanguage.Urdu)
        composeRule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale = 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Box(Modifier.size(width = 240.dp, height = 320.dp)) {
                        IntegrityStartupSurface(IntegrityDecision.UnauthorizedSignature, AppLanguage.Urdu) {
                            Text("Allowed content")
                        }
                    }
                }
            }
        }
        composeRule.onNodeWithText(copy.title).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(copy.unauthorizedSignature).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Allowed content").assertDoesNotExist()
    }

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

    @Test
    fun lightWarningFitsLandscapeWindow() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val resolver = composeRule.activity.contentResolver
        val autoRotate = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        val originalRotation = Settings.System.getInt(resolver, Settings.System.USER_ROTATION, 0)
        require(autoRotate in 0..1 && originalRotation in 0..3)
        val command = if ("set-user-rotation " in device.executeShellCommand("wm help")) {
            "wm set-user-rotation"
        } else {
            "wm user-rotation"
        }
        val isPortrait = composeRule.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val naturalPortrait = if (device.displayRotation % 2 == 0) isPortrait else !isPortrait
        try {
            device.executeShellCommand("$command lock ${if (naturalPortrait) 1 else 0}")
            composeRule.waitUntil(10_000) {
                composeRule.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
            val copy = integrityWarningCopy(AppLanguage.English)
            composeRule.setContent {
                ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                    IntegrityStartupSurface(IntegrityDecision.DisallowedTool, AppLanguage.English) {
                        Text("Allowed content")
                    }
                }
            }
            composeRule.onNodeWithText(copy.title).assertIsDisplayed()
            composeRule.onNodeWithText(copy.detectedTool).assertIsDisplayed()
            composeRule.onNodeWithText("Allowed content").assertDoesNotExist()
            val directory = requireNotNull(composeRule.activity.getExternalFilesDir(null))
            directory.resolve("integrity-warning-landscape-light.png").outputStream().use { output ->
                check(composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output))
            }
        } finally {
            // Freeing rotation alone leaves the test angle as the user's next locked angle.
            device.executeShellCommand("$command lock $originalRotation")
            if (autoRotate == 1) device.executeShellCommand("$command free")
        }
    }
}
