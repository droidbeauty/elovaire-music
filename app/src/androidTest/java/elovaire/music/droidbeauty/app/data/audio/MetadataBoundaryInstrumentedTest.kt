package elovaire.music.droidbeauty.app.data.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataBoundaryInstrumentedTest {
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
