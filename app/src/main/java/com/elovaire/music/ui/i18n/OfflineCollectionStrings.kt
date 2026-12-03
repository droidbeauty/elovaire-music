package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage

internal data class OfflineCollectionCopy(val networkPolicy: String, val transferred: String)

private val offlineCollectionCopyProvider: (AppLanguage) -> OfflineCollectionCopy = { language ->
    when (language) {
        AppLanguage.English -> OfflineCollectionCopy("Downloads use an unmetered connection", "Transferred")
        AppLanguage.Albanian -> OfflineCollectionCopy("Shkarkimet përdorin një lidhje pa kufizim", "Të transferuara")
        AppLanguage.Bosnian -> OfflineCollectionCopy("Preuzimanja koriste vezu bez ograničenja podataka", "Preneseno")
        AppLanguage.Bulgarian -> OfflineCollectionCopy("Изтеглянията използват връзка без ограничение на данните", "Прехвърлени")
        AppLanguage.Catalan -> OfflineCollectionCopy("Les baixades fan servir una connexió sense límit de dades", "Transferides")
        AppLanguage.Finnish -> OfflineCollectionCopy("Lataukset käyttävät yhteyttä, jossa ei ole datarajoitusta", "Siirretty")
        AppLanguage.Romanian -> OfflineCollectionCopy("Descărcările folosesc o conexiune fără limită de date", "Transferate")
        AppLanguage.Slovenian -> OfflineCollectionCopy("Prenosi uporabljajo povezavo brez omejitve podatkov", "Preneseno")
        AppLanguage.Indonesian -> OfflineCollectionCopy("Unduhan menggunakan koneksi tanpa batas data", "Ditransfer")
        AppLanguage.Punjabi -> OfflineCollectionCopy("ਡਾਊਨਲੋਡ ਬਿਨਾਂ ਡਾਟਾ ਸੀਮਾ ਵਾਲੇ ਕਨੈਕਸ਼ਨ ਦੀ ਵਰਤੋਂ ਕਰਦੇ ਹਨ", "ਟ੍ਰਾਂਸਫਰ ਕੀਤੇ")
        AppLanguage.ChineseSimplified -> OfflineCollectionCopy("下载使用不限流量的连接", "已传输")
        AppLanguage.Croatian -> OfflineCollectionCopy("Preuzimanja koriste vezu bez ograničenja podataka", "Preneseno")
        AppLanguage.Czech -> OfflineCollectionCopy("Stahování používá připojení bez datového limitu", "Přeneseno")
        AppLanguage.Danish -> OfflineCollectionCopy("Downloads bruger en forbindelse uden datagrænse", "Overført")
        AppLanguage.Dutch -> OfflineCollectionCopy("Downloads gebruiken een verbinding zonder datalimiet", "Overgedragen")
        AppLanguage.Bengali -> OfflineCollectionCopy("ডাউনলোডে ডেটা সীমাহীন সংযোগ ব্যবহার করা হয়", "স্থানান্তরিত")
        AppLanguage.Estonian -> OfflineCollectionCopy("Allalaadimised kasutavad andmemahupiiranguta ühendust", "Edastatud")
        AppLanguage.French -> OfflineCollectionCopy("Les téléchargements utilisent une connexion non limitée", "Transférés")
        AppLanguage.German -> OfflineCollectionCopy("Downloads verwenden eine nicht getaktete Verbindung", "Übertragen")
        AppLanguage.Greek -> OfflineCollectionCopy("Οι λήψεις χρησιμοποιούν σύνδεση χωρίς χρέωση βάσει όγκου", "Μεταφέρθηκαν")
        AppLanguage.Hindi -> OfflineCollectionCopy("डाउनलोड बिना डेटा सीमा वाले कनेक्शन का उपयोग करते हैं", "स्थानांतरित")
        AppLanguage.Hungarian -> OfflineCollectionCopy("A letöltések nem forgalmi díjas kapcsolatot használnak", "Átvitt")
        AppLanguage.Italian -> OfflineCollectionCopy("I download usano una connessione non a consumo", "Trasferiti")
        AppLanguage.Japanese -> OfflineCollectionCopy("ダウンロードには従量制ではない接続を使用します", "転送済み")
        AppLanguage.Korean -> OfflineCollectionCopy("다운로드에는 데이터 제한이 없는 연결을 사용합니다", "전송됨")
        AppLanguage.Latvian -> OfflineCollectionCopy("Lejupielādes izmanto savienojumu bez datu ierobežojuma", "Pārsūtīts")
        AppLanguage.Lithuanian -> OfflineCollectionCopy("Atsisiuntimai naudoja neribojamą duomenų ryšį", "Perkelta")
        AppLanguage.Malay -> OfflineCollectionCopy("Muat turun menggunakan sambungan tanpa had data", "Dipindahkan")
        AppLanguage.Macedonian -> OfflineCollectionCopy("Преземањата користат врска без ограничување на податоците", "Пренесено")
        AppLanguage.Norwegian -> OfflineCollectionCopy("Nedlastinger bruker en tilkobling uten datagrense", "Overført")
        AppLanguage.Polish -> OfflineCollectionCopy("Pobieranie korzysta z połączenia bez limitu danych", "Przesłano")
        AppLanguage.Portuguese -> OfflineCollectionCopy("As transferências usam uma ligação sem limite de dados", "Transferidas")
        AppLanguage.Russian -> OfflineCollectionCopy("Загрузки используют подключение без ограничения трафика", "Передано")
        AppLanguage.Slovak -> OfflineCollectionCopy("Sťahovanie používa pripojenie bez dátového limitu", "Prenesené")
        AppLanguage.Serbian -> OfflineCollectionCopy("Преузимања користе везу без ограничења података", "Пренето")
        AppLanguage.Spanish -> OfflineCollectionCopy("Las descargas usan una conexión sin límite de datos", "Transferidas")
        AppLanguage.Swedish -> OfflineCollectionCopy("Nedladdningar använder en anslutning utan datagräns", "Överförda")
        AppLanguage.Thai -> OfflineCollectionCopy("การดาวน์โหลดใช้การเชื่อมต่อที่ไม่มีการจำกัดข้อมูล", "โอนแล้ว")
        AppLanguage.Ukrainian -> OfflineCollectionCopy("Завантаження використовують підключення без обмеження трафіку", "Передано")
        AppLanguage.Urdu -> OfflineCollectionCopy("ڈاؤن لوڈ بغیر ڈیٹا کی حد والے کنکشن پر ہوتے ہیں", "منتقل شدہ")
    }
}

