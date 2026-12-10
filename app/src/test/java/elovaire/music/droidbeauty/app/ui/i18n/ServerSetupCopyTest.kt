package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSetupCopyTest {
    @Test fun allLanguagesHaveServerSetupAndHostVerificationCopy() {
        AppLanguage.entries.forEach { language ->
            val trust = sftpTrustCopy(language)
            listOf(trust.unknown, trust.changed, trust.trust, serverReadOnlyLabel(language),
                openSubsonicApiKeyLabel(language)).forEach { text ->
                assertTrue("Missing server setup copy for $language", text.isNotBlank())
            }
        }
    }
}
