package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.initialConfigurationCopy
import elovaire.music.droidbeauty.app.ui.i18n.rootUiCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class FirstLaunchPermissionScreenTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun welcomeMontageRendersVideoBehindSetup() {
        val frame = java.util.concurrent.atomic.AtomicBoolean()
        rule.setContent {
            FirstLaunchVideoBackdrop(
                backgroundColor = androidx.compose.ui.graphics.Color.Black,
                onFirstFrameRendered = { frame.set(true) },
            )
        }
        rule.waitUntil(timeoutMillis = 10_000) { frame.get() }
    }

    @Test
    fun permissionScreenShowsBrandAndPreservesPermissionAction() {
        var requested = false
        val copy = rootUiCopy(AppLanguage.English)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    FirstLaunchPermissionLoadingScreen(
                        step = InitialConfigurationStep.StorageAccess,
                        onRequestPermission = { requested = true },
                        onChooseOnlineServices = {},
                        onEnjoySequenceComplete = {},
                    )
                }
            }
        }
        // Apply the initial window insets before sampling the wordmark during its 120 ms hold.
        rule.mainClock.advanceTimeByFrame()
        val brand = rule.onNodeWithText("ELOVAIRE").assertIsDisplayed()
        val centeredBrand = brand.getUnclippedBoundsInRoot()
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val brandCenterY = (centeredBrand.top.value + centeredBrand.bottom.value) / 2f
        val rootCenterY = (root.top.value + root.bottom.value) / 2f
        assertTrue("Wordmark $centeredBrand should be centered in $root", abs(brandCenterY - rootCenterY) < 50f)
        rule.onNodeWithText(copy.firstLaunchPermissionMessage).assertDoesNotExist()
        rule.mainClock.advanceTimeBy(760L)
        rule.onNodeWithText(copy.firstLaunchPermissionTitle).assertDoesNotExist()
        rule.mainClock.advanceTimeBy(240L)
        awaitConfigurationStack()
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()
        rule.onNodeWithText(copy.firstLaunchPermissionTitle).assertIsDisplayed()
        val message = rule.onNodeWithText(copy.firstLaunchPermissionMessage).assertIsDisplayed()
        assertTrue(brand.getUnclippedBoundsInRoot().top.value >= 40f)
        assertTrue(brand.getUnclippedBoundsInRoot().bottom < message.getUnclippedBoundsInRoot().top)
        val access = rule.onNodeWithText(copy.firstLaunchPermissionButton)
        val button = access.getUnclippedBoundsInRoot()
        assertTrue(abs(button.left.value + button.right.value - root.left.value - root.right.value) < 4f)
        access.performClick()
        rule.runOnIdle { assertTrue(requested) }
    }

    @Test
    fun loadingScreenKeepsBrandWithoutPermissionButton() {
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    FirstLaunchPermissionLoadingScreen(
                        step = InitialConfigurationStep.EnjoyMusic,
                        onRequestPermission = {},
                        onChooseOnlineServices = {},
                        onEnjoySequenceComplete = {},
                    )
            }
        }
        rule.onNodeWithText("ELOVAIRE").assertIsDisplayed()
        rule.onNodeWithText(rootUiCopy(AppLanguage.English).firstLaunchPermissionButton).assertDoesNotExist()
    }

    @Test
    fun welcomeTitleIsLocalizedForEverySupportedLanguage() {
        AppLanguage.values().forEach { language ->
            val title = rootUiCopy(language).firstLaunchPermissionTitle
            assertTrue("${language.name}: $title", title.contains("Elovaire"))
        }
        assertEquals(
            "Welcome to Elovaire",
            rootUiCopy(AppLanguage.English).firstLaunchPermissionTitle,
        )
    }

    @Test
    fun onlineAndEnjoyCopyIsLocalizedForEverySupportedLanguage() {
        AppLanguage.values().forEach { language ->
            val copy = initialConfigurationCopy(language)
            assertTrue("${language.name} missing online title", copy.onlineServicesTitle.isNotBlank())
            assertTrue("${language.name} missing online description", copy.onlineServicesMessage.isNotBlank())
            assertTrue("${language.name} missing defer label", copy.notNow.isNotBlank())
            assertTrue("${language.name} missing allow label", copy.allowAccess.isNotBlank())
            assertTrue("${language.name} missing final title", copy.enjoyMusicTitle.isNotBlank())
            assertTrue("${language.name} missing final description", copy.enjoyMusicMessage.isNotBlank())
            listOf("LRCLIB", "YouTube Music", "MusicBrainz", "Wikidata", "Google Books", "Open Library", "GitHub", "IP")
                .forEach { disclosure ->
                    assertTrue("${language.name} missing $disclosure disclosure", copy.onlineServicesMessage.contains(disclosure))
                }
        }
        val english = initialConfigurationCopy(AppLanguage.English)
        assertEquals("Online services", english.onlineServicesTitle)
        assertEquals(
            "With online services on, Elovaire may send limited song, artist or audiobook details to LRCLIB, " +
                "YouTube Music, MusicBrainz, Wikidata, Wikipedia, Google Books and Open Library for lyrics, " +
                "artist info and images, or audiobook info. These services receive your IP and request time; " +
                "GitHub checks are separate, and you can change this in Settings",
            english.onlineServicesMessage,
        )
        assertEquals("Ultimately that's the most important thing", english.enjoyMusicMessage)
    }

    @Test
    fun onlineServicesStepKeepsBothChoicesVisibleAndReportsSelection() {
        var selected: Boolean? = null
        val copy = initialConfigurationCopy(AppLanguage.English)
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    FirstLaunchPermissionLoadingScreen(
                        step = InitialConfigurationStep.OnlineServices,
                        onRequestPermission = {},
                        onChooseOnlineServices = { selected = it },
                        onEnjoySequenceComplete = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000L)
        awaitConfigurationStack()
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()
        rule.onNodeWithText(copy.onlineServicesTitle).assertIsDisplayed()
        rule.onNodeWithText(copy.notNow).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(false, selected) }
        rule.onNodeWithText(copy.allowAccess).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(true, selected) }
    }

    @Test
    fun enjoyStepCompletesAfterAtLeastTwoAndAHalfSeconds() {
        var completedAt = 0L
        val startedAt = SystemClock.elapsedRealtime()
        rule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.English) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    FirstLaunchPermissionLoadingScreen(
                        step = InitialConfigurationStep.EnjoyMusic,
                        onRequestPermission = {},
                        onChooseOnlineServices = {},
                        onEnjoySequenceComplete = { completedAt = SystemClock.elapsedRealtime() },
                    )
                }
            }
        }
        rule.waitUntil(timeoutMillis = 4_000L) { completedAt > 0L }
        assertTrue(completedAt - startedAt >= 2_500L)
        val copy = initialConfigurationCopy(AppLanguage.English)
        rule.onNodeWithText(copy.enjoyMusicTitle).assertIsDisplayed()
        rule.onNodeWithText(copy.enjoyMusicMessage).assertIsDisplayed()
    }

    private fun awaitConfigurationStack() {
        if (!rule.mainClock.autoAdvance) rule.mainClock.autoAdvance = true
        rule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                rule.onNodeWithTag("first_launch_configuration_stack").assertIsDisplayed()
            }.isSuccess
        }
    }
}
