package elovaire.music.droidbeauty.app.data.library

import android.content.SharedPreferences
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import elovaire.music.droidbeauty.app.platform.mediaStoreDeleteRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDeletePendingStateTest {
    @Test
    fun invalidDeleteBatchesCannotPromptForAPartialSelection() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val item = Uri.parse("content://media/external_primary/audio/media/1")
        assertEquals(null, mediaStoreDeleteRequest(context, listOf(item, Uri.parse("file:///other.mp3"))))
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.BAKLAVA) {
            val oversized = List(2_001) { Uri.parse("content://media/external_primary/audio/media/${it + 1}") }
            assertEquals(null, mediaStoreDeleteRequest(context, oversized))
        }
    }

    @Test
    fun failedPersistenceDoesNotLeaveAPhantomConfirmation() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = context.getSharedPreferences("failed-delete-test", 0)
        val failing = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val editor = prefs.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun commit(): Boolean {
                        editor.commit()
                        return false
                    }
                }
            }
        }
        try {
            assertFalse(persistPendingDeleteState(failing, "one", "first"))
            assertTrue(persistPendingDeleteState(prefs, "two", "second"))
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test
    fun damagedPendingStateCannotBlockOrRedirectTheNextDelete() {
        val target = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = target.getSharedPreferences("delete-restore-test", 0)
        val context = object : android.content.ContextWrapper(target) {
            override fun getApplicationContext() = this
            override fun getSharedPreferences(name: String, mode: Int) = prefs
        }
        val store = PreferenceBackedDeviceDeleteStore(context)
        val item = """{"song_id":1,"uri":"content://media/external_primary/audio/media/1"}"""
        val plan = """{"operation_id":"one","targets":[$item],"file_paths":["/music/a.mp3"]}"""
        try {
            assertTrue(store.persist("one", "{"))
            assertEquals(null, store.read())
            assertTrue(store.persist("two", plan))
            assertEquals(null, store.read())
            assertTrue(store.persist("one", plan.replace(item, "$item,$item")))
            assertEquals(null, store.read())
            assertTrue(store.persist("one", plan))
            assertEquals(setOf("/music"), store.read()?.parentDirectories)
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test
    fun pendingOperationIsNotOverwritten() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val preferences = context.getSharedPreferences("device-delete-pending-test", 0)
        preferences.edit().clear().commit()
        try {
            assertTrue(persistPendingDeleteState(preferences, "first", "first-plan"))
            assertFalse(persistPendingDeleteState(preferences, "second", "second-plan"))
            assertEquals("first", preferences.getString("pending_device_delete_operation_id", null))
            assertEquals("first-plan", preferences.getString("pending_device_delete_plan", null))
        } finally {
            preferences.edit().clear().commit()
        }
    }
}
