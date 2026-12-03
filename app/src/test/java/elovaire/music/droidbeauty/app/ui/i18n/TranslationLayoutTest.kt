package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationLayoutTest {
    @Test
    fun serverAndOfflineCopyExistsForEveryLanguage() {
        AppLanguage.entries.forEach { language ->
            assertTrue("Missing offline copy for $language", offlineTrackCopy(language).title.isNotBlank())
            assertTrue("Missing download action for $language", offlineDownloadActionLabel(language).isNotBlank())
            assertTrue("Missing source removal notice for $language", offlineSourceRemovalNotice(language).isNotBlank())
            assertTrue("Missing offline failure for $language", offlineFailureCopy(language).unverifiable.isNotBlank())
            assertTrue("Missing playlist failure for $language", playlistUserDataStoreFailure(language).isNotBlank())
            assertTrue("Missing server settings for $language", serverSettingsCopy(language).title.isNotBlank())
        }
    }

    @Test
    fun setupAndAudiobookSortCopyExistsForEveryLanguage() {
        AppLanguage.entries.forEach { language ->
            val setup = initialConfigurationCopy(language)
            val audiobookSort = audiobookSortCopy(language)
            assertTrue("Missing setup copy for $language", listOf(setup.onlineServicesTitle, setup.onlineServicesMessage,
                setup.notNow, setup.allowAccess, setup.enjoyMusicTitle, setup.enjoyMusicMessage).all(String::isNotBlank))
            assertTrue("Missing audiobook sort copy for $language", audiobookSort.alreadyListened.isNotBlank() && audiobookSort.neverListened.isNotBlank())
        }
    }

    @Test
    fun harmonicEnhancementHasALabelForEveryLanguage() {
        AppLanguage.entries.forEach { language ->
            assertTrue("Missing harmonic enhancement label for $language", harmonicEnhancerLabel(language).isNotBlank())
        }
    }

    @Test
    fun everySupportedLanguageHasItsOwnStringValuesFile() {
        val root = File("src/main/java/com/elovaire/music/ui/i18n/translations")
        val expected = AppLanguage.entries.map { it.name.lowercase(Locale.ROOT) }.toSet()
        val actual = root.listFiles()?.filter(File::isDirectory)?.map(File::getName)?.toSet()
        assertEquals(expected, actual)
        AppLanguage.entries.forEach { language ->
            val values = root.resolve(language.name.lowercase(Locale.ROOT)).resolve("${language.name}Strings.kt")
            assertTrue("Missing translation values for $language", values.isFile && values.length() > 0)
        }
    }

    @Test
    fun audioOutputFallbackIsLocalizedForEveryLanguage() {
        val english = upscalerOutputErrorCopy(AppLanguage.English)
        assertTrue(english.isNotBlank() && !english.endsWith('.'))
        AppLanguage.entries.forEach { language ->
            val state = upscalerStateCopy(language)
            assertTrue("Missing upscaler state copy for $language", state.enabled.isNotBlank() && state.disabled.isNotBlank())
            assertTrue("Missing applied upsampling factor copy for $language", upscalerAppliedFactorCopy(language).isNotBlank())
        }
        AppLanguage.entries.filter { it != AppLanguage.English }.forEach { language ->
            val translation = upscalerOutputErrorCopy(language)
            assertTrue("Missing audio output fallback copy for $language", translation.isNotBlank() && translation != english)
        }
    }
}
