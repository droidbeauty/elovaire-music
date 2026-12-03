package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import java.util.Locale

private val deviceLanguageProvider: (Locale?) -> AppLanguage = { locale ->
    when (locale?.language?.lowercase()) {
        "sq" -> AppLanguage.Albanian
        "bn" -> AppLanguage.Bengali
        "bs" -> AppLanguage.Bosnian
        "bg" -> AppLanguage.Bulgarian
        "ca" -> AppLanguage.Catalan
        "hr" -> AppLanguage.Croatian
        "cs" -> AppLanguage.Czech
        "da" -> AppLanguage.Danish
        "nl" -> AppLanguage.Dutch
        "et" -> AppLanguage.Estonian
        "fr" -> AppLanguage.French
        "fi" -> AppLanguage.Finnish
        "de" -> AppLanguage.German
        "el" -> AppLanguage.Greek
        "hi" -> AppLanguage.Hindi
        "hu" -> AppLanguage.Hungarian
        "id", "in" -> AppLanguage.Indonesian
        "it" -> AppLanguage.Italian
        "ja" -> AppLanguage.Japanese
        "ko" -> AppLanguage.Korean
        "lv" -> AppLanguage.Latvian
        "lt" -> AppLanguage.Lithuanian
        "ms" -> AppLanguage.Malay
        "mk" -> AppLanguage.Macedonian
        "no", "nb", "nn" -> AppLanguage.Norwegian
        "pl" -> AppLanguage.Polish
        "pa" -> AppLanguage.Punjabi
        "pt" -> AppLanguage.Portuguese
        "ru" -> AppLanguage.Russian
        "ro" -> AppLanguage.Romanian
        "sl" -> AppLanguage.Slovenian
        "sk" -> AppLanguage.Slovak
        "sr" -> AppLanguage.Serbian
        "zh" -> AppLanguage.ChineseSimplified
        "es" -> AppLanguage.Spanish
        "sv" -> AppLanguage.Swedish
        "th" -> AppLanguage.Thai
        "uk" -> AppLanguage.Ukrainian
        "ur" -> AppLanguage.Urdu
        "en" -> AppLanguage.English
        else -> AppLanguage.English
    }
}

internal fun appLanguageForDeviceLocale(locale: Locale?): AppLanguage = deviceLanguageProvider(locale)
