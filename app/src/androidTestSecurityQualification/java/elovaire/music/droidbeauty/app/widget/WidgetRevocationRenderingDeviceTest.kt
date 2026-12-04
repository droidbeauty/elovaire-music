package elovaire.music.droidbeauty.app.widget

import android.Manifest
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews
import android.widget.TextView
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetRevocationRenderingDeviceTest {
    @Test fun liveWidgetClearsSyntheticMetadataAndControlsAfterRevocation() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.Allowed, app.integrityCoordinator.ensureEvaluated())
        instrumentation.runOnMainSync { app.container }
        val shown = CountDownLatch(1)
        val cleared = CountDownLatch(1)
        val blocked = AtomicBoolean(false)
        val initialLayout = AtomicInteger()
        val host = object : AppWidgetHost(context, 0x454c50) {
            override fun onCreateView(
                context: Context,
                appWidgetId: Int,
                appWidget: AppWidgetProviderInfo,
            ): AppWidgetHostView = object : AppWidgetHostView(context) {
                override fun updateAppWidget(remoteViews: RemoteViews?) {
                    super.updateAppWidget(remoteViews)
                    if (remoteViews == null) return
                    if (containsText(this, "Synthetic private title")) shown.countDown()
                    if (blocked.get() && remoteViews.layoutId != initialLayout.get() &&
                        !containsText(this, "Synthetic private") && !hasClickListener(this)
                    ) {
                        cleared.countDown()
                    }
                }
            }
        }
        val id = host.allocateAppWidgetId()
        val manager = AppWidgetManager.getInstance(context)
        val store = AtomicWidgetSnapshotStore(context)
        var fixtureInstalled = false
        try {
            instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.BIND_APPWIDGET)
            try {
                assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, CompactWidgetReceiver::class.java)))
            } finally {
                instrumentation.uiAutomation.dropShellPermissionIdentity()
            }
            val info = requireNotNull(manager.getAppWidgetInfo(id))
            initialLayout.set(info.initialLayout)
            lateinit var hostView: AppWidgetHostView
            instrumentation.runOnMainSync {
                host.startListening()
                hostView = host.createView(context, id, info)
            }
            instrumentation.waitForIdleSync()
            store.clear()
            store.writeIfChanged(WidgetPlaybackSnapshot(
                contentRevision = 1, currentSongId = 1, title = "Synthetic private title",
                artist = "Synthetic private artist", album = null, artworkIdentity = null,
                isPlaying = true, transportShowsPause = true, repeatMode = WidgetRepeatMode.Off,
                shuffleEnabled = false, durationMs = 1_000, capturedAtElapsedRealtimeMs = 1,
            ))
            val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(id)
            WidgetRenderUpdates.notifyChanged()
            CompactWidget().update(context, glanceId)
            assertTrue("Synthetic metadata was not rendered", shown.await(20, TimeUnit.SECONDS))
            assertTrue(shell("pm install --user 0 /data/local/tmp/elovaire-security-fixture.apk").contains("Success"))
            fixtureInstalled = true
            assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.evaluate())
            blocked.set(true)
            CompactWidget().update(context, glanceId)
            assertTrue("Blocked widget update was not delivered", cleared.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertFalse(containsText(hostView, "Synthetic private"))
                assertFalse(hasClickListener(hostView))
            }
        } finally {
            if (fixtureInstalled) shell("pm uninstall --user 0 elovaire.music.securityfixture.tool")
            instrumentation.runOnMainSync {
                host.deleteAppWidgetId(id)
                host.stopListening()
                host.deleteHost()
            }
            store.clear()
        }
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }

    private fun containsText(view: View, text: String): Boolean =
        (view is TextView && view.text.toString().contains(text)) ||
            (view is ViewGroup && (0 until view.childCount).any { containsText(view.getChildAt(it), text) })

    private fun hasClickListener(view: View): Boolean = view.hasOnClickListeners() ||
        (view is ViewGroup && (0 until view.childCount).any { hasClickListener(view.getChildAt(it)) })
}
