package elovaire.music.droidbeauty.app.core.security

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockedExternalIntentDeviceTest {
    @Test fun blockedExternalLaunchIsDiscardedBeforeRuntimeCreation(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as ElovaireApp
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
            context.startActivity(Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(Uri.parse("content://elovaire.securityfixture/audio/1"), "audio/mpeg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            assertTrue("Activity was not created", created.await(10, TimeUnit.SECONDS))
            assertEquals(IntegrityDecision.DisallowedTool, withTimeout(10_000) {
                app.integrityCoordinator.decision.first { it != IntegrityDecision.Checking }
            })
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertEquals(Intent.ACTION_MAIN, requireNotNull(launched.get()).intent.action)
                val delegate = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
                assertFalse((delegate.get(app) as Lazy<*>).isInitialized())
            }
        } finally {
            instrumentation.runOnMainSync {
                launched.get()?.finish()
                app.unregisterActivityLifecycleCallbacks(callbacks)
            }
        }
    }
}
