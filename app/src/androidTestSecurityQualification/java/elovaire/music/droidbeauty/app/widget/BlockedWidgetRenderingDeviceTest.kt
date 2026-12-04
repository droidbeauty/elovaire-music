package elovaire.music.droidbeauty.app.widget

import android.Manifest
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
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
class BlockedWidgetRenderingDeviceTest {
    @Test fun blockedWidgetDoesNotDisplayCachedMetadataOrControls() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.ensureEvaluated())
        val snapshot = WidgetPlaybackSnapshot(
            contentRevision = 1, currentSongId = 1, title = "Synthetic private title",
            artist = "Synthetic private artist", album = null, artworkIdentity = null,
            isPlaying = true, transportShowsPause = true, repeatMode = WidgetRepeatMode.Off,
            shuffleEnabled = false, durationMs = 1_000, capturedAtElapsedRealtimeMs = 1,
        )
        val store = AtomicWidgetSnapshotStore(context)
        store.writeIfChanged(snapshot)
        val manager = AppWidgetManager.getInstance(context)
        val updated = CountDownLatch(1)
        val armed = AtomicBoolean(false)
        val initialLayout = AtomicInteger()
        val host = object : AppWidgetHost(context, 0x454c4f) {
            override fun onCreateView(
                context: Context,
                appWidgetId: Int,
                appWidget: AppWidgetProviderInfo,
            ): AppWidgetHostView = object : AppWidgetHostView(context) {
                override fun updateAppWidget(remoteViews: RemoteViews?) {
                    super.updateAppWidget(remoteViews)
                    if (armed.get() && remoteViews != null && remoteViews.layoutId != initialLayout.get()) {
                        updated.countDown()
                    }
                }
            }
        }
        val id = host.allocateAppWidgetId()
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
            armed.set(true)
            val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(id)
            CompactWidget().update(context, glanceId)
            assertTrue("Widget update was not delivered", updated.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                fun inspect(view: View) {
                    if (view is TextView) {
                        assertFalse(view.text.toString().contains("Synthetic private"))
                    }
                    assertFalse(view.hasOnClickListeners())
                    if (view is ViewGroup) for (index in 0 until view.childCount) inspect(view.getChildAt(index))
                }
                inspect(hostView)
            }
            val field = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
            assertFalse((field.get(app) as Lazy<*>).isInitialized())
        } finally {
            instrumentation.runOnMainSync {
                host.deleteAppWidgetId(id)
                host.stopListening()
                host.deleteHost()
            }
            store.clear()
        }
    }
}
