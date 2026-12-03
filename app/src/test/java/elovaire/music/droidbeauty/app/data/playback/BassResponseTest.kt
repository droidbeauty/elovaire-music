package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class BassResponseTest {
    @Test
    fun bassControlEmphasizesLowFrequenciesWithoutLosingFiniteOutput() {
        val gains = mutableMapOf<Int, Double>()
        for (frequency in listOf(30, 60, 120, 250, 1_000, 8_000)) {
            val processor = EqualizerAudioProcessor()
            processor.updateSettings(EqSettings(bass = 0.7f))
            processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
            processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
            val buffer = ByteBuffer.allocateDirect(256 * 8).order(ByteOrder.nativeOrder())
            var position = 0
            var fundamentalRe = 0.0
            var fundamentalIm = 0.0
            var thirdRe = 0.0
            var thirdIm = 0.0
            var peak = 0f
            while (position < 144_000) {
                val count = minOf(256, 144_000 - position)
                buffer.clear()
                repeat(count) { i ->
                    val sample = (0.05 * sin(2 * PI * frequency * (position + i) / 48_000)).toFloat()
                    buffer.putFloat(sample).putFloat(sample)
                }
                buffer.flip()
                processor.queueInput(buffer)
                val output = processor.output.order(ByteOrder.nativeOrder())
                repeat(count) { i ->
                    val left = output.float
                    val right = output.float
                    assertTrue("Non-finite bass output", left.isFinite() && right.isFinite())
                    assertTrue("Stereo bass imbalance", kotlin.math.abs(left - right) < 0.000001f)
                    peak = maxOf(peak, kotlin.math.abs(left))
                    if (position + i >= 96_000) {
                        val angle = 2 * PI * frequency * (position + i) / 48_000
                        fundamentalRe += left * cos(angle)
                        fundamentalIm += left * sin(angle)
                        thirdRe += left * cos(3 * angle)
                        thirdIm += left * sin(3 * angle)
                    }
                }
                position += count
            }
            val gain = 2 * hypot(fundamentalRe, fundamentalIm) / (48_000 * 0.05)
            val third = 2 * hypot(thirdRe, thirdIm) / 48_000
            val phaseDegrees = Math.toDegrees(kotlin.math.atan2(fundamentalRe, fundamentalIm))
            gains[frequency] = gain
            println("bass frequencyHz=$frequency gain=$gain phaseDegrees=$phaseDegrees thirdHarmonic=$third peak=$peak")
            assertTrue("Bass output exceeded full scale at $frequency Hz", peak <= 1f)
            processor.reset()
        }
        assertTrue("Bass control did not emphasize 60 Hz", gains.getValue(60) > gains.getValue(1_000) * 1.2)
    }
}
