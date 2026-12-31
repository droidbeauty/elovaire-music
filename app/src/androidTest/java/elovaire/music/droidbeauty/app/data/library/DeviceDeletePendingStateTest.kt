package elovaire.music.droidbeauty.app.data.library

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
