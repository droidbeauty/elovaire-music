package elovaire.music.droidbeauty.app.data.playback

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCrossfadeEnvelopeTest {
    @Test
    fun invalidParametersCannotCrashOrAllocateUnboundedChannelBuffers() {
        assertEquals(-80f, CrossfadeSilencePolicy.sanitizeLevelDb(Float.NaN), 0f)
        assertTrue(!PcmEnvelopeAccumulator.supportsFormat(48000, Int.MAX_VALUE, C.ENCODING_PCM_16BIT))
        assertTrue(!PcmEnvelopeAccumulator.supportsFormat(0, 2, C.ENCODING_PCM_16BIT))
    }

    @Test
    fun discardedPrerollDoesNotAnchorTheNextWindowOrOverflow() {
        val accumulator = PcmEnvelopeAccumulator(48000, 1, C.ENCODING_PCM_16BIT, 100000L, 500000L)
        val buffer = ByteBuffer.allocate(1920)
        accumulator.append(buffer, Long.MIN_VALUE)
        accumulator.append(buffer, 0)
        accumulator.append(buffer, 140000)
        assertEquals(960L, accumulator.decodedFrameCount)
        assertEquals(140L, accumulator.finish().single().startMs)
    }

    @Test
    fun aDecoderGapCannotMasqueradeAsMeasuredSilence() {
        val accumulator = PcmEnvelopeAccumulator(48000, 1, C.ENCODING_PCM_FLOAT, 0, 1000000)
        val input = ByteBuffer.allocate(1920)
        accumulator.append(input, 0)
        val failure = org.junit.Assert.assertThrows(RuntimeException::class.java) {
            accumulator.append(input, 500000)
        }
        assertEquals("incomplete_pcm_coverage", failure.message)
    }


    @Test
    fun stereoEnvelopeClipsTheLastWindowAtAFractionalFrameAcrossBuffers() {
        val accumulator = PcmEnvelopeAccumulator(48_000, 2, C.ENCODING_PCM_16BIT, 0, 20_001)
        val input = ByteBuffer.allocateDirect(600 * 4).order(ByteOrder.nativeOrder())
        repeat(600) { input.putShort(-16384).putShort(8192) }
        input.flip()
        accumulator.append(input, 0)
        accumulator.append(input, 12_500)
        assertEquals(0, input.position())
        assertEquals(961L, accumulator.decodedFrameCount)
        assertEquals(listOf(0.5f, 0.5f), accumulator.finish().map { it.maxChannelRms })
    }

    @Test
    fun cueDecisions_stopAtTheRelevantAudibleEdge() {
        var reads = 0
        val windows = object : AbstractList<CrossfadeLevelWindow>() {
            override val size = 3_000
            override fun get(index: Int): CrossfadeLevelWindow {
                reads++
                return CrossfadeLevelWindow(index * 20L, (index + 1) * 20L, 0.2f)
            }
        }
        assertEquals(CrossfadeCueDecision(0L, 0L, CrossfadeCueEvidence.Audible),
            CrossfadeCueAlgorithm.leadingCueDecision(windows, analyzedEndMs = 60_000L))
        assertEquals(1, reads)
        reads = 0
        assertEquals(CrossfadeCueDecision(60_000L, 0L, CrossfadeCueEvidence.Audible),
            CrossfadeCueAlgorithm.trailingCueDecision(windows, 60_000L))
        assertEquals(1, reads)
    }

    @Test
    fun cueDecisions_preserveInvalidSilentAndUnorderedWindowSemantics() {
        val random = kotlin.random.Random(43)
        repeat(200) {
            val windows = List(random.nextInt(80)) {
                val start = random.nextLong(-100L, 2_000L)
                CrossfadeLevelWindow(start, start + random.nextLong(-20L, 100L),
                    listOf(0f, 0.2f, -1f, Float.NaN, Float.POSITIVE_INFINITY)[random.nextInt(5)])
            }
            val usable = windows.filter { it.endMs > it.startMs && it.maxChannelRms.isFinite() && it.maxChannelRms >= 0f }
            for (floor in listOf(0f, 0.1f, Float.NaN)) {
                val audible = usable.filter { it.maxChannelRms >= floor }
                val leading = audible.firstOrNull()
                val trailing = audible.lastOrNull()
                val expectedLeading = when {
                    usable.isEmpty() -> CrossfadeCueDecision(100L, 0L, CrossfadeCueEvidence.NoUsableWindows)
                    leading == null -> CrossfadeCueDecision(2_000L, 1_900L, CrossfadeCueEvidence.AllSilent)
                    leading.startMs - 100L >= 100L -> CrossfadeCueDecision(leading.startMs, leading.startMs - 100L, CrossfadeCueEvidence.Audible)
                    else -> CrossfadeCueDecision(100L, 0L, CrossfadeCueEvidence.Audible)
                }
                val expectedTrailing = when {
                    usable.isEmpty() -> CrossfadeCueDecision(2_000L, 0L, CrossfadeCueEvidence.NoUsableWindows)
                    trailing == null -> CrossfadeCueDecision(100L, 1_900L, CrossfadeCueEvidence.AllSilent)
                    2_000L - trailing.endMs >= 100L -> CrossfadeCueDecision(trailing.endMs.coerceIn(0L, 2_000L), 2_000L - trailing.endMs, CrossfadeCueEvidence.Audible)
                    else -> CrossfadeCueDecision(2_000L, 0L, CrossfadeCueEvidence.Audible)
                }
                for (input in listOf(windows, java.util.LinkedList(windows))) {
                    assertEquals(expectedLeading, CrossfadeCueAlgorithm.leadingCueDecision(input, 100L, 2_000L, floor))
                    assertEquals(expectedTrailing, CrossfadeCueAlgorithm.trailingCueDecision(input, 2_000L, 100L, 2_000L, floor))
                }
            }
        }
    }

    @Test
    fun durationPolicy_hasBoundedThreeSecondDefault() {
        assertEquals(1_000L, CrossfadeDurationPolicy.sanitize(0L))
        assertEquals(3_000L, CrossfadeDurationPolicy.DEFAULT_DURATION_MS)
        assertEquals(12_000L, CrossfadeDurationPolicy.sanitize(Long.MAX_VALUE))
    }

    @Test
    fun analysisDelay_avoidsDecodingLongTracksAtPlaybackStart() {
        assertEquals(500L, crossfadeAnalysisDelayMs(20_000L, 0L))
        assertEquals(3_540_000L, crossfadeAnalysisDelayMs(3_600_000L, 0L))
        assertEquals(0L, crossfadeAnalysisDelayMs(3_600_000L, 3_550_000L))
    }

    @Test
    fun settingsPolicies_snapToRequestedRanges() {
        assertEquals(2_000L, CrossfadeDurationPolicy.sanitizeSettingsDuration(0L))
        assertEquals(3_500L, CrossfadeDurationPolicy.sanitizeSettingsDuration(3_499L))
        assertEquals(5_000L, CrossfadeDurationPolicy.sanitizeSettingsDuration(Long.MAX_VALUE))
        assertEquals(-80f, CrossfadeSilencePolicy.BASE_LEVEL_DB)
        assertEquals(-100f, CrossfadeSilencePolicy.sanitizeLevelDb(-120f))
        assertEquals(-85f, CrossfadeSilencePolicy.sanitizeLevelDb(-86f))
        assertEquals(-60f, CrossfadeSilencePolicy.sanitizeLevelDb(-59f))
        assertEquals(-60f, CrossfadeSilencePolicy.sanitizeLevelDb(0f))
    }

    @Test
    fun silencePolicy_convertsDbfsToLinearAmplitude() {
        assertEquals(0.0001f, CrossfadeSilencePolicy.amplitudeThresholdForDb(-80f), 0.000001f)
        assertEquals(0.00001f, CrossfadeSilencePolicy.amplitudeThresholdForDb(-100f), 0.000001f)
    }

    @Test
    fun trailingCue_thresholdChangesClassificationOfQuietTail() {
        val minus85Dbfs = 10f.pow(-85f / 20f)
        val quietTail = listOf(CrossfadeLevelWindow(0L, 100L, minus85Dbfs))

        val atMinus80 = CrossfadeCueAlgorithm.trailingCueDecision(
            windows = quietTail,
            durationMs = 100L,
            analyzedStartMs = 0L,
            analyzedEndMs = 100L,
            silenceFloor = CrossfadeSilencePolicy.amplitudeThresholdForDb(-80f),
        )
        val atMinus90 = CrossfadeCueAlgorithm.trailingCueDecision(
            windows = quietTail,
            durationMs = 100L,
            analyzedStartMs = 0L,
            analyzedEndMs = 100L,
            silenceFloor = CrossfadeSilencePolicy.amplitudeThresholdForDb(-90f),
        )

        assertEquals(CrossfadeCueEvidence.AllSilent, atMinus80.evidence)
        assertEquals(CrossfadeCueEvidence.Audible, atMinus90.evidence)
        assertEquals(0L, atMinus80.cueMs)
        assertEquals(100L, atMinus90.cueMs)
    }

    @Test
    fun equalPowerEnvelope_startsAndEndsAtExpectedGains() {
        val envelope = CrossfadeEnvelope()
        envelope.update(0f)
        assertEquals(1f, envelope.outgoing, 0f)
        assertEquals(0f, envelope.incoming, 0f)
        envelope.update(1f)
        assertEquals(0f, envelope.outgoing, 0f)
        assertEquals(1f, envelope.incoming, 0f)
    }

    @Test
    fun equalPowerEnvelope_preservesPowerAndDirectionAcrossFrames() {
        val envelope = CrossfadeEnvelope()
        for (frame in 0..500) {
            val previousOutgoing = envelope.outgoing
            val previousIncoming = envelope.incoming
            envelope.update(frame / 500f)
            val outgoing = envelope.outgoing
            val incoming = envelope.incoming
            assertTrue(outgoing in 0f..previousOutgoing)
            assertTrue(incoming in previousIncoming..1f)
            assertTrue(abs(outgoing * outgoing + incoming * incoming - 1f) < 0.0001f)
        }
    }

    @Test
    fun trailingCue_trimsOnlyTrueTrailingSilence() {
        val windows = listOf(
            CrossfadeLevelWindow(0L, 100L, 0.2f),
            CrossfadeLevelWindow(100L, 200L, 0f),
            CrossfadeLevelWindow(200L, 300L, 0.4f),
            CrossfadeLevelWindow(300L, 400L, 0f),
        )

        assertEquals(CrossfadeCueDecision(300L, 100L, CrossfadeCueEvidence.Audible), CrossfadeCueAlgorithm.trailingCueDecision(windows, 400L))
    }

    @Test
    fun trailingCue_keepsFixedTimingWhenSilenceIsShortAndClassifiesAllSilentRegion() {
        val shortSilence = listOf(CrossfadeLevelWindow(0L, 20L, 0.2f), CrossfadeLevelWindow(20L, 80L, 0f))
        val emptyAudio = listOf(CrossfadeLevelWindow(0L, 80L, 0f))

        assertEquals(CrossfadeCueDecision(80L, 0L, CrossfadeCueEvidence.Audible), CrossfadeCueAlgorithm.trailingCueDecision(shortSilence, 80L))
        assertEquals(
            CrossfadeCueDecision(0L, 80L, CrossfadeCueEvidence.AllSilent),
            CrossfadeCueAlgorithm.trailingCueDecision(emptyAudio, 80L),
        )
        assertEquals(
            CrossfadeCueEvidence.NoUsableWindows,
            CrossfadeCueAlgorithm.trailingCueDecision(emptyList(), 80L).evidence,
        )
    }

    @Test
    fun leadingCue_trimsOnlySufficientLeadingSilence() {
        val windows = listOf(
            CrossfadeLevelWindow(0L, 120L, 0f),
            CrossfadeLevelWindow(120L, 140L, 0.2f),
        )

        assertEquals(CrossfadeCueDecision(120L, 120L, CrossfadeCueEvidence.Audible), CrossfadeCueAlgorithm.leadingCueDecision(windows, analyzedEndMs = 140L))
        assertEquals(
            CrossfadeCueDecision(0L, 0L, CrossfadeCueEvidence.Audible),
            CrossfadeCueAlgorithm.leadingCueDecision(
                windows = listOf(CrossfadeLevelWindow(0L, 80L, 0f), CrossfadeLevelWindow(80L, 100L, 0.2f)),
                analyzedEndMs = 100L,
            ),
        )
    }

    @Test
    fun leadingCue_classifiesAllSilentAnalyzedBlock() {
        val decision = CrossfadeCueAlgorithm.leadingCueDecision(
            windows = listOf(CrossfadeLevelWindow(0L, 5_000L, 0f)),
            analyzedStartMs = 0L,
            analyzedEndMs = 5_000L,
        )

        assertEquals(CrossfadeCueEvidence.AllSilent, decision.evidence)
        assertEquals(5_000L, decision.cueMs)
    }

    @Test
    fun transitionPlan_usesTwoPointFiveSecondsAndIncomingCue() {
        val plan = CrossfadeTransitionPlan.from(
            cue = CrossfadeCue(
                outgoingMixOutMs = 20_000L,
                incomingMixInMs = 120L,
                outgoingTrailingSilenceMs = 5_000L,
                incomingLeadingSilenceMs = 120L,
                outgoingAnalysisSucceeded = true,
                incomingAnalysisSucceeded = true,
            ),
            outgoingDurationMs = 25_000L,
        )

        assertEquals(20_000L, plan.outgoingMixOutMs)
        assertEquals(17_000L, plan.fadeStartMs)
        assertEquals(3_000L, plan.fadeDurationMs)
        assertEquals(120L, plan.incomingMixInMs)
    }

    @Test
    fun transitionPlan_shortIncomingTrackShortensOverlapToAvoidRunningPastIt() {
        val plan = CrossfadeTransitionPlan.from(
            cue = CrossfadeCue.fallback(outgoingDurationMs = 20_000L).copy(incomingMixInMs = 500L),
            outgoingDurationMs = 20_000L,
            incomingDurationMs = 2_000L,
        )

        assertEquals(1_500L, plan.fadeDurationMs)
        assertEquals(18_500L, plan.fadeStartMs)
    }

    @Test
    fun transitionPlan_usesConfiguredFadeDuration() {
        val plan = CrossfadeTransitionPlan.from(
            cue = CrossfadeCue.fallback(outgoingDurationMs = 20_000L),
            outgoingDurationMs = 20_000L,
            fadeDurationMs = 4_500L,
        )

        assertEquals(4_500L, plan.fadeDurationMs)
        assertEquals(15_500L, plan.fadeStartMs)
    }

    @Test
    fun transitionPlan_usesAnalyzedIncomingDurationWhenCatalogDurationIsStale() {
        val plan = CrossfadeTransitionPlan.from(
            cue = CrossfadeCue.fallback(outgoingDurationMs = 20_000L).copy(
                incomingMixInMs = 1_000L,
                incomingDurationMs = 20_000L,
            ),
            outgoingDurationMs = 20_000L,
            incomingDurationMs = 3_000L,
        )

        assertEquals(3_000L, plan.fadeDurationMs)
        assertEquals(1_000L, plan.incomingMixInMs)
    }

    @Test
    fun transitionPlan_startsFromBeginningWhenSilenceCueIsAtEndOfIncomingTrack() {
        val plan = CrossfadeTransitionPlan.from(
            cue = CrossfadeCue.fallback(outgoingDurationMs = 20_000L).copy(
                incomingMixInMs = 20_000L,
                incomingDurationMs = 20_000L,
            ),
            outgoingDurationMs = 20_000L,
            incomingDurationMs = 0L,
        )

        assertEquals(0L, plan.incomingMixInMs)
        assertEquals(3_000L, plan.fadeDurationMs)
    }

    @Test
    fun transitionPlan_durationChangesStartWithoutChangingCue() {
        val cue = CrossfadeCue.fallback(outgoingDurationMs = 25_000L).copy(
            outgoingMixOutMs = 20_000L,
        )

        listOf(2_000L to 18_000L, 2_500L to 17_500L, 5_000L to 15_000L).forEach { (duration, start) ->
            val plan = CrossfadeTransitionPlan.from(
                cue = cue,
                outgoingDurationMs = 25_000L,
                fadeDurationMs = duration,
            )

            assertEquals(20_000L, plan.outgoingMixOutMs)
            assertEquals(duration, plan.fadeDurationMs)
            assertEquals(start, plan.fadeStartMs)
        }
    }

    @Test
    fun pcmEnvelopeAccumulator_supportsMedia3PcmEncodings() {
        val samples = listOf(
            C.ENCODING_PCM_8BIT to { buffer: ByteBuffer -> buffer.put(192.toByte()) },
            C.ENCODING_PCM_16BIT to { buffer: ByteBuffer -> buffer.putShort(16_384) },
            C.ENCODING_PCM_24BIT to { buffer: ByteBuffer ->
                buffer.put(0x00).put(0x00).put(0x40)
            },
            C.ENCODING_PCM_32BIT to { buffer: ByteBuffer -> buffer.putInt(1_073_741_824) },
            C.ENCODING_PCM_FLOAT to { buffer: ByteBuffer -> buffer.putFloat(0.5f) },
        )

        samples.forEach { (encoding, writeSample) ->
            val accumulator = PcmEnvelopeAccumulator(
                sampleRate = 1_000,
                channelCount = 1,
                encoding = encoding,
                regionStartUs = 0L,
                regionEndUs = 20_000L,
            )
            val bytesPerSample = when (encoding) {
                C.ENCODING_PCM_8BIT -> 1
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_24BIT -> 3
                else -> 4
            }
            val buffer = ByteBuffer.allocate(bytesPerSample * 20).order(ByteOrder.nativeOrder())
            repeat(20) { index -> assertEquals((index + 1) * bytesPerSample, writeSample(buffer).position()) }
            buffer.flip()

            accumulator.append(buffer, 0L)

            assertEquals(0.5f, accumulator.finish().single().maxChannelRms, 0.001f)
        }
    }

    @Test
    fun pcmEnvelopeAccumulator_usesLoudestChannelAndRms() {
        listOf(0 to 16_384, 16_384 to 0).forEach { (left, right) ->
            val accumulator = PcmEnvelopeAccumulator(
                sampleRate = 1_000,
                channelCount = 2,
                encoding = C.ENCODING_PCM_16BIT,
                regionStartUs = 0L,
                regionEndUs = 20_000L,
            )
            val buffer = ByteBuffer.allocate(20 * 2 * 2).order(ByteOrder.nativeOrder())
            repeat(20) {
                buffer.putShort(left.toShort())
                buffer.putShort(right.toShort())
            }
            buffer.flip()

            accumulator.append(buffer, 0L)

            assertEquals(0.5f, accumulator.finish().single().maxChannelRms, 0.001f)
        }
    }

    @Test
    fun pcmEnvelopeAccumulator_skipsFramesBeforeTheRequestedRegion() {
        val buffer = ByteBuffer.allocate(2 + 30 * 2 * 2).order(ByteOrder.nativeOrder())
        buffer.putShort(123)
        repeat(30) { frame ->
            val sample: Short = if (frame < 10) 32_000 else 16_384
            buffer.putShort(sample).putShort(sample)
        }
        buffer.flip()
        buffer.position(2)
        val accumulator = PcmEnvelopeAccumulator(
            sampleRate = 1_000, channelCount = 2, encoding = C.ENCODING_PCM_16BIT,
            regionStartUs = 10_000L, regionEndUs = 30_000L,
        )

        accumulator.append(buffer.asReadOnlyBuffer(), 0L)

        assertEquals(2, buffer.position())
        assertEquals(20L, accumulator.decodedFrameCount)
        val window = accumulator.finish().single()
        assertEquals(10L, window.startMs)
        assertEquals(30L, window.endMs)
        assertEquals(0.5f, window.maxChannelRms, 0.001f)
    }

    @Test
    fun trailingCue_usesMinusEightyDbfsRmsFloor() {
        val belowFloor = CrossfadeLevelWindow(0L, 20L, 3f / 32_768f)
        val aboveFloor = CrossfadeLevelWindow(20L, 40L, 4f / 32_768f)

        assertEquals(
            CrossfadeCueDecision(0L, 20L, CrossfadeCueEvidence.AllSilent),
            CrossfadeCueAlgorithm.trailingCueDecision(
                windows = listOf(belowFloor),
                durationMs = 20L,
            ),
        )
        assertEquals(CrossfadeCueDecision(40L, 0L, CrossfadeCueEvidence.Audible), CrossfadeCueAlgorithm.trailingCueDecision(listOf(belowFloor, aboveFloor), 40L))
    }

    @Test
    fun pcmEnvelopeAccumulator_preservesTimingAt44100Hz() {
        val frameCount = 44_100 * 20
        val buffer = ByteBuffer.allocate(frameCount * 2).order(ByteOrder.nativeOrder())
        repeat(frameCount) { buffer.putShort(0) }
        buffer.flip()

        val accumulator = PcmEnvelopeAccumulator(
            sampleRate = 44_100,
            channelCount = 1,
            encoding = C.ENCODING_PCM_16BIT,
            regionStartUs = 0L,
            regionEndUs = 20_000_000L,
        )
        accumulator.append(buffer, 0L)

        assertEquals(frameCount.toLong(), accumulator.decodedFrameCount)
        assertEquals(20_000L, accumulator.finish().last().endMs)
    }

    @Test
    fun pcmEnvelopeAccumulator_respectsFrameBoundariesAtDifferentRates() {
        val random = java.util.Random(3917L)
        repeat(1_000) {
            val sampleRate = listOf(1_000, 44_100, 48_000, 96_000, 192_000)[random.nextInt(5)]
            val startUs = random.nextInt(5_000).toLong()
            val endUs = startUs + 1L + random.nextInt(5_000)
            val presentationUs = random.nextInt((startUs + 1).toInt()).toLong()
            val frames = random.nextInt(500)
            val skipped = ((startUs - presentationUs) * sampleRate / 1_000_000L)
                .coerceAtMost(frames.toLong())
            var expected = 0L
            while (expected < frames - skipped && startUs + expected * 1_000_000L / sampleRate < endUs) {
                expected++
            }
            val accumulator = PcmEnvelopeAccumulator(sampleRate, 1, C.ENCODING_PCM_16BIT, startUs, endUs)
            accumulator.append(ByteBuffer.allocate(frames * 2), presentationUs)

            assertEquals(expected, accumulator.decodedFrameCount)
        }
    }
}
