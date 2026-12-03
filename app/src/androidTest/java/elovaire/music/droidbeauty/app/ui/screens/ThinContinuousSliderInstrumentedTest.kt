package elovaire.music.droidbeauty.app.ui.screens

import androidx.compose.foundation.layout.width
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThinContinuousSliderInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<PlaylistTestActivity>()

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
