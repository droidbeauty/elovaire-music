package elovaire.music.droidbeauty.app.data.playback

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class PlaybackPlayerFactoryFailureInstrumentedTest {
    @Test fun fallbackCreationFailureRetainsOriginalFailure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val original = IllegalStateException("configured player failed")
            val fallback = IllegalArgumentException("fallback player failed")
            var calls = 0
            val factory = PlaybackPlayerFactory(
                context = context,
                dataSourceFactory = DefaultDataSource.Factory(context),
                extractorsFactory = DefaultExtractorsFactory(),
                playbackAudioAttributes = AudioAttributes.DEFAULT,
                audioProcessorsProvider = { if (++calls == 1) throw original else throw fallback },
                preferredOutputDevice = { null },
            )
            val actual = assertThrows(IllegalArgumentException::class.java) { factory.create(enableSignalProcessing = true) }
            assertSame(fallback, actual)
            assertEquals(listOf(original), actual.suppressed.toList())
            assertEquals(2, calls)
        }
    }
}
