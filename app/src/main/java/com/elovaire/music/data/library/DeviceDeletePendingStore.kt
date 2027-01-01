package elovaire.music.droidbeauty.app.data.library

import android.content.Context
import android.content.SharedPreferences
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.settings.PreferenceStorage
import elovaire.music.droidbeauty.app.data.settings.commitChanges

internal interface DeviceDeletePendingStore {
    fun persist(operationId: String, serializedPlan: String): Boolean
    fun read(): DeviceDeletePlan?
    fun clear(operationId: String): Boolean
}

internal class PreferenceBackedDeviceDeleteStore(context: Context) : DeviceDeletePendingStore {
    private val preferences = allowStrictModeDiskReads {
        PreferenceStorage(context.applicationContext).preferences
    }

    override fun persist(operationId: String, serializedPlan: String): Boolean =
        persistPendingDeleteState(preferences, operationId, serializedPlan)

    override fun read(): DeviceDeletePlan? = synchronized(preferences) {
        if (!preferences.contains(KEY_PENDING_DEVICE_DELETE_PLAN)) return@synchronized null
        val plan = try {
            val id = preferences.getString(KEY_PENDING_DEVICE_DELETE_OPERATION_ID, null).orEmpty()
            val raw = preferences.getString(KEY_PENDING_DEVICE_DELETE_PLAN, null).orEmpty()
            DeviceDeleteCoordinator.decodePendingDelete(raw, id)
        } catch (_: org.json.JSONException) {
            null
        } catch (_: ClassCastException) {
            null
        }
        // Never replay an invalid confirmation or let it block every subsequent delete.
        if (plan == null) preferences.removePendingDelete()
        plan
    }

    override fun clear(operationId: String): Boolean = synchronized(preferences) {
        if (preferences.getString(KEY_PENDING_DEVICE_DELETE_OPERATION_ID, null) != operationId) {
            true
        } else {
            preferences.removePendingDelete()
        }
    }
}

internal fun persistPendingDeleteState(
    preferences: SharedPreferences,
    operationId: String,
    serializedPlan: String,
): Boolean = synchronized(preferences) {
    if (preferences.contains(KEY_PENDING_DEVICE_DELETE_PLAN)) return@synchronized false
    val committed = preferences.edit().commitChanges {
        putString(KEY_PENDING_DEVICE_DELETE_OPERATION_ID, operationId)
        putString(KEY_PENDING_DEVICE_DELETE_PLAN, serializedPlan)
    }
    // SharedPreferences can publish edits in memory before a failed disk write.
    if (!committed) preferences.removePendingDelete()
    committed
}

private fun SharedPreferences.removePendingDelete(): Boolean = edit().commitChanges {
    remove(KEY_PENDING_DEVICE_DELETE_OPERATION_ID)
    remove(KEY_PENDING_DEVICE_DELETE_PLAN)
}

private const val KEY_PENDING_DEVICE_DELETE_OPERATION_ID = "pending_device_delete_operation_id"
private const val KEY_PENDING_DEVICE_DELETE_PLAN = "pending_device_delete_plan"
