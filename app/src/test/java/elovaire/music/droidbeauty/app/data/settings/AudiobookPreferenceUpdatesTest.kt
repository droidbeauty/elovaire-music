package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.domain.model.AudiobookSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookPreferenceUpdatesTest {
    @Test
    fun normalizedEditsPersistOneCompleteGroupAndIgnoreEquivalentValues() {
        val state = MutableStateFlow(AudiobookSettings())
        val writes = mutableListOf<Map<String, Any?>>()
        val updates = AudiobookPreferenceUpdates(state, SettingsCheckpoint { writes.add(it.toMap()) }, SettingsPublicationGuard())
        updates.setAudiobookRewindSeconds(1)
        updates.setAudiobookRewindSeconds(5)
        val saved = writes.single()
        assertEquals(5, saved["audiobook_rewind_seconds"])
        assertEquals(state.value.forwardSeconds, saved["audiobook_forward_seconds"])
        assertEquals(state.value.resumePlayback, saved["audiobook_resume_playback"])
        assertEquals(state.value.rewindOnResume, saved["audiobook_rewind_on_resume"])
    }

    @Test
    fun staleSnapshotCannotReplaceAnOverlappingEdit() {
        val state = MutableStateFlow(AudiobookSettings())
        val checkpointEntered = CountDownLatch(1)
        val resumeCheckpoint = CountDownLatch(1)
        val publication = SettingsPublicationGuard()
        val updates = AudiobookPreferenceUpdates(
            state,
            SettingsCheckpoint {
                checkpointEntered.countDown()
                check(resumeCheckpoint.await(5, TimeUnit.SECONDS))
            },
            publication,
        )
        val staleRevision = publication.revision()
        val setter = thread { updates.setAudiobookRewindSeconds(1) }
        try {
            assertTrue(checkpointEntered.await(5, TimeUnit.SECONDS))
            val publisher = thread { updates.publish(AudiobookSettings(), staleRevision) }
            val inFlightRevision = publication.revision()
            val inFlightPublisher = thread { updates.publish(AudiobookSettings(), inFlightRevision) }
            resumeCheckpoint.countDown()
            setter.join(5_000)
            publisher.join(5_000)
            inFlightPublisher.join(5_000)
            assertTrue(!setter.isAlive && !publisher.isAlive && !inFlightPublisher.isAlive)
            assertEquals(5, state.value.rewindSeconds)
        } finally {
            resumeCheckpoint.countDown()
            setter.join(5_000)
        }
    }

    @Test
    fun currentSnapshotIsAcceptedWhenNoEditOverlaps() {
        val state = MutableStateFlow(AudiobookSettings())
        val publication = SettingsPublicationGuard()
        val updates = AudiobookPreferenceUpdates(state, SettingsCheckpoint {}, publication)
        val external = AudiobookSettings(rewindSeconds = 25)

        updates.publish(external, publication.revision())
        assertEquals(external, state.value)
    }

    @Test
    fun staleSnapshotCannotReplaceAnOverlappingToggle() {
        val state = MutableStateFlow(false)
        val publication = SettingsPublicationGuard()
        val setterPaused = CountDownLatch(1)
        val resumeSetter = CountDownLatch(1)
        val staleRevision = publication.revision()
        val setter = thread {
            publication.mutate {
                state.value = true
                setterPaused.countDown()
                check(resumeSetter.await(5, TimeUnit.SECONDS))
            }
        }
        try {
            assertTrue(setterPaused.await(5, TimeUnit.SECONDS))
            val publisher = thread { publication.publish(staleRevision) { state.value = false } }
            resumeSetter.countDown()
            setter.join(5_000)
            publisher.join(5_000)
            assertTrue(!setter.isAlive && !publisher.isAlive)
            assertTrue(state.value)
        } finally {
            resumeSetter.countDown()
            setter.join(5_000)
        }
    }
}
