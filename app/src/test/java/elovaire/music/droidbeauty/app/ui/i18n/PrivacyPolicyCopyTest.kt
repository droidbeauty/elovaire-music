package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PrivacyPolicyCopyTest {
    @Test
    fun serverDisclosuresCoverSupportedSourcesAndPasswordStorageInEveryLanguage() {
        AppLanguage.entries.forEach { language ->
            val sections = privacyPolicyCopy(language).sections
            val network = sections[4].body + " " + sections[5].body
            listOf("SMB", "WebDAV", "SFTP", "OpenSubsonic", "Jellyfin", "Android Keystore", "AES-GCM")
                .forEach { term -> assertTrue("$language is missing $term", term in network) }
        }
    }

    @Test
    fun installationVerificationDisclosureIsLocalizedForEveryLanguage() {
        val english = integrityPrivacySection(AppLanguage.English)
        AppLanguage.entries.forEach { language ->
            val section = privacyPolicyCopy(language).sections.last()
            assertTrue(language.name, section.title.isNotBlank() && section.body.isNotBlank())
            if (language != AppLanguage.English) {
                assertNotEquals(language.name, english.title, section.title)
                assertNotEquals(language.name, english.body, section.body)
            }
        }
    }

    @Test
    fun onlineServicesSectionUsesCurrentProviderDisclosureForEveryLanguage() {
        AppLanguage.values().forEach { language ->
            val policy = privacyPolicyCopy(language)
            val section = policy.sections.getOrNull(2)
            assertTrue("${language.name} is missing the online-services section", section != null)
            val body = section?.body.orEmpty()
            listOf("LRCLIB", "YouTube Music", "MusicBrainz", "Wikidata", "Google Books", "Open Library", "IP")
                .forEach { term ->
                    assertTrue("${language.name} disclosure is missing $term", body.contains(term))
                }
            assertTrue("${language.name} is missing the GitHub update disclosure", policy.sections.getOrNull(6)?.body?.contains("GitHub") == true)
        }
    }
}
