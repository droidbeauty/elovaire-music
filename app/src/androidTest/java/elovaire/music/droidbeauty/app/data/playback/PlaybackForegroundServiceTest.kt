package elovaire.music.droidbeauty.app.data.playback

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackForegroundServiceTest {
    @Test
    fun failedStartPropagatesCancellationAndFatalErrorsAndAllowsRetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var failure: Throwable = IllegalStateException("expected ordinary failure")
        val failingContext = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent): ComponentName? = throw failure
        }
        val notification = NotificationCompat.Builder(context, "foreground-service-test")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        try {
            ElovaireMediaLibraryService.start(failingContext, 4999, notification)
            val cancelled = CancellationException("cancelled")
            failure = cancelled
            assertSame(cancelled, assertThrows(CancellationException::class.java) {
                ElovaireMediaLibraryService.start(failingContext, 4999, notification)
            })
            val fatal = AssertionError("fatal")
            failure = fatal
            assertSame(fatal, assertThrows(AssertionError::class.java) {
                ElovaireMediaLibraryService.start(failingContext, 4999, notification)
            })
        } finally {
            ElovaireMediaLibraryService.stop(context)
        }
    }

    @Test
    fun failedDemotionPropagatesCancellationAndFatalCleanupErrors() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var dispatchFailure: Throwable = CancellationException("cancelled")
        var cleanupFailure: Throwable? = null
        val failingContext = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent): ComponentName =
                ComponentName(context, ElovaireMediaLibraryService::class.java)

            override fun startService(service: Intent): ComponentName? = throw dispatchFailure

            override fun stopService(service: Intent): Boolean {
                cleanupFailure?.let { throw it }
                return true
            }
        }
        val notification = NotificationCompat.Builder(context, "foreground-service-test")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        try {
            val cancelled = dispatchFailure as CancellationException
            ElovaireMediaLibraryService.start(failingContext, 4999, notification)
            assertSame(cancelled, assertThrows(CancellationException::class.java) {
                ElovaireMediaLibraryService.demote(failingContext)
            })
            val fatal = AssertionError("fatal cleanup")
            dispatchFailure = IllegalStateException("expected ordinary failure")
            cleanupFailure = fatal
            ElovaireMediaLibraryService.start(failingContext, 4999, notification)
            assertSame(fatal, assertThrows(AssertionError::class.java) {
                ElovaireMediaLibraryService.demote(failingContext)
            })
        } finally {
            ElovaireMediaLibraryService.stop(context)
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun rapidDemotionAndRestartKeepsTheNewServiceRequestAlive() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.Allowed, runBlocking { app.integrityCoordinator.ensureEvaluated() })
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val channel = "foreground-service-test"
        notificationManager.createNotificationChannel(NotificationChannel(channel, "Test", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Playback test")
            .build()
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                ElovaireMediaLibraryService.start(context, 4999, notification)
                ElovaireMediaLibraryService.demote(context)
                ElovaireMediaLibraryService.start(context, 4999, notification)
            }
            Thread.sleep(500)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val deadline = android.os.SystemClock.elapsedRealtime() + 5_000L
            var foreground = false
            while (!foreground && android.os.SystemClock.elapsedRealtime() < deadline) {
                foreground = activityManager.getRunningServices(Int.MAX_VALUE).any {
                    it.service.className == ElovaireMediaLibraryService::class.java.name && it.foreground
                }
                if (!foreground) Thread.sleep(50)
            }
            assertTrue("The restarted playback service did not become foreground", foreground)
        } finally {
            ElovaireMediaLibraryService.stop(context)
            notificationManager.deleteNotificationChannel(channel)
        }
    }
}
