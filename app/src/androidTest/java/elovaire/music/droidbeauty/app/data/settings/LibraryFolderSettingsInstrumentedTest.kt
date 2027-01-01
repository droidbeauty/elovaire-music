package elovaire.music.droidbeauty.app.data.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.data.library.LibraryFolderSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryFolderSettingsInstrumentedTest {
    @Test
    fun customProviderTreeIdsRemainOpaque() {
        val uri = android.net.Uri.parse("content://example.provider/tree/primary%3AMusic")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = elovaire.music.droidbeauty.app.data.library.LibraryFolderSelectionResolver.fromTreeUri(context, uri)
        assertEquals(uri.toString(), folder.path)
    }

    @Test
    fun legacyFolderMigratesAndExplicitEmptySelectionRemainsEmpty(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = context.elovaireSettingsDataStore()
        val original = SettingsSnapshot(store.data.first())
        var legacy: PreferenceStore? = null
        var empty: PreferenceStore? = null
        try {
            store.editSettings { remove("library_folders") }
            legacy = PreferenceStore(context, initialSettings = SettingsSnapshot(mapOf("library_folder_path" to "/music/Albums")))
            assertEquals("/music/Albums", legacy.libraryFolders.value.single().path)
            assertEquals(SettingsDrainResult.Drained, legacy.release().await())
            val saved = SettingsSnapshot(store.data.first()).getString("library_folders", null)
            assertEquals("/music/Albums", PreferenceCollectionCodec.deserializeLibraryFolder(checkNotNull(saved))?.path)
            store.editSettings { putString("library_folders", "") }
            empty = PreferenceStore(context, initialSettings = SettingsSnapshot(mapOf("library_folders" to "")))
            assertTrue(empty.libraryFolders.value.isEmpty())
            val folder = LibraryFolderSelection(null, "/music/Other", "Other", false)
            empty.addLibraryFolder(folder)
            assertEquals(listOf(folder), empty.libraryFolders.value)
            empty.removeLibraryFolder(folder)
            assertTrue(empty.libraryFolders.value.isEmpty())
            empty.setAlbumCollectionSortMode("Artist")
            empty.setSongCollectionGridEnabled(true)
            assertEquals("Artist", empty.albumCollectionSortMode.value)
            assertTrue(empty.songCollectionGridEnabled.value)
            assertEquals(SettingsDrainResult.Drained, empty.release().await())
        } finally {
            legacy?.release()?.await()
            empty?.release()?.await()
            store.editSettings {
                listOf("library_folders", "album_collection_sort_mode").forEach { key ->
                    if (original.contains(key)) original.getString(key, null)?.let { putString(key, it) } else remove(key)
                }
                val gridKey = "song_collection_grid_enabled"
                if (original.contains(gridKey)) putBoolean(gridKey, original.getBoolean(gridKey, false)) else remove(gridKey)
            }
        }
    }
}
