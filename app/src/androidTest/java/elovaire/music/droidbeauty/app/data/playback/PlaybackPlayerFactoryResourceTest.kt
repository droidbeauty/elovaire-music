package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackPlayerFactoryResourceTest {
    @Test
    fun playerCreationReleasesPlaybackThreadAfterFatalDeviceFailure() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val existingThreads = Thread.getAllStackTraces().keys.toSet()
        val playbackThread = AtomicReference<Thread?>()
        val fatal = AssertionError("fatal output device failure")
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val factory = PlaybackPlayerFactory(
                    context = context,
                    dataSourceFactory = DefaultDataSource.Factory(context),
                    extractorsFactory = DefaultExtractorsFactory(),
                    playbackAudioAttributes = AudioAttributes.DEFAULT,
                    audioProcessorsProvider = { emptyArray() },
                    preferredOutputDevice = {
                        playbackThread.set(Thread.getAllStackTraces().keys.firstOrNull {
                            it !in existingThreads && it.name == "ExoPlayer:Playback"
                        })
                        throw fatal
                    },
                )
                var actual: AssertionError? = null
                try {
                    factory.create(enableSignalProcessing = true)
                } catch (failure: AssertionError) {
                    actual = failure
                }
                assertSame(fatal, actual)
            }
            val thread = checkNotNull(playbackThread.get())
            thread.join(5_000)
            assertFalse("Playback thread remained alive after failed creation", thread.isAlive)
        } finally {
            (playbackThread.get() as? android.os.HandlerThread)?.quit()
        }
    }

}
