package elovaire.music.droidbeauty.app.data.audio

import android.content.ContextWrapper
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataBoundaryInstrumentedTest {
    @Test
    fun oggIdentificationHonorsSegmentBoundariesAndProbeLength() {
        val page = ByteArray(30 + 515).apply {
            "OggS".toByteArray().copyInto(this)
            this[26] = 3
            this[27] = -1
            this[28] = -1
            this[29] = 5
            "OpusHead".toByteArray().copyInto(this, 30)
        }
        assertEquals(AudioContainerSignature.OggOpus, AudioContainerSignatureDetector.detect(page))
        assertNull(AudioContainerSignatureDetector.detect(page, page.size - 1))
        page[29] = -1
        assertNull(AudioContainerSignatureDetector.detect(page))
    }

    @Test
    fun unavailableTemporaryStorageAllowsMetadataFallback() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val source = File.createTempFile("metadata", ".mp3", target.cacheDir)
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext() = this
            override fun getCacheDir() = source
        }
        try {
            instrumentation.context.assets.open("media-metadata/write-fixture.mp3").use { input ->
                source.outputStream().use { input.copyTo(it) }
            }
            val uri = Uri.fromFile(source)
            val reader = EmbeddedTagMetadataReader(target)
            val expected = requireNotNull(reader.read(source.path))
            assertEquals(expected, reader.read(uri, null, source.name))
            assertNull(EmbeddedTagMetadataReader(isolated).read(uri, null, source.name))
        } finally {
            source.delete()
        }
    }

    @Test
    fun metadataUsesVisibleCanonicalTextAndRespectsDescriptionCapacity() {
        val longText = "x".repeat(EmbeddedDescriptionMetadata.MAX_CHARACTERS)
        val result = CanonicalMetadataResolver.resolve(
            embedded = MetadataSourceValues(
                title = "e\u200B\u0301", artist = "\u200D\u2060", album = "\uD800",
                description = longText, trackNumber = "\uFEFF03/11", discNumber = "\u200E2",
            ),
            platform = MetadataSourceValues(artist = "Fallback", album = "Studio"),
        )
        assertEquals("é", result.title)
        assertEquals("Fallback", result.artist)
        assertEquals("Studio", result.album)
        assertEquals(longText, result.description)
        assertEquals(3, result.trackNumber)
        assertEquals(2, result.discNumber)
        assertEquals(result.title, CanonicalMetadataResolver.resolve(MetadataSourceValues(title = result.title)).title)
    }

    @Test
    fun fractionalSampleRatesKeepEveryHertz() {
        for ((rate, label) in listOf(11025 to "11.025", 22050 to "22.05", 44100 to "44.1", 48000 to "48")) {
            assertEquals("16/" + label + "kHz", AudioQualityFormatter.format(AudioContainerFormat.Flac, 16, rate, null))
        }
    }
}
