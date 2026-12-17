package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AndroidCapabilities
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import elovaire.music.droidbeauty.app.data.library.network.NetworkAvailability
import elovaire.music.droidbeauty.app.data.library.network.NetworkCredentials
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibraryProtocol
import elovaire.music.droidbeauty.app.data.library.network.NetworkLibrarySource
import elovaire.music.droidbeauty.app.data.library.network.NetworkProbeResult
import elovaire.music.droidbeauty.app.data.library.network.JellyfinLibrary
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkSourceEditorTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    private fun grantDiscoveryPermissionUnlessTestingPermissionFlow() {
        val arguments = InstrumentationRegistry.getArguments()
        if (arguments.getString("codexPermissionPrompt") == "true" ||
            arguments.getString("codexPermissionDenied") == "true"
        ) return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (!context.hasLocalNetworkPermission()) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, AndroidCapabilities.LOCAL_NETWORK_PERMISSION)
        }
    }

    @Test
    fun editingJellyfinRetainsTheSelectedLibraryWithoutAskingForAFolder() {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key", serverLibraryId = "library")
        var saved: NetworkLibrarySource? = null
        var savedCredentials: NetworkCredentials? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English, folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                    onAddFolder = {}, onAddNetworkSource = { value, credentials -> saved = value; savedCredentials = credentials }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {},
                    onListJellyfinLibraries = { _, _, _, _ -> listOf(JellyfinLibrary("library", "Music")) },
                )
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_path").assertDoesNotExist()
        rule.onNodeWithTag("network_source_name").performTextReplacement("Renamed")
        rule.onNodeWithTag("network_source_continue").assertIsEnabled().performClick()
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.onNodeWithText("Music").performClick()
        rule.runOnIdle {
            assertEquals(source.copy(name = "Renamed"), saved)
            assertEquals(NetworkCredentials("user", ""), savedCredentials)
        }
    }

    @Test
    fun jellyfinLibrarySelectionSavesOnlyAfterExplicitChoice() {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key", serverLibraryId = "old")
        var saved: NetworkLibrarySource? = null
        var credentialArgs: List<String>? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English, folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                    onAddFolder = {}, onAddNetworkSource = { value, _ -> saved = value }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {},
                    onListJellyfinLibraries = { id, server, username, password ->
                        credentialArgs = listOf(id, server, username, password)
                        listOf(JellyfinLibrary("old", "Old library"), JellyfinLibrary("new", "New library"))
                    },
                )
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.onNodeWithText("New library").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(null, saved)
            assertEquals(listOf("fixture", "https://server.example", "user", ""), credentialArgs)
        }
        rule.onNodeWithText("New library").performClick()
        rule.runOnIdle { assertEquals(source.copy(serverLibraryId = "new"), saved) }
    }

    @Test
    fun jellyfinCanUseAllAvailableMusicLibraries() {
        val source = NetworkLibrarySource("fixture", "My Server", NetworkLibraryProtocol.Jellyfin,
            "https://server.example", "", "user", "key", serverLibraryId = "old")
        var saved: NetworkLibrarySource? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English, folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                    onAddFolder = {}, onAddNetworkSource = { value, _ -> saved = value }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {},
                    onListJellyfinLibraries = { _, _, _, _ -> listOf(JellyfinLibrary("old", "Music")) },
                )
            }
        }
        rule.onNodeWithText("My Server").performClick()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.onNodeWithText("all songs").performClick()
        rule.runOnIdle { assertEquals(source.copy(serverLibraryId = null), saved) }
    }

    @Test
    fun discoveryCanBeDismissedWithoutChangingTheSource() {
        grantDiscoveryPermissionUnlessTestingPermissionFlow()
        val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English, folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                    onAddFolder = {}, onAddNetworkSource = { _, _ -> }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }
        rule.onNodeWithText("My NAS").performClick()
        rule.onNodeWithTag("network_source_discover").performClick()
        if (InstrumentationRegistry.getArguments().getString("codexPermissionPrompt") == "true") {
            val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val allow = device.wait(androidx.test.uiautomator.Until.findObject(
                androidx.test.uiautomator.By.res("com.android.permissioncontroller", "permission_allow_button")), 10_000)
            checkNotNull(allow).click()
            device.wait(androidx.test.uiautomator.Until.gone(
                androidx.test.uiautomator.By.res("com.android.permissioncontroller", "permission_allow_button")), 10_000)
            rule.waitUntil(10_000) {
                runCatching { rule.onAllNodesWithText("Cancel").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
        }
        if (InstrumentationRegistry.getArguments().getString("codexPermissionDenied") == "true") {
            rule.onNodeWithText("Allow local network access in Android settings").assertIsDisplayed()
        }
        rule.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        rule.onNodeWithText("nas.example").assertIsDisplayed()
    }

    @Test
    fun discoveryDialogAndDraftSurviveRestoration() {
        grantDiscoveryPermissionUnlessTestingPermissionFlow()
        val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            ElovaireTheme(ThemeMode.Light, TextSizePreset.ExtraLarge) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.Polish, folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                    onAddFolder = {}, onAddNetworkSource = { _, _ -> }, onRemoveFolder = {},
                    onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }
        rule.onNodeWithText("My NAS").performClick()
        rule.onNodeWithTag("network_source_server").performTextReplacement("media.example")
        rule.onNodeWithTag("network_source_discover").performClick()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Anuluj").assertIsDisplayed().performClick()
        rule.onNodeWithText("media.example").assertIsDisplayed()
    }

    @Test
    fun discoveredServerCanBeSelectedInTheEditor() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexNsdFixture") == "true")
        grantDiscoveryPermissionUnlessTestingPermissionFlow()
        val context = rule.activity.applicationContext
        val manager = context.getSystemService(android.net.nsd.NsdManager::class.java)
        val name = "Elovaire-Fixture-${java.util.UUID.randomUUID()}"
        val registered = java.util.concurrent.CountDownLatch(1)
        val registration = object : android.net.nsd.NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: android.net.nsd.NsdServiceInfo) { registered.countDown() }
            override fun onRegistrationFailed(info: android.net.nsd.NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(info: android.net.nsd.NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: android.net.nsd.NsdServiceInfo, error: Int) = Unit
        }
        val service = android.net.nsd.NsdServiceInfo().apply { serviceName = name; serviceType = "_smb._tcp."; port = 1445 }
        manager.registerService(service, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, registration)
        try {
            check(registered.await(15, java.util.concurrent.TimeUnit.SECONDS))
            val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
            rule.setContent {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    LibraryFoldersScreen(
                        appLanguage = AppLanguage.English, folders = emptyList(), networkSources = listOf(source),
                        networkProbeResults = emptyMap(), songs = emptyList(), bottomPadding = 0.dp, onBack = {},
                        onAddFolder = {}, onAddNetworkSource = { _, _ -> }, onRemoveFolder = {},
                        onRemoveNetworkSource = {}, onRefresh = {},
                    )
                }
            }
            rule.onNodeWithText("My NAS").performClick()
            rule.onNodeWithTag("network_source_discover").performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(name).performClick()
            rule.onNodeWithTag("network_source_server").assertExists()
            rule.onNodeWithText("nas.example").assertDoesNotExist()
            rule.onNodeWithText(":1445", substring = true).assertIsDisplayed()
        } finally {
            manager.unregisterService(registration)
        }
    }

    @Test
    fun removalConfirmsOfflineDownloadsWillAlsoBeRemoved() {
        val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
        var removed: NetworkLibrarySource? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.ExtraLarge) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English,
                    folders = emptyList(), networkSources = listOf(source), networkProbeResults = emptyMap(),
                    songs = emptyList(), bottomPadding = 0.dp, onBack = {}, onAddFolder = {},
                    onAddNetworkSource = { _, _ -> }, onRemoveFolder = {},
                    onRemoveNetworkSource = { removed = it }, onRefresh = {},
                )
            }
        }
        rule.onNodeWithText("My NAS").performTouchInput { longClick() }
        rule.onNodeWithContentDescription("Remove").performClick()
        rule.onNodeWithText("Offline downloads for this source will also be removed").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("screencap -p /sdcard/Download/offline-source-removal.png")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        rule.onNodeWithText("Remove").performClick()
        rule.runOnIdle { assertEquals(source, removed) }
    }

    @Test
    fun editingExistingSourceRetainsIdentityAndDraftAfterRestoration() {
        val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
        var saved: NetworkLibrarySource? = null
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English,
                    folders = emptyList(), networkSources = listOf(source), networkProbeResults = emptyMap(),
                    songs = emptyList(), bottomPadding = 0.dp, onBack = {}, onAddFolder = {},
                    onAddNetworkSource = { value, _ -> saved = value },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }

        rule.onNodeWithText("My NAS").performClick()
        rule.onNodeWithTag("network_source_server").performTextReplacement("media.example")
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("media.example").assertIsDisplayed()
        rule.onNodeWithTag("network_source_continue").assertIsEnabled().performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.onNodeWithTag("network_source_confirm").performClick()
        rule.runOnIdle {
            assertEquals(source.id, saved?.id)
            assertEquals(source.credentialKey, saved?.credentialKey)
            assertEquals("media.example", saved?.server)
        }
    }

    @Test
    fun saveWaitsForFreshProbeAndRequiresPasswordOnSecondStep() {
        val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
        var result by mutableStateOf(NetworkProbeResult(NetworkAvailability.Available))
        var saves = 0
        var savedSource: NetworkLibrarySource? = null
        var savedCredentials: NetworkCredentials? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English,
                    folders = emptyList(), networkSources = listOf(source),
                    networkProbeResults = mapOf(source.id to result), songs = emptyList(), bottomPadding = 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { saved, credentials ->
                        saves++
                        savedSource = saved
                        savedCredentials = credentials
                    },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }

        rule.onNodeWithText("My NAS").performClick()
        rule.onNodeWithText("Network source").assertIsDisplayed()
        rule.onNodeWithText("SMB2/3").assertIsSelected()
        rule.onNodeWithTag("network_source_continue").assertIsEnabled().performClick()
        rule.onNodeWithTag("network_source_password").assertIsDisplayed()
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()

        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(1, saves)
            assertEquals("nas.example", savedSource?.server)
            assertEquals("secret", savedCredentials?.password)
            result = NetworkProbeResult(NetworkAvailability.Checking)
        }
        rule.onNodeWithText("Network source").assertIsDisplayed()
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()

        rule.runOnIdle { result = NetworkProbeResult(NetworkAvailability.Available) }
        rule.onNodeWithText("My NAS").assertIsDisplayed()
        rule.onAllNodesWithTag("network_source_password").assertCountEquals(0)
    }

    @Test
    fun webDavRootCanContinueWithoutPathButStillRequiresPassword() {
        val source = NetworkLibrarySource("dav", "My WebDAV", NetworkLibraryProtocol.WebDav, "https://nas.example/music", "", "user", "key")
        var savedSource: NetworkLibrarySource? = null
        var savedCredentials: NetworkCredentials? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English,
                    folders = emptyList(), networkSources = listOf(source), networkProbeResults = emptyMap(),
                    songs = emptyList(), bottomPadding = 0.dp, onBack = {}, onAddFolder = {},
                    onAddNetworkSource = { saved, credentials ->
                        savedSource = saved
                        savedCredentials = credentials
                    },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }

        rule.onNodeWithText("My WebDAV").performClick()
        rule.onNodeWithTag("network_source_continue").assertIsEnabled().performClick()
        rule.onNodeWithTag("network_source_password").assertIsDisplayed()
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_password").performTextInput("webdav-password")
        rule.onNodeWithTag("network_source_confirm").performClick()

        rule.runOnIdle {
            assertEquals("", savedSource?.shareOrPath)
            assertEquals("webdav-password", savedCredentials?.password)
        }
    }

    @Test
    fun protocolChangesKeepConnectionDetailsAcrossBothSteps() {
        val source = NetworkLibrarySource("fixture", "My NAS", NetworkLibraryProtocol.Smb, "nas.example", "Music", "user", "key")
        var saved: NetworkLibrarySource? = null
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English,
                    folders = emptyList(), networkSources = listOf(source), networkProbeResults = emptyMap(),
                    songs = emptyList(), bottomPadding = 0.dp, onBack = {}, onAddFolder = {},
                    onAddNetworkSource = { value, _ -> saved = value },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }

        rule.onNodeWithText("My NAS").performClick()
        rule.onNodeWithText("WebDAV HTTPS").performClick().assertIsSelected()
        rule.onAllNodesWithTag("network_source_domain").assertCountEquals(0)
        rule.onNodeWithText("nas.example").assertIsDisplayed()
        rule.onNodeWithText("SMB2/3").performClick().assertIsSelected()
        rule.onNodeWithText("Music").assertIsDisplayed()
        rule.onNodeWithTag("network_source_continue").performClick()
        rule.onNodeWithTag("network_source_password").performTextInput("secret")
        rule.onNodeWithTag("network_source_password").performImeAction()
        rule.onNodeWithTag("network_source_confirm").assertIsDisplayed().assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle {
            assertEquals(NetworkLibraryProtocol.Smb, saved?.protocol)
            assertEquals("nas.example", saved?.server)
            assertEquals("Music", saved?.shareOrPath)
        }
    }

    @Test
    fun newSourceRequiresNameAddressAndSmbShareBeforePasswordCanBeConfirmed() {
        var results by mutableStateOf(emptyMap<String, NetworkProbeResult>())
        var savedSource: NetworkLibrarySource? = null
        var savedCredentials: NetworkCredentials? = null
        var saveAttempts = 0
        rule.setContent {
            ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                LibraryFoldersScreen(
                    appLanguage = AppLanguage.English,
                    folders = emptyList(), networkSources = emptyList(),
                    networkProbeResults = results, songs = emptyList(), bottomPadding = 0.dp,
                    onBack = {}, onAddFolder = {}, onAddNetworkSource = { source, credentials ->
                        saveAttempts++
                        savedSource = source
                        savedCredentials = credentials
                        results = mapOf(source.id to NetworkProbeResult(NetworkAvailability.Checking))
                    },
                    onRemoveFolder = {}, onRemoveNetworkSource = {}, onRefresh = {},
                )
            }
        }

        rule.onNodeWithText("Add source").performClick()
        rule.onNodeWithText("Network source").performClick()
        rule.onNodeWithTag("network_source_continue").assertIsNotEnabled()

        rule.onNodeWithTag("network_source_name").performTextInput("Living room NAS")
        rule.onNodeWithTag("network_source_continue").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_server").performTextInput("192.168.1.20")
        rule.onNodeWithTag("network_source_continue").assertIsNotEnabled()
        val list = rule.onNodeWithTag("network_source_editor_list").getUnclippedBoundsInRoot()
        val action = rule.onNodeWithTag("network_source_continue").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("The continue action must not cover the scrolling fields", list.bottom <= action.top)
        rule.onNodeWithTag("network_source_editor_list").performScrollToNode(hasTestTag("network_source_path"))
        rule.onNodeWithTag("network_source_path").performTextInput("Music")
        rule.onNodeWithTag("network_source_continue").assertIsEnabled().performClick()

        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("network_source_password").performTextInput("nas-secret")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(1, saveAttempts)
            assertEquals("Living room NAS", savedSource?.name)
            assertEquals("192.168.1.20", savedSource?.server)
            assertEquals("Music", savedSource?.shareOrPath)
            assertEquals("nas-secret", savedCredentials?.password)
            assertEquals(NetworkAvailability.Checking, results[savedSource?.id]?.availability)
        }
        rule.onNodeWithTag("network_source_confirm").assertIsNotEnabled()
        rule.runOnIdle {
            results = mapOf(savedSource!!.id to NetworkProbeResult(NetworkAvailability.AuthenticationRequired))
        }
        rule.onNodeWithText("Authentication required").assertIsDisplayed()
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled()
        rule.onNodeWithTag("network_source_password").performTextReplacement("retry-secret")
        rule.onNodeWithTag("network_source_confirm").assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(2, saveAttempts)
            assertEquals("retry-secret", savedCredentials?.password)
            assertEquals(NetworkAvailability.Checking, results[savedSource?.id]?.availability)
        }
        rule.runOnIdle {
            results = mapOf(savedSource!!.id to NetworkProbeResult(NetworkAvailability.Available))
        }
        rule.onAllNodesWithTag("network_source_password").assertCountEquals(0)
    }
}
