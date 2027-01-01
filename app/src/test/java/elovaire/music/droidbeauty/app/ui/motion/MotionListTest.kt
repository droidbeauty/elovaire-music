package elovaire.music.droidbeauty.app.ui.motion

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionListTest {
    private fun restore(registry: MotionRevealRegistry): MotionRevealRegistry =
        with(MotionRevealRegistry.Saver) {
            val saved = requireNotNull(SaverScope { true }.save(registry))
            requireNotNull(restore(saved))
        }

    @Test
    fun restoredListSkipsOnlyRowsThatAlreadyAppeared() {
        val registry = MotionRevealRegistry()
        registry.markRevealed(7L)
        registry.markRevealed("playlist-row")
        val restored = restore(registry)
        assertTrue(restored.isRevealed(7L))
        assertTrue(restored.isRevealed("playlist-row"))
        assertFalse(restored.isRevealed(8L))
    }

    @Test
    fun revealRegistryStopsRetainingKeysAfterBound() {
        val registry = MotionRevealRegistry()

        repeat(128) { index ->
            registry.markRevealed("song-$index")
        }

        assertTrue(registry.isRevealed("new-song"))
        assertEquals(0, registry.retainedKeyCount)
        assertTrue(restore(registry).isRevealed("new-song"))
        assertFalse(MotionRevealRegistry().isRevealed("new-song"))
    }
}
