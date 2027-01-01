package elovaire.music.droidbeauty.app.data.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFormatPolicyTest {
    @Test
    fun mimeParametersAndOggCodecEvidenceSurviveGenericFileNames() {
        with(AudioFormatPolicy) {
            assertEquals(AudioContainerFormat.Mp3, capabilityForMimeType(" AUDIO/MPEG ; x=1")?.format)
            assertEquals(AudioContainerFormat.OggOpus, resolveContainer("", "audio/ogg", "audio/opus"))
            assertEquals(AudioContainerFormat.OggFlac, resolveContainer("bin", "application/ogg", "audio/flac"))
            assertTrue(isLossless(AudioContainerFormat.MatroskaAudio, "audio/flac"))
            assertFalse(isLossless(AudioContainerFormat.MatroskaAudio, "audio/opus"))
            for (file in listOf("file.mp3", "file.flac")) {
                val wrong = detected(requireNotNull(capabilityForFileName(file)).format, "audio/opus")
                assertEquals(TagWriteSupport.Unsupported, tagWriteSupport(wrong, file))
                assertFalse(canEmbedArtwork(wrong, file))
            }
        }
    }

    @Test
    fun bitrateLabelsKeepLegacyRoundingAtTenthsAndWholeNumbers() {
        for (base in listOf(8_000, 127_000, 320_000, 9_999_000)) {
            for (offset in 0..999) {
                val rate = base + offset
                val value = rate / 1000f
                val whole = kotlin.math.round(value)
                val label = if (kotlin.math.abs(value - whole) < 0.05f) whole.toInt().toString()
                    else String.format(java.util.Locale.ROOT, "%.1f", value)
                assertEquals("$label/44.1kHz", AudioQualityFormatter.format(AudioContainerFormat.Mp3, null, 44100, rate))
            }
        }
    }

    @Test
    fun failedDetectionAndUnknownFilesDoNotClaimPlaybackSupport() {
        val format = detected(AudioContainerFormat.Mp3, "audio/mpeg")
        assertEquals(PlaybackSupport.Unsupported, AudioFormatPolicy.playbackSupport(format.copy(detectionSucceeded = false)))
        assertEquals(null, AudioFormatPolicy.capabilityForFileName("unknown.bin"))
        assertEquals(PlaybackSupport.Supported, AudioFormatPolicy.capabilityForFileName("track.mp3")?.playbackSupport)
    }

    @Test
    fun tagWritingRejectsContainerThatDoesNotMatchFilename() {
        val flac = detected(AudioContainerFormat.Flac, "audio/flac")
        assertEquals(TagWriteSupport.Unsupported, AudioFormatPolicy.tagWriteSupport(flac, "song.mp3"))
        assertEquals(TagWriteSupport.Safe, AudioFormatPolicy.tagWriteSupport(flac, "song.flac"))
        assertTrue(AudioFormatPolicy.canEmbedArtwork(flac, "song.FLAC"))
        assertFalse(AudioFormatPolicy.canEmbedArtwork(flac, "song.mp3"))
        assertFalse(AudioFormatPolicy.canEmbedArtwork(flac, "unknown"))
        assertFalse(AudioFormatPolicy.canEmbedArtwork(flac.copy(hasVideoTrack = true), "song.flac"))
    }

    @Test
    fun resolveContainer_distinguishesOggCodecsForOga() {
        assertEquals(
            AudioContainerFormat.OggOpus,
            AudioFormatPolicy.resolveContainer("oga", null, "audio/opus"),
        )
        assertEquals(
            AudioContainerFormat.OggFlac,
            AudioFormatPolicy.resolveContainer("oga", null, "audio/flac"),
        )
        assertEquals(
            AudioContainerFormat.OggVorbis,
            AudioFormatPolicy.resolveContainer("oga", null, "audio/vorbis"),
        )
    }

    @Test
    fun resolveContainerKeepsSignatureDetectedOggCodecWhenExtensionIsGeneric() {
        assertEquals(
            AudioContainerFormat.OggOpus,
            AudioFormatPolicy.resolveContainer("ogg", "application/ogg", "audio/opus"),
        )
    }

    @Test
    fun resolveContainer_treatsM4bAsMp4Audio() {
        assertEquals(
            AudioContainerFormat.Mp4Audio,
            AudioFormatPolicy.resolveContainer("m4b", "audio/mp4", null),
        )
    }

    @Test
    fun capabilityForExtension_acceptsCommonFlacMimeAlias() {
        val flac = AudioFormatPolicy.capabilityFor(AudioContainerFormat.Flac)

        requireNotNull(flac)
        assertTrue("audio/x-flac" in flac.mimeTypes)
    }

    @Test
    fun playbackMimeType_includesOgaAndM4b() {
        assertEquals("audio/ogg", AudioFormatPolicy.playbackMimeType("chapter.oga"))
        assertEquals("audio/mp4", AudioFormatPolicy.playbackMimeType("book.m4b"))
    }

    @Test
    fun scannerExtensions_allMapToCapabilitiesAndPlaybackMime() {
        AudioFormatPolicy.scannerExtensions.forEach { extension ->
            requireNotNull(AudioFormatPolicy.capabilityForExtension(extension))
            requireNotNull(AudioFormatPolicy.playbackMimeType("song.$extension"))
        }
    }

    @Test
    fun capabilityTableKeepsDerivedSetsConsistent() {
        val derivedScannerExtensions = AudioFormatPolicy.capabilities
            .filter { it.playbackSupport != PlaybackSupport.Unsupported }
            .flatMapTo(linkedSetOf()) { it.extensions }
        val derivedValidationExtensions = AudioFormatPolicy.capabilities
            .filter { it.requiresContainerValidation }
            .flatMapTo(linkedSetOf()) { it.extensions }

        assertEquals(derivedScannerExtensions, AudioFormatPolicy.scannerExtensions)
        assertEquals(derivedValidationExtensions, AudioFormatPolicy.validationRequiredExtensions)
    }

    @Test
    fun playbackMimeTypes_comeFromCapabilityTable() {
        AudioFormatPolicy.capabilities.forEach { capability ->
            capability.extensions.forEach { extension ->
                assertEquals(
                    capability.playbackMimeType,
                    AudioFormatPolicy.playbackMimeType("song.$extension"),
                )
            }
        }
    }

    @Test
    fun playbackSupport_rejectsVideoContainersEvenWithAudioTrack() {
        val detected = DetectedAudioFormat(
            container = AudioContainerFormat.Mp4Audio,
            displayName = "MP4 Audio",
            mimeType = "video/mp4",
            codecMimeType = "audio/mp4a-latm",
            detectionSucceeded = true,
            hasAudioTrack = true,
            hasVideoTrack = true,
            decoderAvailable = true,
            sampleRate = null,
            channelCount = null,
            bitrate = null,
            bitDepth = null,
        )

        assertEquals(PlaybackSupport.Unsupported, AudioFormatPolicy.playbackSupport(detected))
        assertFalse(AudioFormatPolicy.canEmbedArtwork(detected, "clip.mp4"))
    }

    @Test
    fun playbackSupport_rejectsProtectedAudio() {
        val detected = detected(AudioContainerFormat.Mp4Audio, "audio/mp4a-latm").copy(isProtected = true)

        assertEquals(PlaybackSupport.Unsupported, AudioFormatPolicy.playbackSupport(detected))
    }

    @Test
    fun resolveContainer_rejectsUnknownOggCodec() {
        assertEquals(
            AudioContainerFormat.Unknown,
            AudioFormatPolicy.resolveContainer("ogg", null, "audio/speex"),
        )
    }

    @Test
    fun playbackSupport_allowsDeviceDecodedMp4AlacOnly() {
        val supported = DetectedAudioFormat(
            container = AudioContainerFormat.Mp4Audio,
            displayName = "M4A/ALAC",
            mimeType = "audio/mp4",
            codecMimeType = "audio/alac",
            detectionSucceeded = true,
            hasAudioTrack = true,
            hasVideoTrack = false,
            decoderAvailable = true,
            sampleRate = null,
            channelCount = null,
            bitrate = null,
            bitDepth = null,
        )
        val unsupported = supported.copy(decoderAvailable = false)

        assertEquals(PlaybackSupport.Supported, AudioFormatPolicy.playbackSupport(supported))
        assertEquals(PlaybackSupport.Unsupported, AudioFormatPolicy.playbackSupport(unsupported))
    }

    @Test
    fun playbackSupport_acceptsPlatformPcmOutputForFlacContainer() {
        val detected = detected(AudioContainerFormat.Flac, "audio/raw")

        assertEquals(PlaybackSupport.Supported, AudioFormatPolicy.playbackSupport(detected))
        assertTrue(AudioFormatPolicy.isLossless(detected.container, detected.codecMimeType))
    }

    @Test
    fun wavLosslessnessDependsOnTheCodecAndRawCodecMustMatchExactly() {
        assertTrue(AudioFormatPolicy.isLossless(AudioContainerFormat.Wav, "audio/raw"))
        assertFalse(AudioFormatPolicy.isLossless(AudioContainerFormat.Wav, "audio/ima-adpcm"))
        assertEquals(
            PlaybackSupport.Unsupported,
            AudioFormatPolicy.playbackSupport(detected(AudioContainerFormat.Wav, "audio/raw-extra")),
        )
    }

    @Test
    fun validationExtensions_includeRequestedAliasesOnly() {
        assertEquals(
            setOf("m4a", "m4b", "mp4", "ogg", "oga", "opus", "mka", "3gp", "amr"),
            AudioFormatPolicy.validationRequiredExtensions,
        )
        assertFalse("webm" in AudioFormatPolicy.validationRequiredExtensions)
    }

    @Test
    fun registry_hasNoAmbiguousOrIncompleteClaims() {
        val capabilities = AudioFormatPolicy.capabilities
        assertEquals(capabilities.size, capabilities.distinctBy { it.format }.size)
        capabilities.forEach { capability ->
            assertTrue(capability.extensions.isNotEmpty())
            if (capability.playbackSupport != PlaybackSupport.Unsupported) {
                assertTrue(capability.allowedCodecMimeTypes.isNotEmpty())
            }
            if (capability.tagWriteSupport == TagWriteSupport.Safe) {
                assertTrue(capability.format in setOf(AudioContainerFormat.Mp3, AudioContainerFormat.Mp4Audio, AudioContainerFormat.Flac))
            }
        }
        capabilities.flatMap { entry -> entry.extensions.map { it to entry } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
            .forEach { (extension, entries) ->
                assertTrue(extension, entries.all(AudioFormatCapability::requiresContainerValidation))
            }
        capabilities.flatMap { entry -> entry.mimeTypes.map { it to entry } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
            .forEach { (mime, entries) ->
                assertTrue(mime, entries.any(AudioFormatCapability::requiresContainerValidation))
            }
    }

    @Test
    fun mutationCapabilities_doNotClaimUnverifiedOggOrWavWrites() {
        listOf(
            AudioContainerFormat.OggVorbis,
            AudioContainerFormat.OggOpus,
            AudioContainerFormat.OggFlac,
            AudioContainerFormat.Wav,
        ).forEach { format ->
            val capability = requireNotNull(AudioFormatPolicy.capabilityFor(format))
            assertEquals(TagWriteSupport.Partial, capability.tagWriteSupport)
            assertFalse(capability.canEmbedArtwork)
            assertEquals(CapabilityLevel.Unsupported, capability.lyricsWrite.unsynced)
            assertEquals(CapabilityLevel.Unsupported, capability.lyricsWrite.synced)
        }
    }

    @Test
    fun writeSupport_isCodecAwareForMp4Family() {
        val supported = detected(
            container = AudioContainerFormat.Mp4Audio,
            codecMimeType = "audio/alac",
        )
        val unsupported = supported.copy(codecMimeType = "audio/opus")

        assertEquals(TagWriteSupport.Safe, AudioFormatPolicy.tagWriteSupport(supported, "song.m4a"))
        assertEquals(TagWriteSupport.Partial, AudioFormatPolicy.tagWriteSupport(unsupported, "song.m4a"))
        assertTrue(AudioFormatPolicy.canEmbedArtwork(supported, "song.m4a"))
        assertFalse(AudioFormatPolicy.canEmbedArtwork(unsupported, "song.m4a"))
    }

    @Test
    fun surroundMp4PlaybackUsesDeviceDecodersAndKeepsTaggingIndependent() {
        listOf("audio/mp4a-latm", "audio/ac3", "audio/eac3", "audio/eac3-joc").forEach { codec ->
            listOf(6, 7, 8).forEach { channels ->
                val format = detected(AudioContainerFormat.Mp4Audio, codec).copy(channelCount = channels)
                assertEquals(PlaybackSupport.Supported, AudioFormatPolicy.playbackSupport(format))
                assertEquals(PlaybackSupport.Unsupported, AudioFormatPolicy.playbackSupport(format.copy(decoderAvailable = false)))
                assertEquals(TagWriteSupport.Safe, AudioFormatPolicy.tagWriteSupport(format, "surround.m4a"))
                assertEquals(TagWriteSupport.Safe, AudioFormatPolicy.tagWriteSupport(format.copy(decoderAvailable = false), "surround.m4a"))
            }
        }
    }

    @Test
    fun tagWritingRejectsProtectedVideoAndUnverifiedMp4Files() {
        val format = detected(AudioContainerFormat.Mp4Audio, "audio/eac3-joc")
        listOf(
            format.copy(isProtected = true),
            format.copy(hasVideoTrack = true),
            format.copy(hasAudioTrack = false),
            format.copy(detectionSucceeded = false),
        ).forEach { unsafe ->
            assertEquals(TagWriteSupport.Unsupported, AudioFormatPolicy.tagWriteSupport(unsafe, "surround.m4a"))
        }
    }

    @Test
    fun lyricsWriteCapability_rejectsUnsafeContainers() {
        val unsupported = LyricsWriteCapability(CapabilityLevel.Unsupported, CapabilityLevel.Unsupported)
        listOf(
            detected(AudioContainerFormat.OggOpus, "audio/opus") to "song.oga",
            detected(AudioContainerFormat.Amr, "audio/amr") to "voice.amr",
            detected(AudioContainerFormat.MatroskaAudio, "audio/flac") to "song.mka",
        ).forEach { (format, fileName) ->
            assertEquals(unsupported, AudioFormatPolicy.lyricsWriteCapability(format, fileName))
        }
    }

    @Test
    fun decoderAvailability_doesNotAssumeAlacDecoderExists() {
        assertTrue(AudioDecoderAvailability.isImplicitlyAvailable("audio/raw"))
        assertFalse(AudioDecoderAvailability.isImplicitlyAvailable("audio/alac"))
    }

    @Test
    fun mp4WritesOnlyUnsyncedLyricsWhileMp3SupportsBoth() {
        val mp4 = detected(AudioContainerFormat.Mp4Audio, "audio/mp4a-latm")
        val mp3 = detected(AudioContainerFormat.Mp3, "audio/mpeg")
        assertEquals(
            LyricsWriteCapability(CapabilityLevel.Strong, CapabilityLevel.Unsupported),
            AudioFormatPolicy.lyricsWriteCapability(mp4, "song.m4a"),
        )
        assertEquals(
            LyricsWriteCapability(CapabilityLevel.Strong, CapabilityLevel.Strong),
            AudioFormatPolicy.lyricsWriteCapability(mp3, "song.mp3"),
        )
        assertEquals(TagWriteSupport.Safe, AudioFormatPolicy.tagWriteSupport(mp3, "song.mp3"))
        assertTrue(AudioFormatPolicy.canEmbedArtwork(mp3, "song.mp3"))
    }

    @Test
    fun playbackSupport_dependsOnDeviceForMatroskaAndAmr() {
        val audio = detected(AudioContainerFormat.MatroskaAudio, "audio/opus")
        assertEquals(PlaybackSupport.PlatformDependent, AudioFormatPolicy.playbackSupport(audio))
        assertEquals(PlaybackSupport.Unsupported, AudioFormatPolicy.playbackSupport(audio.copy(decoderAvailable = false)))
        assertEquals(PlaybackSupport.PlatformDependent, AudioFormatPolicy.capabilityForFileName("voice.amr")?.playbackSupport)
    }

    private fun detected(
        container: AudioContainerFormat,
        codecMimeType: String,
    ): DetectedAudioFormat {
        return DetectedAudioFormat(
            container = container,
            displayName = AudioFormatPolicy.displayName(container, "tmp", codecMimeType),
            mimeType = null,
            codecMimeType = codecMimeType,
            detectionSucceeded = true,
            hasAudioTrack = true,
            hasVideoTrack = false,
            decoderAvailable = true,
            sampleRate = null,
            channelCount = null,
            bitrate = null,
            bitDepth = null,
        )
    }
}
