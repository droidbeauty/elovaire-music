package elovaire.music.droidbeauty.app.ui.screens

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.data.playlists.deserializePlaylists
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.domain.model.Playlist
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import elovaire.music.droidbeauty.app.domain.model.ThemeMode
import elovaire.music.droidbeauty.app.ui.i18n.playlistManagementCopy
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import elovaire.music.droidbeauty.app.ui.theme.ElovaireTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistExportRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun exportSurvivesRecreationWhileDocumentPickerIsOpen() {
        val registry = TestActivityResultRegistry()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = registry
        }
        val playlist = Playlist(id = 7L, name = "Test playlist", songIds = listOf(11L, 12L))
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                ElovaireTheme(ThemeMode.Dark, TextSizePreset.Default) {
                    ManagePlaylistsScreen(
                        appLanguage = AppLanguage.English,
                        playlists = listOf(playlist),
                        songsById = emptyMap(),
                        bottomPadding = 0.dp,
                        onBack = {},
                        onImportPlaylists = { error("Unexpected import") },
                    )
                }
            }
        }
        val output = java.io.File.createTempFile("playlist-export-", ".elv", rule.activity.cacheDir)
        try {
            rule.onNodeWithContentDescription(playlistManagementCopy(AppLanguage.English).exportAction).performClick()
            assertNotNull(registry.requestCode)
            restoration.emulateSavedInstanceStateRestore()
            rule.runOnUiThread { registry.deliver(Uri.fromFile(output)) }
            rule.waitUntil(5_000) { output.length() > 0L }
            assertEquals(listOf(playlist), deserializePlaylists(output.readText()))
        } finally {
            output.delete()
        }
    }

    private class TestActivityResultRegistry : ActivityResultRegistry() {
        var requestCode: Int? = null
        override fun <I : Any?, O : Any?> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            this.requestCode = requestCode
        }

        fun deliver(uri: Uri) {
            dispatchResult(checkNotNull(requestCode), uri)
        }
    }
}

@RunWith(AndroidJUnit4::class)
class PlaylistDocumentTest {
    @Test
    fun unavailableDocumentsDoNotCrashAndShorterExportsReplaceOldData() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File.createTempFile("playlist-document-", ".elv", context.cacheDir)
        try {
            val uri = Uri.fromFile(file)
            val playlists = listOf(Playlist(7L, "Trip", listOf(3L, 3L)))
            file.writeText("stale".repeat(4096))
            org.junit.Assert.assertTrue(writePlaylistFile(context, uri, playlists))
            assertEquals(playlists, readPlaylistFile(context, uri))
            org.junit.Assert.assertFalse(writePlaylistFile(context, Uri.fromFile(context.cacheDir), playlists))
            org.junit.Assert.assertTrue(file.delete())
            org.junit.Assert.assertTrue(readPlaylistFile(context, uri).isEmpty())
        } finally {
            file.delete()
        }
    }
}
