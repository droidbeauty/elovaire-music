package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import elovaire.music.droidbeauty.app.ui.screens.formatNetworkPlaybackCacheSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPlaybackCacheSettingsTest {
    @Test
    fun cacheLimitIsBoundedAndSettingsArePortable() {
        assertEquals(256, NetworkPlaybackCacheSizePolicy.normalize(Int.MIN_VALUE))
        assertEquals(512, NetworkPlaybackCacheSizePolicy.normalize(512))
        assertEquals(4_096, NetworkPlaybackCacheSizePolicy.normalize(Int.MAX_VALUE))
        assertTrue(isPortableSettingKey("network_playback_cache_enabled"))
        assertTrue(isPortableSettingKey("network_playback_cache_size_mib"))
    }

    @Test
    fun sliderCoversTheRangeInEqualStepsAndNormalizesLegacyValues() {
        val steps = NetworkPlaybackCacheSizePolicy.sliderValues
        assertEquals(256, steps.first())
        assertEquals(512, steps[1])
        assertEquals(4_096, steps.last())
        assertEquals(16, steps.size)
        assertTrue(steps.zipWithNext().all { (first, second) -> second - first == 256 })
        assertEquals(512, NetworkPlaybackCacheSizePolicy.normalize(512))
        assertEquals(256, NetworkPlaybackCacheSizePolicy.normalize(64))
        assertEquals(256, NetworkPlaybackCacheSizePolicy.normalize(383))
        assertEquals(512, NetworkPlaybackCacheSizePolicy.normalize(384))
        assertEquals(1_024, NetworkPlaybackCacheSizePolicy.normalize(1_000))
        assertEquals(1_024, steps[NetworkPlaybackCacheSizePolicy.sliderIndex(1_000)])
        steps.forEachIndexed { index, value -> assertEquals(index, NetworkPlaybackCacheSizePolicy.sliderIndex(value)) }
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
