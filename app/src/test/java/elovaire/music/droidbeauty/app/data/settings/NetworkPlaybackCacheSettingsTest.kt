package elovaire.music.droidbeauty.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPlaybackCacheSettingsTest {
    @Test
    fun cacheLimitIsBoundedAndSettingsArePortable() {
        assertEquals(64, NetworkPlaybackCacheSizePolicy.normalize(Int.MIN_VALUE))
        assertEquals(512, NetworkPlaybackCacheSizePolicy.normalize(512))
        assertEquals(4_096, NetworkPlaybackCacheSizePolicy.normalize(Int.MAX_VALUE))
        assertTrue(isPortableSettingKey("network_playback_cache_enabled"))
        assertTrue(isPortableSettingKey("network_playback_cache_size_mib"))
    }
}
