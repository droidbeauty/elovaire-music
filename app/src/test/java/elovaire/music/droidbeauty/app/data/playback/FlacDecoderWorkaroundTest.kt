package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class FlacDecoderWorkaroundTest {
    @Test fun onlyAffectedDeviceAndClearFlacUseWorkaround() {
        assertTrue(needsFlacDecoderWorkaround("SM-S938B", 37, "audio/flac", false, false))
        assertFalse(needsFlacDecoderWorkaround("SM-S938B", 36, "audio/flac", false, false))
        assertFalse(needsFlacDecoderWorkaround("other", 37, "audio/flac", false, false))
        assertFalse(needsFlacDecoderWorkaround("SM-S938B", 37, "audio/mpeg", false, false))
        assertFalse(needsFlacDecoderWorkaround("SM-S938B", 37, "audio/flac", true, false))
        assertFalse(needsFlacDecoderWorkaround("SM-S938B", 37, "audio/flac", false, true))
    }

    @Test fun affectedDecoderIsNeverUsedWhenNoSafeDecoderExists() {
        fun decoder(name: String) = MediaCodecInfo.newInstance(
            name, "audio/flac", "audio/flac", null, false, true, false,
            /* forceDisableAdaptive = */ false,
            /* forceSecure = */ false,
        )
        val broken = decoder("c2.sec.flac.decoder")
        val other = decoder("other.decoder")
        val software = decoder("c2.android.flac.decoder")
        assertTrue(safeFlacDecoders(listOf(broken)).isEmpty())
        assertEquals(listOf(software, other), safeFlacDecoders(listOf(broken, other, software)))
        assertEquals(listOf(other), safeFlacDecoders(listOf(broken, other)))
    }
}
