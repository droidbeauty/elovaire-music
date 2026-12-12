package elovaire.music.droidbeauty.app.core

import android.Manifest
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidApiCompatTest {
    @Test
    fun requiredAudioPermission_matchesSupportedSdkRange() {
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, requiredAudioPermission(Build.VERSION_CODES.Q))
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, requiredAudioPermission(Build.VERSION_CODES.R))
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE, requiredAudioPermission(Build.VERSION_CODES.S_V2))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, requiredAudioPermission(Build.VERSION_CODES.TIRAMISU))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, requiredAudioPermission(Build.VERSION_CODES.TIRAMISU + 1))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO, requiredAudioPermission(37))
    }

    @Test
    fun verifiedDirectPlaybackRouting_onlyOnAndroid13AndNewer() {
        assertFalse(AndroidCapabilities.supportsDirectPlaybackQuery(Build.VERSION_CODES.S_V2))
        assertTrue(AndroidCapabilities.supportsDirectPlaybackQuery(Build.VERSION_CODES.TIRAMISU))
        assertTrue(AndroidCapabilities.supportsDirectPlaybackQuery(37))
    }

    @Test
    fun localNetworkPermission_isRequiredOnlyForAndroid17TargetBoundary() {
        assertFalse(AndroidCapabilities.requiresLocalNetworkPermission(36))
        assertTrue(AndroidCapabilities.requiresLocalNetworkPermission(37))
        assertEquals("android.permission.ACCESS_LOCAL_NETWORK", AndroidCapabilities.LOCAL_NETWORK_PERMISSION)
    }
}
