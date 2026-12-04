package elovaire.music.droidbeauty.app

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingLaunchIntentsDeviceTest {
    @Test fun failedAdmissionRetainsPendingIntentsUntilTheyAreHandledOnce() {
        val pending = PendingLaunchIntents()
        pending.addInitial(Intent("first"))
        pending.addInitial(Intent("duplicate"))
        pending.add(Intent("second"))
        val handled = mutableListOf<String?>()
        pending.drain { false }
        pending.drain { intent -> handled += intent.action; true }
        pending.drain { intent -> handled += intent.action; true }
        assertEquals(listOf("first", "second"), handled)
    }

    @Test fun blockingClearsPendingIntents() {
        val pending = PendingLaunchIntents()
        pending.addInitial(Intent("first"))
        pending.clear()
        val handled = mutableListOf<String?>()
        pending.drain { intent -> handled += intent.action; true }
        assertEquals(emptyList<String>(), handled)
    }
}
