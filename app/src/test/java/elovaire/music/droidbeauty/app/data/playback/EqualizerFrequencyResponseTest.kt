package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerFrequencyResponseTest {
    @Test
    fun eachBandAttenuatesItsCenterAccordingToTheSelectedGain() {
        val samplesPerBlock = 256
        val targetDb = EqualizerDspModel.normalizedBandToDb(-0.5f)
        val expected = 10.0.pow(targetDb / 20.0)
        for (rate in listOf(44_100, 48_000, 96_000)) {
            EqualizerDspModel.BAND_DEFINITIONS.forEachIndexed { index, band ->
                val processor = EqualizerAudioProcessor()
                processor.updateSettings(EqSettings(bands = List(18) { if (it == index) -0.5f else 0f }))
                processor.configure(AudioProcessor.AudioFormat(rate, 1, C.ENCODING_PCM_FLOAT))
                processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
                val input = ByteBuffer.allocateDirect(samplesPerBlock * 4).order(ByteOrder.nativeOrder())
                var sampleIndex = 0
                var real = 0.0
                var imaginary = 0.0
                var measured = 0
                while (sampleIndex < rate * 3) {
                    val count = minOf(samplesPerBlock, rate * 3 - sampleIndex)
                    input.clear()
                    repeat(count) { offset -> input.putFloat((0.1 * sin(2 * PI * band.frequencyHz * (sampleIndex + offset) / rate)).toFloat()) }
                    input.flip()
                    processor.queueInput(input)
                    val output = processor.output.order(ByteOrder.nativeOrder())
                    repeat(count) { offset ->
                        val value = output.float
                        val position = sampleIndex + offset
                        if (position >= rate * 2) {
                            val angle = 2 * PI * band.frequencyHz * position / rate
                            real += value * cos(angle)
                            imaginary += value * sin(angle)
                            measured++
                        }
                    }
                    sampleIndex += count
                }
                val gain = 2 * hypot(real, imaginary) / (measured * 0.1)
                val phaseDegrees = Math.toDegrees(kotlin.math.atan2(real, imaginary))
                println("eq rate=$rate band=$index frequencyHz=${band.frequencyHz} q=${band.q} expectedGain=$expected measuredGain=$gain phaseDegrees=$phaseDegrees")
                assertTrue("Band $index at ${band.frequencyHz} Hz and $rate Hz: expected $expected, got $gain", kotlin.math.abs(gain - expected) < 0.001)
                processor.reset()
            }
        }
    }
}
