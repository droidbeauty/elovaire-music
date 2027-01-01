package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceLanguageResolverTest {
    @Test
    fun supportedDeviceLocalesUseTheirAppLanguage() {
        assertEquals(AppLanguage.Polish, appLanguageForDeviceLocale(Locale.forLanguageTag("pl-PL")))
        assertEquals(AppLanguage.Norwegian, appLanguageForDeviceLocale(Locale.forLanguageTag("nb-NO")))
        assertEquals(AppLanguage.Norwegian, appLanguageForDeviceLocale(Locale.forLanguageTag("nn-NO")))
        assertEquals(AppLanguage.Indonesian, appLanguageForDeviceLocale(Locale.forLanguageTag("id-ID")))
        assertEquals(AppLanguage.ChineseSimplified, appLanguageForDeviceLocale(Locale.forLanguageTag("zh-TW")))
    }

    @Test
    fun missingOrUnsupportedDeviceLocalesFallBackToEnglish() {
        assertEquals(AppLanguage.English, appLanguageForDeviceLocale(null))
        assertEquals(AppLanguage.English, appLanguageForDeviceLocale(Locale.forLanguageTag("zz")))
    }
}
