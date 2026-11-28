package elovaire.music.droidbeauty.app.ui.screens

internal enum class InitialConfigurationStep {
    StorageAccess,
    OnlineServices,
    EnjoyMusic,
}

internal fun shouldAnimateColdStartWordmarkUp(
    initialConfigurationPending: Boolean?,
    hasAudioPermission: Boolean,
): Boolean = initialConfigurationPending ?: !hasAudioPermission

internal fun shouldShowFirstLaunchPermissionOverlay(
    firstLaunchPermissionExperienceActive: Boolean,
    hasAudioPermission: Boolean,
    playFirstLaunchHomeReveal: Boolean,
): Boolean {
    return firstLaunchPermissionExperienceActive &&
        (!hasAudioPermission || !playFirstLaunchHomeReveal)
}

internal fun shouldRevealFirstLaunchHome(
    firstLaunchPermissionExperienceActive: Boolean,
    hasAudioPermission: Boolean,
    onlineServicesChoiceMade: Boolean,
    minimumEnjoySequenceComplete: Boolean,
    isLibraryLoading: Boolean,
    errorMessage: String?,
    scanProgress: Float,
): Boolean {
    return firstLaunchPermissionExperienceActive &&
        hasAudioPermission &&
        onlineServicesChoiceMade &&
        minimumEnjoySequenceComplete &&
        !isLibraryLoading &&
        (scanProgress >= 1f || errorMessage != null)
}
