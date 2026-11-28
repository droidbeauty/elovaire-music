package elovaire.music.droidbeauty.app.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootPermissionPolicyTest {
    @Test
    fun splashWordmarkMovesUpOnlyForInitialConfiguration() {
        assertTrue(shouldAnimateColdStartWordmarkUp(initialConfigurationPending = true, hasAudioPermission = true))
        assertTrue(shouldAnimateColdStartWordmarkUp(initialConfigurationPending = null, hasAudioPermission = false))
        assertFalse(shouldAnimateColdStartWordmarkUp(initialConfigurationPending = null, hasAudioPermission = true))
        assertFalse(shouldAnimateColdStartWordmarkUp(initialConfigurationPending = false, hasAudioPermission = false))
    }

    @Test
    fun overlay_stays_visible_without_audio_permission() {
        assertTrue(shouldShowFirstLaunchPermissionOverlay(true, false, true))
    }

    @Test
    fun overlay_stays_until_home_reveal_begins() {
        assertTrue(shouldShowFirstLaunchPermissionOverlay(true, true, false))
        assertFalse(shouldShowFirstLaunchPermissionOverlay(true, true, true))
        assertFalse(shouldShowFirstLaunchPermissionOverlay(false, true, false))
    }

    @Test
    fun home_reveal_waits_for_choice_minimum_duration_and_completed_scan() {
        assertFalse(revealHome(scanLoading = false, progress = 1f, minDurationComplete = false))
        assertFalse(revealHome(scanLoading = true, progress = 0.5f, minDurationComplete = true))
        assertFalse(revealHome(scanLoading = false, progress = 0f, minDurationComplete = true))
        assertTrue(revealHome(scanLoading = false, progress = 1f, minDurationComplete = true))
        assertTrue(revealHome(scanLoading = false, error = "scan failed", minDurationComplete = true))
        assertFalse(
            shouldRevealFirstLaunchHome(
                firstLaunchPermissionExperienceActive = true,
                hasAudioPermission = false,
                onlineServicesChoiceMade = true,
                minimumEnjoySequenceComplete = true,
                isLibraryLoading = false,
                errorMessage = null,
                scanProgress = 1f,
            ),
        )
    }

    private fun revealHome(
        scanLoading: Boolean,
        progress: Float = 0f,
        error: String? = null,
        minDurationComplete: Boolean,
    ) = shouldRevealFirstLaunchHome(
        firstLaunchPermissionExperienceActive = true,
        hasAudioPermission = true,
        onlineServicesChoiceMade = true,
        minimumEnjoySequenceComplete = minDurationComplete,
        isLibraryLoading = scanLoading,
        errorMessage = error,
        scanProgress = progress,
    )
}
