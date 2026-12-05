package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.screens.formatNetworkPlaybackCacheSize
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

    @Test
    fun sliderCoversTheRangeAndPreservesLegacyValues() {
        val steps = NetworkPlaybackCacheSizePolicy.sliderValues
        assertEquals(64, steps.first())
        assertEquals(128, steps[1])
        assertEquals(4_096, steps.last())
        assertEquals(33, steps.size)
        assertTrue(steps.drop(1).zipWithNext().all { (first, second) -> second - first == 128 })
        assertEquals(512, NetworkPlaybackCacheSizePolicy.normalize(512))
        assertEquals(1_000, NetworkPlaybackCacheSizePolicy.normalize(1_000))
        assertEquals(1_024, steps[NetworkPlaybackCacheSizePolicy.sliderIndex(1_000)])
    }

    @Test
    fun displayedSizesUseTheSameBinaryUnitsAsTheCache() {
        assertEquals("64 MiB", formatNetworkPlaybackCacheSize(64, AppLanguage.English))
        assertEquals("128 MiB", formatNetworkPlaybackCacheSize(128, AppLanguage.English))
        assertEquals("1.125 GiB", formatNetworkPlaybackCacheSize(1_152, AppLanguage.English))
        assertEquals("1,125 GiB", formatNetworkPlaybackCacheSize(1_152, AppLanguage.Polish))
        assertEquals("4 GiB", formatNetworkPlaybackCacheSize(4_096, AppLanguage.English))
    }
}
