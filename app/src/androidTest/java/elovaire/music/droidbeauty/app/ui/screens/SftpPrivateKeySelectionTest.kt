package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.SftpEndpoint
import elovaire.music.droidbeauty.app.data.library.network.SftpHostInspection
import elovaire.music.droidbeauty.app.data.library.network.SftpNetworkFileSystem
import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import java.util.UUID
import java.security.KeyPairGenerator
import java.io.StringWriter
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemWriter
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SftpPrivateKeySelectionTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun selectedPrivateKeyAndPassphraseReachTheCredentialSave() {
        val source = NetworkLibrarySource("source", "SFTP server", NetworkLibraryProtocol.Sftp,
            "nas.example", "Music", "user", "key", sftpHostKeyFingerprint = "SHA256:" + "A".repeat(43),
            sftpTrustEndpoint = SftpEndpoint.parse("nas.example").identity)
        val registry = FixtureRegistry()
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        val key = "-----BEGIN " + "PRIVATE KEY-----\nYWJj\n-----END PRIVATE KEY-----\n"
        val file = rule.activity.filesDir.resolve("updates/sftp-key-${UUID.randomUUID()}.pem")
        file.parentFile?.mkdirs()
        file.writeText(key)
        var saved: NetworkCredentials? = null
        try {
            val uri = FileProvider.getUriForFile(rule.activity, "${rule.activity.packageName}.update.fileprovider", file)
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                            onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, credentials -> saved = credentials },
                            onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                            onInspectSftpHost = { _, _ -> SftpHostInspection(requireNotNull(source.sftpTrustEndpoint),
                                requireNotNull(source.sftpHostKeyFingerprint)) })
                    }
                }
            }
            rule.onNodeWithText("SFTP server").performClick()
            rule.onNodeWithText("user").performTextReplacement("newuser")
            rule.onNodeWithTag("network_source_continue").performClick()
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag("network_source_confirm").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
            rule.onNodeWithTag("sftp_choose_key").performClick()
            rule.runOnUiThread { registry.deliver(uri) }
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag("sftp_remove_key").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
            rule.onNodeWithTag("network_source_password").performTextInput("key passphrase")
            rule.onNodeWithTag("network_source_confirm").assertIsEnabled().performClick()
            rule.runOnIdle {
                assertEquals("", saved?.password)
                assertEquals("newuser", saved?.username)
                assertEquals(key, saved?.privateKey)
                assertEquals("key passphrase", saved?.privateKeyPassphrase)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun invalidKeyCannotSilentlyReuseStoredCredentials() {
        val source = NetworkLibrarySource("source", "SFTP server", NetworkLibraryProtocol.Sftp,
            "nas.example", "Music", "user", "key", sftpHostKeyFingerprint = "SHA256:" + "A".repeat(43),
            sftpTrustEndpoint = SftpEndpoint.parse("nas.example").identity)
        val registry = FixtureRegistry()
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        val file = rule.activity.filesDir.resolve("updates/sftp-invalid-${UUID.randomUUID()}.pem")
        file.parentFile?.mkdirs()
        file.writeText("invalid fixture key")
        try {
            val uri = FileProvider.getUriForFile(rule.activity, "${rule.activity.packageName}.update.fileprovider", file)
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                            onBack = {}, onAddFolder = {}, onAddNetworkSource = { _, _ -> error("Unexpected save") },
                            onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                            onInspectSftpHost = { _, _ -> SftpHostInspection(requireNotNull(source.sftpTrustEndpoint),
                                requireNotNull(source.sftpHostKeyFingerprint)) })
                    }
                }
            }
            rule.onNodeWithText("SFTP server").performClick()
            rule.onNodeWithTag("network_source_continue").performClick()
            rule.onNodeWithTag("sftp_choose_key").performClick()
            rule.runOnUiThread { registry.deliver(uri) }
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag("sftp_remove_key").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Private key · Unavailable").assertIsDisplayed()
            rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
            rule.onNodeWithTag("sftp_remove_key").performClick()
            rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
        } finally {
            file.delete()
        }
    }

    @Test
    fun selectedPrivateKeyAuthenticatesToTheApprovedSftpServer() {
        val fingerprint = InstrumentationRegistry.getArguments().getString("codexSftpFingerprint")
        assumeTrue("Local SFTP fixture was not requested", fingerprint != null)
        val server = "127.0.0.1:22222"
        val source = NetworkLibrarySource("source", "SFTP server", NetworkLibraryProtocol.Sftp,
            server, "Music", "test", "key", sftpHostKeyFingerprint = fingerprint,
            sftpTrustEndpoint = SftpEndpoint.parse(server).identity)
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = StringWriter().also { output ->
            PemWriter(output).use { it.writeObject(PemObject("PRIVATE KEY", keyPair.private.encoded)) }
        }.toString()
        val file = rule.activity.filesDir.resolve("updates/sftp-key-${UUID.randomUUID()}.pem")
        file.parentFile?.mkdirs()
        file.writeText(pem)
        val registry = FixtureRegistry()
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        var savedSource: NetworkLibrarySource? = null
        var savedCredentials: NetworkCredentials? = null
        try {
            val uri = FileProvider.getUriForFile(rule.activity, "${rule.activity.packageName}.update.fileprovider", file)
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                        LibraryFoldersScreen(AppLanguage.English, emptyList(), listOf(source), emptyMap(), emptyList(), 0.dp,
                            onBack = {}, onAddFolder = {}, onAddNetworkSource = { value, credentials ->
                                savedSource = value
                                savedCredentials = credentials
                            }, onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                            onInspectSftpHost = { _, _ -> SftpHostInspection(requireNotNull(source.sftpTrustEndpoint),
                                requireNotNull(source.sftpHostKeyFingerprint)) })
                    }
                }
            }
            rule.onNodeWithText("SFTP server").performClick()
            rule.onNodeWithTag("network_source_continue").performClick()
            rule.onNodeWithTag("sftp_choose_key").performClick()
            rule.runOnUiThread { registry.deliver(uri) }
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag("sftp_remove_key").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("network_source_confirm").performClick()
            rule.runOnIdle { assertNotNull(savedCredentials) }
            val fs = SftpNetworkFileSystem()
            try {
                assertEquals(NetworkAvailability.Available, fs.probeBlocking(requireNotNull(savedSource), requireNotNull(savedCredentials)).availability)
            } finally { fs.release() }
        } finally { file.delete() }
    }

    private class FixtureRegistry : ActivityResultRegistry() {
        private var requestCode: Int? = null
        override fun <I : Any?, O : Any?> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) { this.requestCode = requestCode }
        fun deliver(uri: Uri) { dispatchResult(checkNotNull(requestCode), uri) }
    }
}
