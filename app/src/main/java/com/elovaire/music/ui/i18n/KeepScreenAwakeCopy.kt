package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage

private val keepScreenAwakeCopyByLanguage = AppLanguage.entries.associateWith { language ->
    when (language) {
        AppLanguage.Albanian -> "Mbaje ekranin ndezur" to "Gjatë luajtjes së muzikës"
        AppLanguage.Bosnian -> "Drži ekran uključenim" to "Dok se muzika reproducira"
        AppLanguage.Bulgarian -> "Екранът да остане включен" to "Докато се възпроизвежда музика"
        AppLanguage.Catalan -> "Mantén la pantalla encesa" to "Mentre es reprodueix música"
        AppLanguage.Finnish -> "Pidä näyttö päällä" to "Musiikin toiston aikana"
        AppLanguage.Romanian -> "Menține ecranul aprins" to "În timpul redării muzicii"
        AppLanguage.Slovenian -> "Ohrani zaslon vklopljen" to "Med predvajanjem glasbe"
        AppLanguage.Indonesian -> "Biarkan layar tetap menyala" to "Saat musik diputar"
        AppLanguage.Punjabi -> "ਸਕ੍ਰੀਨ ਚਾਲੂ ਰੱਖੋ" to "ਸੰਗੀਤ ਚਲਾਉਣ ਦੌਰਾਨ"
        AppLanguage.English -> "Keep screen on" to "While music is playing"
        AppLanguage.ChineseSimplified -> "保持屏幕常亮" to "播放音乐时"
        AppLanguage.Croatian -> "Zadrži zaslon uključenim" to "Tijekom reprodukcije glazbe"
        AppLanguage.Czech -> "Ponechat obrazovku zapnutou" to "Při přehrávání hudby"
        AppLanguage.Danish -> "Hold skærmen tændt" to "Mens musikken afspilles"
        AppLanguage.Dutch -> "Scherm aanhouden" to "Tijdens het afspelen van muziek"
        AppLanguage.Bengali -> "স্ক্রিন চালু রাখুন" to "গান চলার সময়"
        AppLanguage.Estonian -> "Hoia ekraan sisse lülitatud" to "Muusika esitamise ajal"
        AppLanguage.French -> "Garder l’écran allumé" to "Pendant la lecture de musique"
        AppLanguage.German -> "Bildschirm eingeschaltet lassen" to "Während Musik abgespielt wird"
        AppLanguage.Greek -> "Διατήρηση οθόνης ενεργής" to "Κατά την αναπαραγωγή μουσικής"
        AppLanguage.Hindi -> "स्क्रीन चालू रखें" to "संगीत चलने के दौरान"
        AppLanguage.Hungarian -> "Képernyő bekapcsolva tartása" to "Zenelejátszás közben"
        AppLanguage.Italian -> "Mantieni lo schermo acceso" to "Durante la riproduzione musicale"
        AppLanguage.Japanese -> "画面をオンのままにする" to "音楽の再生中"
        AppLanguage.Korean -> "화면 켜짐 유지" to "음악 재생 중"
        AppLanguage.Latvian -> "Paturēt ekrānu ieslēgtu" to "Mūzikas atskaņošanas laikā"
        AppLanguage.Lithuanian -> "Palikti ekraną įjungtą" to "Kai groja muzika"
        AppLanguage.Malay -> "Kekalkan skrin hidup" to "Semasa muzik dimainkan"
        AppLanguage.Macedonian -> "Остави го екранот вклучен" to "Додека се пушта музика"
        AppLanguage.Norwegian -> "Hold skjermen på" to "Mens musikk spilles av"
        AppLanguage.Polish -> "Nie wygaszaj ekranu" to "Podczas odtwarzania muzyki"
        AppLanguage.Portuguese -> "Manter o ecrã ligado" to "Durante a reprodução de música"
        AppLanguage.Russian -> "Не выключать экран" to "Во время воспроизведения музыки"
        AppLanguage.Slovak -> "Ponechať obrazovku zapnutú" to "Počas prehrávania hudby"
        AppLanguage.Serbian -> "Остави екран укључен" to "Током репродукције музике"
        AppLanguage.Spanish -> "Mantener la pantalla encendida" to "Mientras se reproduce música"
        AppLanguage.Swedish -> "Håll skärmen på" to "Medan musik spelas"
        AppLanguage.Thai -> "เปิดหน้าจอค้างไว้" to "ขณะเล่นเพลง"
        AppLanguage.Ukrainian -> "Не вимикати екран" to "Під час відтворення музики"
        AppLanguage.Urdu -> "اسکرین آن رکھیں" to "موسیقی چلنے کے دوران"
    }
}

internal fun keepScreenAwakeCopy(language: AppLanguage): Pair<String, String> =
    keepScreenAwakeCopyByLanguage.getValue(language)
