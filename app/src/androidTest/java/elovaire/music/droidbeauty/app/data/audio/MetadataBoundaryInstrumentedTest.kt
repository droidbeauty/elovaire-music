package elovaire.music.droidbeauty.app.data.audio

import elovaire.music.droidbeauty.app.data.library.MediaFailureCategory
import elovaire.music.droidbeauty.app.data.library.MediaFailureDomain
import elovaire.music.droidbeauty.app.data.library.MediaFailureKey
import elovaire.music.droidbeauty.app.data.library.MediaFailureRegistry
import android.content.ContextWrapper
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataBoundaryInstrumentedTest {
    @Test
    fun compressedAudioMatchesDeviceCapabilitiesAndKeepsCurrentProviderHints() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val detector = AudioFormatDetector(target)
        val codecs = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
        for (extension in listOf("mp3", "m4a", "flac", "ogg")) {
            val file = File.createTempFile("probe", ".$extension", target.cacheDir)
            try {
                instrumentation.context.assets.open("media-metadata/write-fixture.$extension").use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
                val extractor = android.media.MediaExtractor()
                val track = try {
                    extractor.setDataSource(file.path)
                    extractor.getTrackFormat(0)
                } finally {
                    extractor.release()
                }
                val uri = Uri.fromFile(file)
                val result = detector.detect(uri, file.name, null, "1")
                assertEquals(extension, codecs.findDecoderForFormat(track) != null, result.decoderAvailable)
                val mime = track.getString(android.media.MediaFormat.KEY_MIME)
                assertEquals(mime, detector.detect(uri, file.name, mime, "1").mimeType)
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun aRenamedSourceDoesNotReturnTheOldProviderHintsDuringBackoff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val detector = AudioFormatDetector(context)
        val missing = Uri.fromFile(File(context.cacheDir, "absent-probe"))
        val old = detector.detect(missing, "track.mp3", "audio/mpeg", "1")
        detector.detect(missing, "track.mp3", "audio/mpeg", "1") // Second failure starts backoff.
        val renamed = detector.detect(missing, "track.flac", "audio/flac", "1")
        assertEquals(AudioContainerFormat.Mp3, old.container)
        assertEquals(AudioContainerFormat.Flac, renamed.container)
        assertEquals("audio/flac", renamed.mimeType)
    }

    @Test
    fun suppressedProbesDoNotReopenProviderFiles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("suppressed", ".bin", context.cacheDir)
        try {
            file.writeText("RIFF1234WAVE")
            val registry = MediaFailureRegistry(nowMs = { 0L })
            val key = MediaFailureKey("id", "rev", MediaFailureDomain.FormatProbe)
            repeat(2) { registry.recordFailure(key, MediaFailureCategory.TransientIo) }
            assertEquals(true, registry.shouldSuppress(key))
            val result = AudioFormatDetector(context, registry).detect(Uri.fromFile(file), "track.mp3", null, "rev", "id")
            assertEquals(DetectionEvidence.ExtensionFallback, result.evidence)
        } finally {
            file.delete()
        }
    }

    @Test
    fun signatureReadsStopAfterFixedHeadersButFollowId3Tags() {
        val wav = "RIFF1234WAVE".toByteArray() + ByteArray(1000)
        val input = wav.inputStream()
        assertEquals(AudioContainerSignature.Wav, AudioContainerSignatureDetector.read(input))
        assertEquals(wav.size - 42, input.available())
        val tagged = byteArrayOf(73, 68, 51, 4, 0, 0, 0, 0, 0, 64) + ByteArray(64) + wav
        assertEquals(AudioContainerSignature.Wav, AudioContainerSignatureDetector.read(tagged.inputStream()))
    }

    @Test
    fun tagCopyStopsOnTheFirstUnexpectedByte() {
        val file = File.createTempFile("tag", ".tmp", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            val input = ByteArray(100000).inputStream()
            assertEquals(false, input.copyTagSource(file, 12))
            assertEquals(99987, input.available())
            assertEquals(true, ByteArray(12).inputStream().copyTagSource(file, 12))
            assertEquals(12L, file.length())
        } finally {
            file.delete()
        }
    }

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
        assertEquals(AudioContainerSignature.OggOpus, AudioContainerSignatureDetector.read(page.inputStream()))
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
