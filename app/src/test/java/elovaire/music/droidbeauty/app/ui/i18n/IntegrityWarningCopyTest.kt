package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrityWarningCopyTest {
    @Test
    fun everyLanguageHasAllThreeRecoveryMessages() {
        AppLanguage.entries.forEach { language ->
            val copy = integrityWarningCopy(language)
            assertTrue(language.name, copy.title.isNotBlank())
            assertTrue(language.name, copy.detectedTool.isNotBlank())
            assertTrue(language.name, copy.unauthorizedSignature.isNotBlank())
            assertTrue(language.name, copy.verificationUnavailable.isNotBlank())
        }
    }
}
