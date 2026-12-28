package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import elovaire.music.droidbeauty.app.ui.screens.playlists.PlaylistTestActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThinContinuousSliderInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

    @Test
    fun trackReachesBothThumbEdgesAndEndTapsSelectExtremes() {
        val value = mutableFloatStateOf(0.5f)
        rule.setContent {
            MaterialTheme(colorScheme = lightColorScheme(onSurface = Color.Black)) {
                ThinContinuousSlider(value.floatValue, { value.floatValue = it }, 0f..1f,
                    modifier = Modifier.width(200.dp).background(Color.White).testTag("slider"))
            }
        }
        val slider = rule.onNodeWithTag("slider")
        val track = slider.captureToImage().toPixelMap()
        val y = track.height / 2
        for (x in listOf(track.width / 50, track.width - 1 - track.width / 50)) {
            assertTrue("Track should extend beneath the full thumb", track[x, y].red < 0.95f)
        }
        slider.performTouchInput { click(Offset(1f, center.y)) }
        rule.runOnIdle { assertEquals(0f, value.floatValue, 0f) }
        slider.performTouchInput { click(Offset(width - 1f, center.y)) }
        rule.runOnIdle { assertEquals(1f, value.floatValue, 0f) }
    }

    @Test
    fun accessibilityAndTouchSnapToTheSameStep() {
        var selected = -1f
        rule.setContent {
            ThinContinuousSlider(0f, { selected = it }, 0f..1f, stepSize = 0.25f,
                modifier = Modifier.width(200.dp).testTag("slider"))
        }
        val slider = rule.onNodeWithTag("slider")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.61f) }
        rule.runOnIdle { assertEquals(0.5f, selected, 0.0001f) }
        slider.performTouchInput { click(Offset(center.x * 1.2f, center.y)) }
        rule.runOnIdle { assertEquals(0.5f, selected, 0.0001f) }
    }

    @Test
    fun centeredControlLeavesSteppingToItsCallback() {
        var selected = -1f
        rule.setContent {
            ThinContinuousSlider(0f, { selected = it }, 0f..1f, centerValue = 0.5f, stepSize = 0.25f,
                modifier = Modifier.width(200.dp).testTag("slider"))
        }
        rule.onNodeWithTag("slider").performSemanticsAction(SemanticsActions.SetProgress) { it(0.61f) }
        rule.runOnIdle { assertEquals(0.61f, selected, 0.0001f) }
    }
}
