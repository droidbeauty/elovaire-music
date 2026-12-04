package elovaire.music.droidbeauty.app.core.security

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CleanExternalAudioDeviceTest {
    @Test fun coldExternalAudioLaunchPlaysAfterAuthorization() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val app = target.applicationContext as ElovaireApp
        assertFalse("Another app is playing audio", target.getSystemService(AudioManager::class.java).isMusicActive)
        val uri = Uri.parse("content://elovaire.music.droidbeauty.app.securityqualification.test.audiofixture/synthetic-silence.wav")
        val created = CountDownLatch(1)
        val launched = AtomicReference<MainActivity>()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity is MainActivity) { launched.set(activity); created.countDown() }
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        app.registerActivityLifecycleCallbacks(callbacks)
        try {
            instrumentation.context.startActivity(Intent(target, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(uri, "audio/wav")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            assertTrue("Activity was not created", created.await(10, TimeUnit.SECONDS))
            withTimeout(20_000) {
                while (app.existingContainer()?.playbackRuntime?.state?.value?.currentSong?.fileName != "synthetic-silence.wav") {
                    delay(50)
                }
            }
            assertTrue(app.integrityCoordinator.allowsAccess())
            val playing = AtomicBoolean(false)
            withTimeout(15_000) {
                while (!playing.get()) {
                    instrumentation.runOnMainSync { playing.set(app.container.playbackPlayer.isPlaying) }
                    if (!playing.get()) delay(50)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                app.existingContainer()?.playbackPlayer?.pause()
                launched.get()?.finish()
                app.unregisterActivityLifecycleCallbacks(callbacks)
            }
        }
    }
}
