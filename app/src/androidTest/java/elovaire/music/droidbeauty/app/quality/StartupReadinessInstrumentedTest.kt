package elovaire.music.droidbeauty.app.quality

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.MainActivity
import elovaire.music.droidbeauty.app.ElovaireApp
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupReadinessInstrumentedTest {
    @Test fun fullyDrawnWaitsForLibraryReadiness() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val application = instrumentation.targetContext.applicationContext as Application
        val reported = CountDownLatch(1)
        val readyAtReport = AtomicReference(false)
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity is MainActivity) {
                    activity.fullyDrawnReporter.addOnReportDrawnListener {
                        val reader = (application as ElovaireApp).existingContainer()?.rootLibraryReader
                        val scan = reader?.scanState?.value
                        val content = reader?.contentState?.value
                        readyAtReport.set(scan != null && (
                            !scan.permissionGranted || !scan.isLoading ||
                                content?.songs?.isNotEmpty() == true || content?.albums?.isNotEmpty() == true ||
                                scan.errorMessage != null
                            ))
                        reported.countDown()
                    }
                }
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        instrumentation.runOnMainSync { application.registerActivityLifecycleCallbacks(callbacks) }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTrue("Fully drawn was not reported", reported.await(10, TimeUnit.SECONDS))
                assertTrue("Fully drawn preceded library readiness", readyAtReport.get())
            }
        } finally {
            instrumentation.runOnMainSync { application.unregisterActivityLifecycleCallbacks(callbacks) }
        }
    }
    @Test fun recreatedActivityStillReportsFullyDrawnWithoutSplash() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.recreate()
            val reported = CountDownLatch(1)
            scenario.onActivity { activity ->
                activity.fullyDrawnReporter.addOnReportDrawnListener { reported.countDown() }
            }
            assertTrue("Recreated activity never reported fully drawn", reported.await(10, TimeUnit.SECONDS))
        }
    }

}
