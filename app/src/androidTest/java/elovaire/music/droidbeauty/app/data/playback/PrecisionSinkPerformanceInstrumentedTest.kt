package elovaire.music.droidbeauty.app.data.playback

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PrecisionSinkPerformanceInstrumentedTest {
    @Test fun reportsProcessedPcm24BufferTimingAndAllocation() {
        val target = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
            when (method.name) {
                "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                "handleBuffer" -> {
                    val input = args!![0] as ByteBuffer
                    input.position(input.limit())
                    true
                }
                "toString" -> "timing sink"
                else -> null
            }
        } as AudioSink
        val sink = PrecisionSwitchingAudioSink(target, { true }, { false })
        val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setSampleRate(48_000).setChannelCount(2).setPcmEncoding(C.ENCODING_PCM_24BIT).build()
        sink.configure(AudioSink.AudioSinkConfig.Builder(format).build())
        val frames = 256
        val input = ByteBuffer.allocateDirect(frames * 6).order(ByteOrder.LITTLE_ENDIAN)
        repeat(input.capacity()) { input.put((it * 13).toByte()) }
        fun process() {
            input.position(0)
            assertTrue(sink.handleBuffer(input, 0L, 1))
            assertEquals(input.limit(), input.position())
        }
        repeat(5_000) { process() }
        val durations = LongArray(10_000)
        val allocatedBefore = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
        val gcBefore = Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull()
        repeat(durations.size) { index ->
            val started = SystemClock.elapsedRealtimeNanos()
            process()
            durations[index] = SystemClock.elapsedRealtimeNanos() - started
        }
        val allocatedAfter = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
        val gcAfter = Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull()
        durations.sort()
        Log.i("PrecisionSinkPerformance", "rate=48000 channels=2 encoding=pcm24 frames=$frames iterations=${durations.size} " +
            "p50Ns=${durations[4999]} p95Ns=${durations[9499]} p99Ns=${durations[9899]} maxNs=${durations.last()} " +
            "allocatedBytes=${if (allocatedBefore != null && allocatedAfter != null) allocatedAfter - allocatedBefore else -1} " +
            "gcCount=${if (gcBefore != null && gcAfter != null) gcAfter - gcBefore else -1}")
        sink.reset()
    }
}
