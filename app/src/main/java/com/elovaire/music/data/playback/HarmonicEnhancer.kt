package elovaire.music.droidbeauty.app.data.playback

import kotlin.math.exp
import kotlin.math.min

/** A small, band-limited odd-harmonic contribution mixed into the unmodified signal. */
internal class HarmonicEnhancer {
    private var lowPass = emptyArray<FloatArray>()
    private var highPass = FloatArray(0)
    private var previous = FloatArray(0)
    private var outputDc = FloatArray(0)
    private var lowAlpha = 1f
    private var highAlpha = 1f
    private var dcAlpha = 1f
    private var smoothAlpha = 1f
    private var amount = 0f
    private var target = 0f

    fun configure(rate: Int, channels: Int) {
        val sampleRate = rate.coerceAtLeast(8_000)
        if (lowPass.size == channels) {
            reset()
        } else {
            lowPass = Array(channels) { FloatArray(4) }
            highPass = FloatArray(channels)
            previous = FloatArray(channels)
            outputDc = FloatArray(channels)
        }
        lowAlpha = alpha(min(5_000f, sampleRate / 8f), sampleRate)
        highAlpha = alpha(120f, sampleRate)
        dcAlpha = alpha(25f, sampleRate)
        smoothAlpha = (1.0 - exp(-1.0 / (sampleRate * 0.04))).toFloat()
        amount = 0f
        target = 0f
    }

    fun setAmount(value: Float) {
        target = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    }

    fun isBypassed() = target == 0f && amount == 0f

    fun processFrame(frame: FloatArray, channels: Int) {
        if (isBypassed()) return
        amount += (target - amount) * smoothAlpha
        if (target == 0f && amount < 0.00001f) {
            if (amount != 0f) reset()
            amount = 0f
            return
        }
        if (amount == 0f) return
        for (channel in 0 until min(channels, lowPass.size)) {
            // Android's default 5.1/6.1/7.1 PCM ordering puts the LFE at index 3.
            if (channels >= 6 && channel == 3) continue
            val sample = frame[channel]
            highPass[channel] += highAlpha * (sample - highPass[channel])
            var x = sample - highPass[channel]
            for (i in 0..3) {
                lowPass[channel][i] += lowAlpha * (x - lowPass[channel][i])
                x = lowPass[channel][i]
            }
            x = x.coerceIn(-1f, 1f)
            val p = previous[channel]
            // First-order antiderivative antialiasing of x^3, without division near x == p.
            val cubic = (x * x * x + x * x * p + x * p * p + p * p * p) * 0.25f
            previous[channel] = x
            outputDc[channel] += dcAlpha * (cubic - outputDc[channel])
            frame[channel] = sample + (cubic - outputDc[channel]) * (0.2f * amount)
        }
    }

    fun reset() {
        lowPass.forEach { it.fill(0f) }
        highPass.fill(0f)
        previous.fill(0f)
        outputDc.fill(0f)
    }

    private fun alpha(hz: Float, rate: Int) = (1.0 - exp(-2.0 * Math.PI * hz / rate)).toFloat()
}
