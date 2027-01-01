package elovaire.music.droidbeauty.app.ui.motion

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTransitionsTest {
    @Test
    fun tileTravelUsesBothPhysicalAxesAndHasACenteredFallback() {
        val size = IntSize(1000, 2000)
        assertEquals(IntOffset.Zero, tileTravel(size, TransformOrigin.Center))
        assertEquals(IntOffset(-20, 40), tileTravel(size, TransformOrigin(0.25f, 0.75f)))
        assertEquals(IntOffset(20, -40), tileTravel(size, TransformOrigin(0.75f, 0.25f)))
    }

    @Test
    fun pageTravelMirrorsBackAndRtlAndStaysBoundedOnWideWindows() {
        assertEquals(0, pageTravel(0, 48, forward = true, isRtl = false))
        for (width in listOf(320, 1080, 2400)) {
            val forward = pageTravel(width, 48, forward = true, isRtl = false)
            assertTrue(forward in 1..48)
            assertEquals(-forward, pageTravel(width, 48, forward = false, isRtl = false))
            assertEquals(-forward, pageTravel(width, 48, forward = true, isRtl = true))
            assertEquals(forward, pageTravel(width, 48, forward = false, isRtl = true))
        }
    }

    @Test
    fun edgeCardsTravelFromTheirOwnEdgeWithinTheLimit() {
        for (height in listOf(128, 600, 2400)) {
            val bottom = edgeCardTravel(height, 32, top = false)
            assertTrue(bottom in 1..32)
            assertEquals(-bottom, edgeCardTravel(height, 32, top = true))
        }
    }

    @Test
    fun staticTransitions_areReused() {
        val transitions = MotionTransitions(MotionSpecs(MotionRuntime(durationScale = 1f)))

        assertSame(transitions.standardEnter(), transitions.standardEnter())
        assertSame(transitions.detailForwardExit(), transitions.detailForwardExit())
        assertSame(transitions.playerOverlayEnter(), transitions.playerOverlayEnter())
        assertSame(transitions.softContentTransform(), transitions.softContentTransform())
        for (top in listOf(true, false)) {
            assertSame(transitions.edgeCardEnter(top), transitions.edgeCardEnter(top))
            assertSame(transitions.edgeCardExit(top), transitions.edgeCardExit(top))
        }
        assertSame(transitions.popupCardEnter(), transitions.popupCardEnter())
        assertSame(transitions.popupCardExit(), transitions.popupCardExit())
        assertSame(transitions.inlineActionEnter(), transitions.inlineActionEnter())
        assertSame(transitions.inlineActionExit(), transitions.inlineActionExit())
        assertSame(transitions.bottomBarEnter(), transitions.bottomBarEnter())
        assertSame(transitions.bottomBarExit(), transitions.bottomBarExit())
        assertSame(transitions.verticalRevealEnter(), transitions.verticalRevealEnter())
        assertSame(transitions.verticalRevealExit(), transitions.verticalRevealExit())
        assertSame(transitions.contextMenuEnter(), transitions.contextMenuEnter())
        assertSame(transitions.contextMenuExit(), transitions.contextMenuExit())
        assertSame(transitions.titleSwapTransform(), transitions.titleSwapTransform())
        assertSame(transitions.topBarActionSwapTransform(), transitions.topBarActionSwapTransform())
    }

    @Test
    fun settledExitReleasesTheHostAndAllowsAnotherCycle() {
        val gate = MotionExitCallbackGate()
        repeat(2) {
            gate.onVisibilityTargetChanged(true)
            gate.onVisibilityTargetChanged(false)
            assertTrue(gate.consumeFinishedExit())
            assertFalse(gate.hasEntered)
            assertFalse(gate.consumeFinishedExit())
        }
    }

    @Test
    fun exitCallbackGate_requiresAVisibleCycleAndFiresOnce() {
        val gate = MotionExitCallbackGate()

        assertFalse(gate.consumeFinishedExit())
        gate.onVisibilityTargetChanged(true)
        assertFalse(gate.consumeFinishedExit())
        gate.onCurrentStateChanged(true)
        gate.onVisibilityTargetChanged(false)
        assertTrue(gate.consumeFinishedExit())
        assertFalse(gate.consumeFinishedExit())
    }

    @Test
    fun exitCallbackGate_reentryCancelsThePendingExit() {
        val gate = MotionExitCallbackGate()

        gate.onVisibilityTargetChanged(true)
        gate.onCurrentStateChanged(true)
        gate.onVisibilityTargetChanged(false)
        gate.onVisibilityTargetChanged(true)

        assertFalse(gate.consumeFinishedExit())
    }

    @Test
    fun exitCallbackGate_ignoresRepeatedTargetUpdatesFromRecomposition() {
        val gate = MotionExitCallbackGate()

        gate.onVisibilityTargetChanged(true)
        gate.onCurrentStateChanged(true)
        gate.onVisibilityTargetChanged(false)
        gate.onVisibilityTargetChanged(false)

        assertTrue(gate.consumeFinishedExit())
        assertFalse(gate.consumeFinishedExit())
    }

    @Test
    fun exitCallbackGate_rapidReversalOnlyCompletesTheLatestExit() {
        val gate = MotionExitCallbackGate()

        gate.onVisibilityTargetChanged(true)
        gate.onCurrentStateChanged(true)
        gate.onVisibilityTargetChanged(false)
        gate.onVisibilityTargetChanged(true)
        gate.onVisibilityTargetChanged(false)

        assertTrue(gate.consumeFinishedExit())
        assertFalse(gate.consumeFinishedExit())
    }
}
