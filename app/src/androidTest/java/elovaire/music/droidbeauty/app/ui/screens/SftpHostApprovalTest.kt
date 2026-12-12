package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.SftpEndpoint
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspection
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspector
import elovaire.music.droidbeauty.app.data.library.network.SftpNetworkFileSystem
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentialStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkFileSystemRegistry
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySourceStore
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SftpHostApprovalTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()
    private val oldKey = "SHA256:" + "A".repeat(43)
    private val newKey = "SHA256:" + "B".repeat(42) + "A"
    private val endpoint = SftpEndpoint.parse("nas.example").identity

    private fun source(fingerprint: String?) = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.Sftp,
        "nas.example", "Music", "user", "key", sftpHostKeyFingerprint = fingerprint,
        sftpTrustEndpoint = endpoint.takeIf { fingerprint != null })

    private fun enterEditor(useSemanticConfirm: Boolean = false) {
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        if (useSemanticConfirm) {
            rule.onNodeWithTag("network_source_confirm").performSemanticsAction(SemanticsActions.OnClick)
        } else {
            rule.onNodeWithTag("network_source_confirm").performClick()
        }
    }

    @Test fun unknownHostRequiresDeliberateApproval() {
        var saved: NetworkLibrarySource? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source(null)), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, _ -> saved = value },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onInspectSftpHost = { _, _ -> SftpHostInspection(endpoint, newKey) })
            }
        }
        enterEditor()
        rule.onNodeWithText("Verify this fingerprint with your server administrator through a trusted channel before trusting this server")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("sftp_host_fingerprint").performScrollTo().assertIsDisplayed().assertTextEquals(newKey)
        rule.runOnIdle { assertNull(saved) }
        rule.onNodeWithTag("sftp_trust_host").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertEquals(newKey, saved?.sftpHostKeyFingerprint)
            assertEquals(endpoint, saved?.sftpTrustEndpoint)
        }
    }

    @Test fun changedHostCannotReplaceTrustWithoutApproval() {
        var saved: NetworkLibrarySource? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source(oldKey)), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, _ -> saved = value },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onInspectSftpHost = { _, _ -> SftpHostInspection(endpoint, newKey) })
            }
        }
        enterEditor()
        rule.onNodeWithText("The server’s identity has changed. Verify the new fingerprint through a trusted channel before trusting it")
            .performScrollTo().assertIsDisplayed()
        rule.runOnIdle { assertNull(saved) }
        rule.onNodeWithText("Cancel").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { assertNull(saved) }
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.onNodeWithTag("sftp_trust_host").performScrollTo().assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(newKey, saved?.sftpHostKeyFingerprint) }
    }

    @Test fun realInspectedHostIsApprovedBeforeCredentialsAreUsed() {
        val expected = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", expected != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = NetworkFileSystemRegistry(NetworkLibrarySourceStore(context), NetworkCredentialStore(context), emptyMap())
        val inspector = SftpHostInspector(registry)
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.Sftp,
            "127.0.0.1:22222", "Music", "test", "key")
        var saved: NetworkLibrarySource? = null
        var credentials: NetworkCredentials? = null
        try {
            rule.setContent {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                        onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, secret -> saved = value; credentials = secret },
                        onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {}, onInspectSftpHost = inspector::inspect)
                }
            }
            rule.onNodeWithText("My Server").performClick()
            rule.onNodeWithTag("network_source_continue").performClick()
            rule.onNodeWithTag("network_source_password").performTextInput("fixture")
            rule.onNodeWithTag("network_source_confirm").performClick()
            rule.waitUntil(15_000) {
                runCatching { rule.onNodeWithTag("sftp_host_fingerprint").fetchSemanticsNode(); true }.getOrDefault(false)
            }
            rule.onNodeWithText(requireNotNull(expected)).performScrollTo().assertIsDisplayed()
            rule.runOnIdle { assertNull(saved) }
            rule.onNodeWithTag("sftp_trust_host").performScrollTo().assertIsDisplayed().performClick()
            rule.waitUntil(5_000) { saved != null }
            val fs = SftpNetworkFileSystem()
            try {
                assertEquals(NetworkAvailability.Available, fs.probeBlocking(requireNotNull(saved), requireNotNull(credentials)).availability)
            } finally { fs.release() }
        } finally { registry.release() }
    }

    @Test fun cancellingInspectionCannotSaveAStaleResult() {
        val response = CompletableDeferred<SftpHostInspection>()
        var saved: NetworkLibrarySource? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source(null)), emptyMap(), emptyList(), 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, _ -> saved = value },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                    onInspectSftpHost = { _, _ -> withContext(NonCancellable) { response.await() } })
            }
        }
        enterEditor(useSemanticConfirm = true)
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnIdle { response.complete(SftpHostInspection(endpoint, newKey)) }
        rule.onNodeWithTag("network_source_continue").assertIsDisplayed()
        rule.onNodeWithTag("sftp_host_fingerprint").assertDoesNotExist()
        rule.runOnIdle { assertNull(saved) }
    }
}