internal fun offlineCollectionCopy(language: AppLanguage): OfflineCollectionCopy = offlineCollectionCopyProvider(language)

private val incompleteOfflineCollectionCopyProvider: (AppLanguage) -> String = { language ->
    when (language) {
        AppLanguage.English -> "The library is not ready or some tracks are unavailable"
        AppLanguage.Albanian -> "Biblioteka nuk është gati ose disa këngë nuk janë të disponueshme"
        AppLanguage.Bosnian -> "Biblioteka nije spremna ili neke pjesme nisu dostupne"
        AppLanguage.Bulgarian -> "Библиотеката не е готова или някои песни не са достъпни"
        AppLanguage.Catalan -> "La biblioteca no està preparada o algunes pistes no estan disponibles"
        AppLanguage.Finnish -> "Kirjasto ei ole valmis tai jotkin kappaleet eivät ole käytettävissä"
        AppLanguage.Romanian -> "Biblioteca nu este pregătită sau unele piese nu sunt disponibile"
        AppLanguage.Slovenian -> "Knjižnica ni pripravljena ali nekatere skladbe niso na voljo"
        AppLanguage.Indonesian -> "Pustaka belum siap atau beberapa lagu tidak tersedia"
        AppLanguage.Punjabi -> "ਲਾਇਬ੍ਰੇਰੀ ਤਿਆਰ ਨਹੀਂ ਹੈ ਜਾਂ ਕੁਝ ਗੀਤ ਉਪਲਬਧ ਨਹੀਂ ਹਨ"
        AppLanguage.ChineseSimplified -> "音乐库尚未就绪或部分曲目不可用"
        AppLanguage.Croatian -> "Biblioteka nije spremna ili neke pjesme nisu dostupne"
        AppLanguage.Czech -> "Knihovna není připravena nebo některé skladby nejsou dostupné"
        AppLanguage.Danish -> "Biblioteket er ikke klar, eller nogle numre er ikke tilgængelige"
        AppLanguage.Dutch -> "De bibliotheek is niet gereed of sommige nummers zijn niet beschikbaar"
        AppLanguage.Bengali -> "লাইব্রেরি প্রস্তুত নয় অথবা কিছু ট্র্যাক উপলভ্য নয়"
        AppLanguage.Estonian -> "Teek pole valmis või mõned lood pole saadaval"
        AppLanguage.French -> "La bibliothèque n’est pas prête ou certains morceaux sont indisponibles"
        AppLanguage.German -> "Die Mediathek ist nicht bereit oder einige Titel sind nicht verfügbar"
        AppLanguage.Greek -> "Η βιβλιοθήκη δεν είναι έτοιμη ή ορισμένα κομμάτια δεν είναι διαθέσιμα"
        AppLanguage.Hindi -> "लाइब्रेरी तैयार नहीं है या कुछ ट्रैक उपलब्ध नहीं हैं"
        AppLanguage.Hungarian -> "A könyvtár nem áll készen, vagy egyes számok nem érhetők el"
        AppLanguage.Italian -> "La libreria non è pronta o alcuni brani non sono disponibili"
        AppLanguage.Japanese -> "ライブラリの準備ができていないか、一部の曲を利用できません"
        AppLanguage.Korean -> "라이브러리가 준비되지 않았거나 일부 트랙을 사용할 수 없습니다"
        AppLanguage.Latvian -> "Bibliotēka nav gatava vai daži ieraksti nav pieejami"
        AppLanguage.Lithuanian -> "Biblioteka neparuošta arba kai kurie kūriniai nepasiekiami"
        AppLanguage.Malay -> "Pustaka belum sedia atau beberapa trek tidak tersedia"
        AppLanguage.Macedonian -> "Библиотеката не е подготвена или некои песни не се достапни"
        AppLanguage.Norwegian -> "Biblioteket er ikke klart, eller noen spor er utilgjengelige"
        AppLanguage.Polish -> "Biblioteka nie jest gotowa lub niektóre utwory są niedostępne"
        AppLanguage.Portuguese -> "A biblioteca não está pronta ou algumas faixas não estão disponíveis"
        AppLanguage.Russian -> "Медиатека не готова или некоторые треки недоступны"
        AppLanguage.Slovak -> "Knižnica nie je pripravená alebo niektoré skladby nie sú dostupné"
        AppLanguage.Serbian -> "Библиотека није спремна или неке песме нису доступне"
        AppLanguage.Spanish -> "La biblioteca no está lista o algunas pistas no están disponibles"
        AppLanguage.Swedish -> "Biblioteket är inte klart eller vissa spår är inte tillgängliga"
        AppLanguage.Thai -> "คลังยังไม่พร้อมหรือบางเพลงไม่พร้อมใช้งาน"
        AppLanguage.Ukrainian -> "Медіатека не готова або деякі треки недоступні"
        AppLanguage.Urdu -> "لائبریری تیار نہیں یا کچھ ٹریک دستیاب نہیں ہیں"
    }
}

internal fun incompleteOfflineCollectionCopy(language: AppLanguage): String = incompleteOfflineCollectionCopyProvider(language)
