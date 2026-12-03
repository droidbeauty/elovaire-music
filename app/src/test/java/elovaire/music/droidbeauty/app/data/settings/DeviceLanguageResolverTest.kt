package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceLanguageResolverTest {
    @Test
    fun supportedDeviceLocalesUseTheirAppLanguage() {
        assertEquals(AppLanguage.Polish, appLanguageForDeviceLocale(Locale("pl", "PL")))
        assertEquals(AppLanguage.Norwegian, appLanguageForDeviceLocale(Locale("nb", "NO")))
        assertEquals(AppLanguage.Norwegian, appLanguageForDeviceLocale(Locale("nn", "NO")))
        assertEquals(AppLanguage.Indonesian, appLanguageForDeviceLocale(Locale("id", "ID")))
        assertEquals(AppLanguage.ChineseSimplified, appLanguageForDeviceLocale(Locale("zh", "TW")))
    }

    @Test
    fun missingOrUnsupportedDeviceLocalesFallBackToEnglish() {
        assertEquals(AppLanguage.English, appLanguageForDeviceLocale(null))
        assertEquals(AppLanguage.English, appLanguageForDeviceLocale(Locale("zz")))
    }
}
