package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenSubsonicCredentialSelectionTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    private fun exerciseMode(apiKey: Boolean) {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key")
        var saved: NetworkCredentials? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English, folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                    onAddFolder = {}, onAddNetworkSource = { _, credentials -> saved = credentials },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onCheckOpenSubsonicApiKey = { true },
                    onResolveOpenSubsonicApiKey = { _, _, _, username -> username },
                )
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
        rule.onNodeWithTag(if (apiKey) "opensubsonic_api_key" else "opensubsonic_password").performClick()
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_password").performTextInput("   ")
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_password").performTextReplacement("fixture-secret")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(if (apiKey) NetworkCredentials("user", "", apiKey = "fixture-secret")
                else NetworkCredentials("user", "fixture-secret"), saved)
        }
    }

    @Test fun apiKeyIsOfferedOnlyAfterServerAdvertisesIt() {
        val capability = CompletableDeferred<Boolean>()
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key")
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {}, onCheckOpenSubsonicApiKey = { capability.await() })
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("opensubsonic_api_key").assertDoesNotExist()
        rule.runOnIdle { capability.complete(true) }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("opensubsonic_api_key").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun apiKeyIdentifiesTheAccountWhenUsernameIsBlank() {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "", "key")
        var savedSource: NetworkLibrarySource? = null
        var savedCredentials: NetworkCredentials? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, credentials ->
                        savedSource = value; savedCredentials = credentials
                    }, onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onCheckOpenSubsonicApiKey = { true },
                    onResolveOpenSubsonicApiKey = { _, _, key, username ->
                        assertEquals("fixture-key", key); assertEquals("", username); "actual-user"
                    })
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("opensubsonic_api_key").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("fixture-key")
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.runOnIdle {
            assertEquals("actual-user", savedSource?.username)
            assertEquals(NetworkCredentials("actual-user", "", apiKey = "fixture-key"), savedCredentials)
        }
    }

    @Test fun cancelledAccountLookupDoesNotSaveTheSource() {
        val response = CompletableDeferred<String>()
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "", "key")
        var saved = false
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> saved = true },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onCheckOpenSubsonicApiKey = { true },
                    onResolveOpenSubsonicApiKey = { _, _, _, _ -> withContext(NonCancellable) { response.await() } })
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("opensubsonic_api_key").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("fixture-key")
        rule.onNodeWithTag("network_source_confirm").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { response.complete("actual-user") }
        rule.onNodeWithTag("network_source_continue").assertIsEnabled()
        rule.runOnIdle { assertEquals(false, saved) }
    }

    @Test fun sourceChangesInvalidatePendingAccountLookup() {
        val response = CompletableDeferred<String>()
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "", "key")
        var current by mutableStateOf(source)
        var saved = false
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(current), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> saved = true },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onCheckOpenSubsonicApiKey = { true },
                    onResolveOpenSubsonicApiKey = { _, _, _, _ -> withContext(NonCancellable) { response.await() } })
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("opensubsonic_api_key").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("fixture-key")
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.runOnIdle { current = source.copy(server = "https://other.example") }
        rule.waitForIdle()
        rule.runOnIdle { response.complete("actual-user") }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(false, saved) }
    }

    @Test fun unsupportedServerDoesNotOfferApiKey() {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key")
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {}, onCheckOpenSubsonicApiKey = { false })
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("opensubsonic_api_key").assertDoesNotExist()
        rule.onNodeWithTag("network_source_password").performTextInput("password")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
    }

    @Test fun apiKeyRequiresExplicitInput() = exerciseMode(apiKey = true)
    @Test fun passwordRequiresExplicitInput() = exerciseMode(apiKey = false)
}
