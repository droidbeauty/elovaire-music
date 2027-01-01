package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.network.JellyfinLibrary
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.SftpEndpoint
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspection
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ServerProtocolSelectionTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()
    private var saved: NetworkLibrarySource? = null
    private var secret: NetworkCredentials? = null
    private val fingerprint = "SHA256:" + "A".repeat(43)

    private fun openEditor(narrow: Boolean = false) {
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                Box(if (narrow) Modifier.width(420.dp).fillMaxHeight() else Modifier.fillMaxSize()) {
                    LibraryFoldersScreen(AppLanguage.English, emptyList(), emptyList(), emptyMap(), emptyList(), 0.dp,
                        onBack = {}, onAddFolder = {}, onAddNetworkSource = { source, credentials -> saved = source; secret = credentials },
                        onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                        onInspectSftpHost = { _, server -> SftpHostInspection(SftpEndpoint.parse(server).identity, fingerprint) },
                        onCheckOpenSubsonicApiKey = { true },
                        onResolveOpenSubsonicApiKey = { _, _, _, _ -> "account" },
                        onListJellyfinLibraries = { _, _, _, _ -> listOf(JellyfinLibrary("library", "Music collection")) })
                }
            }
        }
        rule.onNodeWithText("Add source").performClick()
        rule.onNodeWithText("Network source").performClick()
    }

    private fun fill(tag: String, value: String) {
        rule.onNodeWithTag("network_source_editor_list").performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).performTextInput(value)
    }

    @Test fun editingAnExistingSourceShowsItsSelectedType() {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.OpenSubsonic,
            "https://server.example", "", "user", "key")
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {})
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_protocol_OpenSubsonic").assertIsDisplayed().assertIsSelected()
    }

    private fun capture(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        rule.activity.cacheDir.resolve("$name.png").outputStream().use {
            assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun allServerTypesFitWithoutHorizontalScrolling() {
        openEditor(narrow = true)
        val picker = rule.onNodeWithTag("network_protocol_selector").getUnclippedBoundsInRoot()
        NetworkLibraryProtocol.entries.forEach { protocol ->
            val option = rule.onNodeWithTag("network_protocol_${protocol.name}").assertIsDisplayed()
            val bounds = option.getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= picker.left && bounds.right <= picker.right)
            assertTrue(bounds.bottom - bounds.top >= 47.dp)
        }
        rule.onNodeWithTag("network_protocol_Smb").assertIsSelected()
    }

    @Test fun protocolAndActionsFollowTheEditorWidth() {
        openEditor()
        val picker = rule.onNodeWithTag("network_protocol_selector").getUnclippedBoundsInRoot()
        val action = rule.onNodeWithTag("network_source_continue").getUnclippedBoundsInRoot()
        assertTrue(picker.right - picker.left <= 600.dp && picker.left == action.left && picker.right == action.right)
        capture("nas-editor")
        rule.onNodeWithTag("network_protocol_OpenSubsonic").assertIsDisplayed().performClick().assertIsSelected()
        rule.onNodeWithTag("network_source_read_only").assertIsDisplayed()
    }

    @Test fun newSftpSourceRequiresHostApproval() {
        openEditor()
        rule.onNodeWithTag("network_protocol_Sftp").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithTag("network_source_read_only").assertIsDisplayed()
        fill("network_source_name", "NAS")
        fill("network_source_server", "nas.example")
        fill("network_source_path", "Music")
        fill("network_source_username", "user")
        rule.onNodeWithTag("network_source_continue").assertIsEnabled().performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.onNodeWithTag("sftp_host_fingerprint").assertIsDisplayed()
        rule.runOnIdle { assertNull(saved) }
        rule.onNodeWithTag("sftp_trust_host").performClick()
        rule.runOnIdle {
            assertEquals(NetworkLibraryProtocol.Sftp, saved?.protocol)
            assertEquals(fingerprint, saved?.sftpHostKeyFingerprint)
            assertEquals("secret", secret?.password)
        }
    }

    @Test fun returningToTheServerDetailsClearsTheSftpPassword() {
        openEditor()
        rule.onNodeWithTag("network_protocol_Sftp").performScrollTo().performClick()
        fill("network_source_name", "NAS")
        fill("network_source_server", "nas.example")
        fill("network_source_username", "user")
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("network_source_editor_list").performScrollToNode(hasTestTag("network_source_server"))
        rule.onNodeWithTag("network_source_server").performTextReplacement("other.example")
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_password").performTextInput("replacement")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
    }

    @Test fun newOpenSubsonicApiKeyResolvesItsAccount() {
        openEditor()
        rule.onNodeWithTag("network_protocol_OpenSubsonic").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithTag("network_source_read_only").assertIsDisplayed()
        rule.onNodeWithTag("network_source_path").assertDoesNotExist()
        fill("network_source_name", "Music")
        fill("network_source_server", "https://server.example")
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("opensubsonic_api_key").performClick()
        capture("nas-credentials")
        rule.onNodeWithTag("network_source_password").performTextInput("api-key")
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.runOnIdle {
            assertEquals(NetworkLibraryProtocol.OpenSubsonic, saved?.protocol)
            assertEquals("account", saved?.username)
            assertEquals("api-key", secret?.apiKey)
        }
    }

    @Test fun newJellyfinSourceRequiresAnAccountAndLibraryChoice() {
        openEditor()
        rule.onNodeWithTag("network_protocol_Jellyfin").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithTag("network_source_path").assertDoesNotExist()
        fill("network_source_name", "Music")
        fill("network_source_server", "https://server.example")
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_account").assertIsDisplayed().performTextInput("user")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
        rule.onNodeWithTag("network_source_account").performTextReplacement("")
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        fill("network_source_username", "user")
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.onNodeWithText("Music collection").performClick()
        rule.runOnIdle {
            assertEquals(NetworkLibraryProtocol.Jellyfin, saved?.protocol)
            assertEquals("library", saved?.serverLibraryId)
        }
    }
}
