package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage

private val keepScreenAwakeCopyByLanguage = AppLanguage.entries.associateWith { language ->
    when (language) {
        AppLanguage.Albanian -> "Gjithmonë ndezur" to "Aplikacioni shpërfill afatin e fikjes së ekranit nga sistemi kur është aktivizuar"
        AppLanguage.Bosnian -> "Uvijek uključeno" to "Kada je uključena, aplikacija zanemaruje sistemski vremenski limit za isključivanje ekrana"
        AppLanguage.Bulgarian -> "Винаги включен" to "Когато е включена, приложението игнорира системния таймер за изключване на екрана"
        AppLanguage.Catalan -> "Sempre activada" to "L’aplicació ignora el temps d’espera de pantalla del sistema quan està activada"
        AppLanguage.Finnish -> "Aina päällä" to "Sovellus ohittaa järjestelmän näytön aikakatkaisun, kun asetus on käytössä"
        AppLanguage.Romanian -> "Mereu activ" to "Aplicația ignoră timpul de expirare a ecranului setat de sistem când este activată"
        AppLanguage.Slovenian -> "Vedno vklopljeno" to "Ko je možnost vklopljena, aplikacija prezre sistemski časovni izklop zaslona"
        AppLanguage.Indonesian -> "Selalu aktif" to "Saat fitur ini diaktifkan, aplikasi mengabaikan batas waktu layar sistem"
        AppLanguage.Punjabi -> "ਹਮੇਸ਼ਾ ਚਾਲੂ" to "ਚਾਲੂ ਹੋਣ 'ਤੇ ਐਪ ਸਿਸਟਮ ਦੇ ਸਕ੍ਰੀਨ ਬੰਦ ਹੋਣ ਦੇ ਸਮੇਂ ਨੂੰ ਅਣਡਿੱਠਾ ਕਰਦਾ ਹੈ"
        AppLanguage.English -> "Always on" to "The app ignores system screen timeout when enabled"
        AppLanguage.ChineseSimplified -> "始终开启" to "启用后，应用会忽略系统的屏幕超时设置"
        AppLanguage.Croatian -> "Uvijek uključeno" to "Kada je uključena, aplikacija zanemaruje sistemsko vrijeme gašenja zaslona"
        AppLanguage.Czech -> "Vždy zapnuto" to "Když je tato funkce zapnutá, aplikace ignoruje systémový časový limit obrazovky"
        AppLanguage.Danish -> "Altid tændt" to "Når funktionen er slået til, ignorerer appen systemets timeout for skærmen"
        AppLanguage.Dutch -> "Altijd aan" to "De app negeert de time-out van het systeemscherm wanneer deze functie is ingeschakeld"
        AppLanguage.Bengali -> "সব সময় চালু" to "চালু থাকলে অ্যাপটি সিস্টেমের স্ক্রিন টাইমআউট উপেক্ষা করে"
        AppLanguage.Estonian -> "Alati sees" to "Kui see on sisse lülitatud, eirab rakendus süsteemi ekraani ajalõppu"
        AppLanguage.French -> "Toujours activé" to "L’application ignore le délai d’extinction de l’écran défini par le système lorsque cette option est activée"
        AppLanguage.German -> "Immer eingeschaltet" to "Bei Aktivierung ignoriert die App das systemseitige Bildschirm-Timeout"
        AppLanguage.Greek -> "Πάντα ενεργή" to "Όταν είναι ενεργή, η εφαρμογή αγνοεί το χρονικό όριο απενεργοποίησης οθόνης του συστήματος"
        AppLanguage.Hindi -> "हमेशा चालू" to "सक्षम होने पर ऐप सिस्टम के स्क्रीन टाइमआउट को अनदेखा करता है"
        AppLanguage.Hungarian -> "Mindig bekapcsolva" to "Bekapcsoláskor az alkalmazás figyelmen kívül hagyja a rendszer képernyő-időkorlátját"
        AppLanguage.Italian -> "Sempre attivo" to "Quando è attiva, l’app ignora il timeout dello schermo impostato dal sistema"
        AppLanguage.Japanese -> "常時オン" to "有効にすると、アプリはシステムの画面消灯タイムアウトを無視します"
        AppLanguage.Korean -> "항상 켜짐" to "사용 설정하면 앱이 시스템 화면 자동 꺼짐 시간을 무시합니다"
        AppLanguage.Latvian -> "Vienmēr ieslēgts" to "Kad šī funkcija ir ieslēgta, lietotne ignorē sistēmas ekrāna taimautu"
        AppLanguage.Lithuanian -> "Visada įjungta" to "Įjungus programėlė nepaiso sistemos ekrano išjungimo laikmačio"
        AppLanguage.Malay -> "Sentiasa hidup" to "Apabila diaktifkan, aplikasi mengabaikan tamat masa skrin sistem"
        AppLanguage.Macedonian -> "Секогаш вклучено" to "Кога е овозможено, апликацијата го игнорира системскиот тајмаут на екранот"
        AppLanguage.Norwegian -> "Alltid på" to "Når funksjonen er slått på, ignorerer appen systemets skjermtidsavbrudd"
        AppLanguage.Polish -> "Zawsze włączone" to "Po włączeniu aplikacja ignoruje systemowy limit czasu wygaszania ekranu"
        AppLanguage.Portuguese -> "Sempre ligado" to "Quando ativada, a aplicação ignora o tempo limite do ecrã definido pelo sistema"
        AppLanguage.Russian -> "Всегда включено" to "При включении приложение игнорирует системный тайм-аут экрана"
        AppLanguage.Slovak -> "Vždy zapnuté" to "Keď je táto funkcia zapnutá, aplikácia ignoruje systémový časový limit obrazovky"
        AppLanguage.Serbian -> "Увек укључено" to "Када је укључена, апликација игнорише системско време за искључивање екрана"
        AppLanguage.Spanish -> "Siempre activada" to "Cuando está activada, la aplicación ignora el tiempo de espera de pantalla del sistema"
        AppLanguage.Swedish -> "Alltid på" to "När funktionen är aktiverad ignorerar appen systemets tidsgräns för skärmen"
        AppLanguage.Thai -> "เปิดตลอด" to "เมื่อเปิดใช้ แอปจะไม่สนใจเวลาปิดหน้าจอของระบบ"
        AppLanguage.Ukrainian -> "Завжди ввімкнено" to "Коли функцію ввімкнено, додаток ігнорує системний тайм-аут екрана"
        AppLanguage.Urdu -> "ہمیشہ آن" to "فعال ہونے پر ایپ سسٹم کے اسکرین ٹائم آؤٹ کو نظر انداز کرتی ہے"
    }
}

internal fun keepScreenAwakeCopy(language: AppLanguage): Pair<String, String> =
    keepScreenAwakeCopyByLanguage.getValue(language)
