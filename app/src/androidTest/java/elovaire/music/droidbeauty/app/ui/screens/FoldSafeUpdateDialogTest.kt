package elovaire.music.droidbeauty.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.update.AppReleaseInfo
import elovaire.music.droidbeauty.app.data.update.AppUpdateUiState
import elovaire.music.droidbeauty.app.data.update.UpdateController
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.aboutUpdateCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FoldSafeUpdateDialogTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun updateActionsRemainReachableAcrossBookAndTabletopPostures() {
        val mode = mutableStateOf(1)
        val rtl = mutableStateOf(false)
        val controller = FakeUpdateController()
        val release = AppReleaseInfo("1.0", "v1", "", null, null, null,
            (1..8).joinToString("\n") { "- Change $it" }, "", "", "")
        val display = rule.activity.resources.displayMetrics
        val fixtureDensity = androidx.compose.ui.unit.Density(
            density = minOf(1f, display.widthPixels / 840f, display.heightPixels / 800f),
            fontScale = rule.activity.resources.configuration.fontScale,
        )
        rule.setContent {
            val density = fixtureDensity
            val book = with(density) { Rect(420.dp.toPx(), 0f, 430.dp.toPx(), 800.dp.toPx()) }
            val tabletop = with(density) { Rect(0f, 400.dp.toPx(), 840.dp.toPx(), 410.dp.toPx()) }
            CompositionLocalProvider(
                LocalDensity provides fixtureDensity,
                LocalAppLanguage provides AppLanguage.English,
                LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalRootWindowHinges provides when (mode.value) {
                    1 -> RootWindowHinges(book = book, bookSeparating = true)
                    else -> RootWindowHinges(tabletop = tabletop)
                },
            ) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        Box(Modifier.width(840.dp).height(800.dp)) {
                            UpdateAvailableDialog(controller, AppUpdateUiState(), release, visible = true)
                        }
                    }
                }
            }
        }
        val copy = aboutUpdateCopy(AppLanguage.English)
        fun checkActions() {
            rule.onNodeWithText(copy.later).assertIsDisplayed()
            rule.onNodeWithText(copy.download).assertIsDisplayed()
        }
        checkActions()
        assertTrue(rule.onNodeWithText(copy.download).getUnclippedBoundsInRoot().right.value <= 420f)
        rule.runOnIdle { rtl.value = true }
        checkActions()
        assertTrue(rule.onNodeWithText(copy.later).getUnclippedBoundsInRoot().left.value >= 430f)
        rule.runOnIdle { rtl.value = false; mode.value = 2 }
        checkActions()
        val headerBounds = rule.onNodeWithText(copy.updateAvailable, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Tabletop header must remain below the hinge: $headerBounds", headerBounds.top.value >= 410f)
        rule.activity.cacheDir.resolve("adaptive-update-tabletop.png").outputStream().use {
            assertTrue(rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        val changelog = rule.onNodeWithTag("update_changelog_list", useUnmergedTree = true)
        val lastChange = rule.onNodeWithText("Change 8", useUnmergedTree = true)
        // A compact tabletop viewport may only show three entries per swipe.
        repeat(4) {
            if (!lastChange.isDisplayed()) changelog.performTouchInput { swipeUp() }
        }
        lastChange.assertIsDisplayed()
        rule.onNodeWithText(copy.later).performClick()
        rule.runOnIdle { assertEquals(1, controller.dismissed) }
    }

    private class FakeUpdateController : UpdateController {
        override val isSupported = true
        override val uiState = MutableStateFlow(AppUpdateUiState())
        var dismissed = 0
        override fun start() = Unit
        override fun checkForUpdates(force: Boolean) = Unit
        override fun dismissAvailableUpdate() { dismissed++ }
        override fun startUpdate() = Unit
        override fun clearInstallState() = Unit
        override fun clearTransientStatus() = Unit
        override fun scheduleStartupMaintenance() = Unit
        override fun release() = Unit
    }
}
