package elovaire.music.droidbeauty.app.widget

import androidx.glance.GlanceId
import androidx.glance.action.actionParametersOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockedWidgetActionDeviceTest {
    @Test fun blockedWidgetActionsDoNotCreateTheApplicationRuntime() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as ElovaireApp
        assertEquals(IntegrityDecision.DisallowedTool, app.integrityCoordinator.ensureEvaluated())
        val field = ElovaireApp::class.java.getDeclaredField("containerDelegate").apply { isAccessible = true }
        val id = object : GlanceId {}
        for (action in WidgetPlaybackAction.entries) {
            WidgetPlaybackActionCallback().onAction(
                context, id, actionParametersOf(WIDGET_PLAYBACK_ACTION_PARAMETER to action.parameterValue),
            )
        }
        app.onWidgetProvidersChanged()
        assertFalse((field.get(app) as Lazy<*>).isInitialized())
    }
}
