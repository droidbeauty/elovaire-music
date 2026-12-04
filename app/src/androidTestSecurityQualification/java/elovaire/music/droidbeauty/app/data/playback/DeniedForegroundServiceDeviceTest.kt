package elovaire.music.droidbeauty.app.data.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeniedForegroundServiceDeviceTest {
    @Test
    fun rejectedRapidStartsDoNotCrashOrGrantAccess() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.UnauthorizedSignature, app.integrityCoordinator.ensureEvaluated())
        val notifications = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = "denied-foreground-test"
        notifications.createNotificationChannel(NotificationChannel(channel, "Test", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(app, channel).setSmallIcon(android.R.drawable.ic_media_play).build()
        try {
            ElovaireMediaLibraryService.start(app, 4999, notification)
            ElovaireMediaLibraryService.demote(app)
            ElovaireMediaLibraryService.start(app, 4999, notification)
            ContextCompat.startForegroundService(
                app, Intent(app, ElovaireMediaLibraryService::class.java).setAction("unrecognized-test-action"),
            )
            // Wait past the platform's foreground-promotion deadline: a violation kills this process asynchronously.
            CountDownLatch(1).await(8, TimeUnit.SECONDS)
            assertEquals(IntegrityDecision.UnauthorizedSignature, app.integrityCoordinator.decision.value)
        } finally {
            ElovaireMediaLibraryService.stop(app)
            notifications.deleteNotificationChannel(channel)
        }
    }
}
