package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage

internal data class OfflineTrackCopy(
    val title: String, val queued: String, val available: String, val paused: String,
    val failed: String, val removing: String, val removeTitle: String, val removeMessage: String,
)

private val offlineTrackCopyProvider: (AppLanguage) -> OfflineTrackCopy = { language ->
    when (language) {
        AppLanguage.English -> OfflineTrackCopy("Offline music", "Waiting to download", "Available offline", "Download paused", "Download unavailable", "Removing…", "Remove offline download?", "Other collections may keep this copy. The server file is not deleted")
        AppLanguage.Albanian -> OfflineTrackCopy("Muzikë jashtë linje", "Në pritje të shkarkimit", "E disponueshme jashtë linje", "Shkarkimi u ndal", "Shkarkimi nuk është i disponueshëm", "Po hiqet…", "Të hiqet shkarkimi jashtë linje?", "Koleksione të tjera mund ta ruajnë kopjen. Skedari në server nuk fshihet")
        AppLanguage.Bosnian -> OfflineTrackCopy("Muzika van mreže", "Čeka preuzimanje", "Dostupno van mreže", "Preuzimanje je pauzirano", "Preuzimanje nije dostupno", "Uklanjanje…", "Ukloniti preuzimanje za rad van mreže?", "Druge kolekcije mogu zadržati kopiju. Datoteka na serveru se ne briše")
        AppLanguage.Bulgarian -> OfflineTrackCopy("Музика офлайн", "Изчаква изтегляне", "Достъпно офлайн", "Изтеглянето е на пауза", "Изтеглянето не е достъпно", "Премахване…", "Да се премахне ли офлайн изтеглянето?", "Други колекции може да запазят копието. Файлът на сървъра не се изтрива")
        AppLanguage.Catalan -> OfflineTrackCopy("Música sense connexió", "En espera de baixar-se", "Disponible sense connexió", "Baixada en pausa", "La baixada no està disponible", "S'està eliminant…", "Vols eliminar la baixada sense connexió?", "Altres col·leccions poden conservar la còpia. El fitxer del servidor no s'elimina")
        AppLanguage.Finnish -> OfflineTrackCopy("Offline-musiikki", "Odottaa latausta", "Käytettävissä offline-tilassa", "Lataus keskeytetty", "Lataus ei ole käytettävissä", "Poistetaan…", "Poistetaanko offline-lataus?", "Muut kokoelmat voivat säilyttää kopion. Palvelimen tiedostoa ei poisteta")
        AppLanguage.Romanian -> OfflineTrackCopy("Muzică offline", "În așteptarea descărcării", "Disponibil offline", "Descărcare întreruptă", "Descărcarea nu este disponibilă", "Se elimină…", "Elimini descărcarea offline?", "Alte colecții pot păstra copia. Fișierul de pe server nu este șters")
        AppLanguage.Slovenian -> OfflineTrackCopy("Glasba brez povezave", "Čaka na prenos", "Na voljo brez povezave", "Prenos je začasno ustavljen", "Prenos ni na voljo", "Odstranjevanje…", "Odstranim prenos za poslušanje brez povezave?", "Druge zbirke lahko ohranijo kopijo. Datoteka v strežniku ne bo izbrisana")
        AppLanguage.Indonesian -> OfflineTrackCopy("Musik offline", "Menunggu unduhan", "Tersedia offline", "Unduhan dijeda", "Unduhan tidak tersedia", "Menghapus…", "Hapus unduhan offline?", "Koleksi lain mungkin menyimpan salinan ini. Berkas di server tidak dihapus")
        AppLanguage.Punjabi -> OfflineTrackCopy("ਆਫਲਾਈਨ ਸੰਗੀਤ", "ਡਾਊਨਲੋਡ ਦੀ ਉਡੀਕ", "ਆਫਲਾਈਨ ਉਪਲਬਧ", "ਡਾਊਨਲੋਡ ਰੋਕਿਆ ਗਿਆ", "ਡਾਊਨਲੋਡ ਉਪਲਬਧ ਨਹੀਂ", "ਹਟਾਇਆ ਜਾ ਰਿਹਾ ਹੈ…", "ਆਫਲਾਈਨ ਡਾਊਨਲੋਡ ਹਟਾਉਣਾ ਹੈ?", "ਹੋਰ ਸੰਗ੍ਰਹਿ ਇਹ ਕਾਪੀ ਰੱਖ ਸਕਦੇ ਹਨ। ਸਰਵਰ ਦੀ ਫ਼ਾਈਲ ਨਹੀਂ ਮਿਟੇਗੀ")
        AppLanguage.ChineseSimplified -> OfflineTrackCopy("离线音乐", "等待下载", "可离线播放", "下载已暂停", "无法下载", "正在移除…", "移除离线下载？", "其他收藏可能会保留此副本，服务器上的文件不会被删除")
        AppLanguage.Croatian -> OfflineTrackCopy("Glazba izvan mreže", "Čeka preuzimanje", "Dostupno izvan mreže", "Preuzimanje je pauzirano", "Preuzimanje nije dostupno", "Uklanjanje…", "Ukloniti preuzimanje za izvanmrežnu upotrebu?", "Druge zbirke mogu zadržati kopiju. Datoteka na poslužitelju se ne briše")
        AppLanguage.Czech -> OfflineTrackCopy("Hudba offline", "Čeká na stažení", "Dostupné offline", "Stahování pozastaveno", "Stahování není dostupné", "Odebírání…", "Odebrat staženou offline kopii?", "Jiné sbírky si mohou kopii ponechat. Soubor na serveru se nesmaže")
        AppLanguage.Danish -> OfflineTrackCopy("Offlinemusik", "Venter på download", "Tilgængelig offline", "Download sat på pause", "Download er ikke tilgængelig", "Fjerner…", "Fjern offlinedownload?", "Andre samlinger kan beholde kopien. Filen på serveren slettes ikke")
        AppLanguage.Dutch -> OfflineTrackCopy("Offline muziek", "Wacht op downloaden", "Offline beschikbaar", "Download gepauzeerd", "Download niet beschikbaar", "Verwijderen…", "Offline download verwijderen?", "Andere verzamelingen kunnen de kopie behouden. Het bestand op de server wordt niet verwijderd")
        AppLanguage.Bengali -> OfflineTrackCopy("অফলাইন সঙ্গীত", "ডাউনলোডের অপেক্ষায়", "অফলাইনে উপলভ্য", "ডাউনলোড বিরতিতে আছে", "ডাউনলোড উপলভ্য নয়", "সরানো হচ্ছে…", "অফলাইন ডাউনলোড সরাবেন?", "অন্য সংগ্রহে কপিটি থাকতে পারে। সার্ভারের ফাইল মুছে যাবে না")
        AppLanguage.Estonian -> OfflineTrackCopy("Võrguühenduseta muusika", "Ootab allalaadimist", "Saadaval võrguühenduseta", "Allalaadimine peatatud", "Allalaadimine pole saadaval", "Eemaldamine…", "Kas eemaldada võrguühenduseta allalaadimine?", "Teised kogud võivad koopia säilitada. Serveris olevat faili ei kustutata")
        AppLanguage.French -> OfflineTrackCopy("Musique hors ligne", "En attente de téléchargement", "Disponible hors ligne", "Téléchargement en pause", "Téléchargement indisponible", "Suppression…", "Supprimer le téléchargement hors ligne ?", "D'autres collections peuvent conserver la copie. Le fichier sur le serveur n'est pas supprimé")
        AppLanguage.German -> OfflineTrackCopy("Offline-Musik", "Wartet auf Download", "Offline verfügbar", "Download pausiert", "Download nicht verfügbar", "Wird entfernt…", "Offline-Download entfernen?", "Andere Sammlungen können die Kopie behalten. Die Datei auf dem Server wird nicht gelöscht")
        AppLanguage.Greek -> OfflineTrackCopy("Μουσική εκτός σύνδεσης", "Αναμονή λήψης", "Διαθέσιμο εκτός σύνδεσης", "Η λήψη τέθηκε σε παύση", "Η λήψη δεν είναι διαθέσιμη", "Αφαίρεση…", "Αφαίρεση λήψης εκτός σύνδεσης;", "Άλλες συλλογές μπορεί να διατηρήσουν το αντίγραφο. Το αρχείο στον διακομιστή δεν διαγράφεται")
        AppLanguage.Hindi -> OfflineTrackCopy("ऑफ़लाइन संगीत", "डाउनलोड की प्रतीक्षा में", "ऑफ़लाइन उपलब्ध", "डाउनलोड रोका गया", "डाउनलोड उपलब्ध नहीं है", "हटाया जा रहा है…", "ऑफ़लाइन डाउनलोड हटाएं?", "अन्य संग्रह यह प्रति रख सकते हैं। सर्वर की फ़ाइल नहीं हटेगी")
        AppLanguage.Hungarian -> OfflineTrackCopy("Offline zene", "Letöltésre vár", "Offline elérhető", "Letöltés szüneteltetve", "A letöltés nem érhető el", "Eltávolítás…", "Eltávolítod az offline letöltést?", "Más gyűjtemények megtarthatják a másolatot. A kiszolgálón lévő fájl nem törlődik")
        AppLanguage.Italian -> OfflineTrackCopy("Musica offline", "In attesa del download", "Disponibile offline", "Download in pausa", "Download non disponibile", "Rimozione…", "Rimuovere il download offline?", "Altre raccolte potrebbero conservare la copia. Il file sul server non viene eliminato")
        AppLanguage.Japanese -> OfflineTrackCopy("オフライン音楽", "ダウンロード待機中", "オフラインで利用可能", "ダウンロードを一時停止中", "ダウンロードできません", "削除中…", "オフラインのダウンロードを削除しますか？", "他のコレクションにはコピーが残る場合があります。サーバー上のファイルは削除されません")
        AppLanguage.Korean -> OfflineTrackCopy("오프라인 음악", "다운로드 대기 중", "오프라인에서 사용 가능", "다운로드 일시중지됨", "다운로드할 수 없음", "제거 중…", "오프라인 다운로드를 제거할까요?", "다른 컬렉션에 사본이 남을 수 있습니다. 서버 파일은 삭제되지 않습니다")
        AppLanguage.Latvian -> OfflineTrackCopy("Bezsaistes mūzika", "Gaida lejupielādi", "Pieejams bezsaistē", "Lejupielāde apturēta", "Lejupielāde nav pieejama", "Noņem…", "Noņemt bezsaistes lejupielādi?", "Citas kolekcijas var saglabāt kopiju. Fails serverī netiek dzēsts")
        AppLanguage.Lithuanian -> OfflineTrackCopy("Muzika be ryšio", "Laukiama atsisiuntimo", "Pasiekiama be ryšio", "Atsisiuntimas pristabdytas", "Atsisiuntimas negalimas", "Šalinama…", "Pašalinti atsisiuntimą klausymui be ryšio?", "Kiti rinkiniai gali išsaugoti kopiją. Failas serveryje neištrinamas")
        AppLanguage.Malay -> OfflineTrackCopy("Muzik luar talian", "Menunggu muat turun", "Tersedia di luar talian", "Muat turun dijeda", "Muat turun tidak tersedia", "Mengalih keluar…", "Alih keluar muat turun luar talian?", "Koleksi lain mungkin menyimpan salinan ini. Fail pada pelayan tidak dipadamkan")
        AppLanguage.Macedonian -> OfflineTrackCopy("Музика без интернет", "Се чека преземање", "Достапно без интернет", "Преземањето е паузирано", "Преземањето не е достапно", "Се отстранува…", "Да се отстрани преземањето за слушање без интернет?", "Други збирки може да ја задржат копијата. Датотеката на серверот не се брише")
        AppLanguage.Norwegian -> OfflineTrackCopy("Musikk uten nett", "Venter på nedlasting", "Tilgjengelig uten nett", "Nedlasting satt på pause", "Nedlasting er ikke tilgjengelig", "Fjerner…", "Fjern nedlastingen for bruk uten nett?", "Andre samlinger kan beholde kopien. Filen på serveren slettes ikke")
        AppLanguage.Polish -> OfflineTrackCopy("Muzyka offline", "Oczekiwanie na pobranie", "Dostępne offline", "Pobieranie wstrzymane", "Pobieranie jest niedostępne", "Usuwanie…", "Usunąć pobraną kopię offline?", "Inne kolekcje mogą zachować tę kopię. Plik na serwerze nie zostanie usunięty")
        AppLanguage.Portuguese -> OfflineTrackCopy("Música offline", "A aguardar transferência", "Disponível offline", "Transferência em pausa", "Transferência indisponível", "A remover…", "Remover a transferência offline?", "Outras coleções podem manter a cópia. O ficheiro no servidor não é eliminado")
        AppLanguage.Russian -> OfflineTrackCopy("Музыка офлайн", "Ожидание загрузки", "Доступно офлайн", "Загрузка приостановлена", "Загрузка недоступна", "Удаление…", "Удалить офлайн-загрузку?", "Другие коллекции могут сохранить копию. Файл на сервере не удаляется")
        AppLanguage.Slovak -> OfflineTrackCopy("Hudba offline", "Čaká na stiahnutie", "Dostupné offline", "Sťahovanie pozastavené", "Sťahovanie nie je dostupné", "Odstraňovanie…", "Odstrániť stiahnutú offline kópiu?", "Iné zbierky si môžu kópiu ponechať. Súbor na serveri sa neodstráni")
        AppLanguage.Serbian -> OfflineTrackCopy("Музика ван мреже", "Чека преузимање", "Доступно ван мреже", "Преузимање је паузирано", "Преузимање није доступно", "Уклањање…", "Уклонити преузимање за слушање ван мреже?", "Друге колекције могу задржати копију. Датотека на серверу се не брише")
        AppLanguage.Spanish -> OfflineTrackCopy("Música sin conexión", "En espera de descarga", "Disponible sin conexión", "Descarga en pausa", "Descarga no disponible", "Eliminando…", "¿Quitar la descarga sin conexión?", "Otras colecciones pueden conservar la copia. El archivo del servidor no se elimina")
        AppLanguage.Swedish -> OfflineTrackCopy("Offlinemusik", "Väntar på nedladdning", "Tillgänglig offline", "Nedladdningen är pausad", "Nedladdning är inte tillgänglig", "Tar bort…", "Ta bort offlinenedladdningen?", "Andra samlingar kan behålla kopian. Filen på servern raderas inte")
        AppLanguage.Thai -> OfflineTrackCopy("เพลงออฟไลน์", "กำลังรอดาวน์โหลด", "ใช้งานแบบออฟไลน์ได้", "หยุดดาวน์โหลดชั่วคราว", "ดาวน์โหลดไม่ได้", "กำลังนำออก…", "นำรายการดาวน์โหลดออฟไลน์ออกหรือไม่", "คอลเล็กชันอื่นอาจเก็บสำเนานี้ไว้ ไฟล์บนเซิร์ฟเวอร์จะไม่ถูกลบ")
        AppLanguage.Ukrainian -> OfflineTrackCopy("Музика офлайн", "Очікування завантаження", "Доступно офлайн", "Завантаження призупинено", "Завантаження недоступне", "Видалення…", "Видалити офлайн-завантаження?", "Інші колекції можуть зберегти копію. Файл на сервері не видаляється")
        AppLanguage.Urdu -> OfflineTrackCopy("آف لائن موسیقی", "ڈاؤن لوڈ کا انتظار ہے", "آف لائن دستیاب", "ڈاؤن لوڈ موقوف ہے", "ڈاؤن لوڈ دستیاب نہیں", "ہٹایا جا رہا ہے…", "آف لائن ڈاؤن لوڈ ہٹائیں؟", "دوسرے مجموعے یہ نقل رکھ سکتے ہیں۔ سرور کی فائل حذف نہیں ہوگی")
    }
}

internal fun offlineTrackCopy(language: AppLanguage): OfflineTrackCopy = offlineTrackCopyProvider(language)

private val offlineDownloadActionLabelProvider: (AppLanguage) -> String = { language ->
    when (language) {
        AppLanguage.Albanian -> "Shkarko"
        AppLanguage.Bosnian -> "Preuzmi"
        AppLanguage.Bulgarian -> "Изтегли"
        AppLanguage.Catalan -> "Baixa"
        AppLanguage.Finnish -> "Lataa"
        AppLanguage.Romanian -> "Descarcă"
        AppLanguage.Slovenian -> "Prenesi"
        AppLanguage.Indonesian -> "Unduh"
        AppLanguage.Punjabi -> "ਡਾਊਨਲੋਡ ਕਰੋ"
        AppLanguage.English -> "Download"
        AppLanguage.ChineseSimplified -> "下载"
        AppLanguage.Croatian -> "Preuzmi"
        AppLanguage.Czech -> "Stáhnout"
        AppLanguage.Danish -> "Download"
        AppLanguage.Dutch -> "Downloaden"
        AppLanguage.Bengali -> "ডাউনলোড করুন"
        AppLanguage.Estonian -> "Laadi alla"
        AppLanguage.French -> "Télécharger"
        AppLanguage.German -> "Herunterladen"
        AppLanguage.Greek -> "Λήψη"
        AppLanguage.Hindi -> "डाउनलोड करें"
        AppLanguage.Hungarian -> "Letöltés"
        AppLanguage.Italian -> "Scarica"
        AppLanguage.Japanese -> "ダウンロード"
        AppLanguage.Korean -> "다운로드"
        AppLanguage.Latvian -> "Lejupielādēt"
        AppLanguage.Lithuanian -> "Atsisiųsti"
        AppLanguage.Malay -> "Muat turun"
        AppLanguage.Macedonian -> "Преземи"
        AppLanguage.Norwegian -> "Last ned"
        AppLanguage.Polish -> "Pobierz"
        AppLanguage.Portuguese -> "Transferir"
        AppLanguage.Russian -> "Скачать"
        AppLanguage.Slovak -> "Stiahnuť"
        AppLanguage.Serbian -> "Преузми"
        AppLanguage.Spanish -> "Descargar"
        AppLanguage.Swedish -> "Ladda ned"
        AppLanguage.Thai -> "ดาวน์โหลด"
        AppLanguage.Ukrainian -> "Завантажити"
        AppLanguage.Urdu -> "ڈاؤن لوڈ کریں"
    }
}

internal fun offlineDownloadActionLabel(language: AppLanguage): String = offlineDownloadActionLabelProvider(language)

private val offlineSourceRemovalNoticeProvider: (AppLanguage) -> String = { language ->
    when (language) {
        AppLanguage.English -> "Offline downloads for this source will also be removed"
        AppLanguage.Albanian -> "Shkarkimet jashtë linje për këtë burim do të hiqen gjithashtu"
        AppLanguage.Bosnian -> "Uklonit će se i preuzimanja za rad van mreže s ovog izvora"
        AppLanguage.Bulgarian -> "Офлайн изтеглянията за този източник също ще бъдат премахнати"
        AppLanguage.Catalan -> "També s'eliminaran les baixades sense connexió d'aquesta font"
        AppLanguage.Finnish -> "Myös tämän lähteen offline-lataukset poistetaan"
        AppLanguage.Romanian -> "Vor fi eliminate și descărcările offline pentru această sursă"
        AppLanguage.Slovenian -> "Odstranjeni bodo tudi prenosi tega vira za poslušanje brez povezave"
        AppLanguage.Indonesian -> "Unduhan offline untuk sumber ini juga akan dihapus"
        AppLanguage.Punjabi -> "ਇਸ ਸਰੋਤ ਦੇ ਆਫਲਾਈਨ ਡਾਊਨਲੋਡ ਵੀ ਹਟਾ ਦਿੱਤੇ ਜਾਣਗੇ"
        AppLanguage.ChineseSimplified -> "此来源的离线下载也会被移除"
        AppLanguage.Croatian -> "Uklonit će se i izvanmrežna preuzimanja iz ovog izvora"
        AppLanguage.Czech -> "Odstraní se také offline stažené soubory z tohoto zdroje"
        AppLanguage.Danish -> "Offlinedownloads fra denne kilde fjernes også"
        AppLanguage.Dutch -> "Offline downloads van deze bron worden ook verwijderd"
        AppLanguage.Bengali -> "এই উৎসের অফলাইন ডাউনলোডগুলোও সরানো হবে"
        AppLanguage.Estonian -> "Samuti eemaldatakse selle allika võrguühenduseta allalaadimised"
        AppLanguage.French -> "Les téléchargements hors ligne de cette source seront aussi supprimés"
        AppLanguage.German -> "Offline-Downloads dieser Quelle werden ebenfalls entfernt"
        AppLanguage.Greek -> "Θα αφαιρεθούν επίσης οι λήψεις εκτός σύνδεσης από αυτήν την πηγή"
        AppLanguage.Hindi -> "इस स्रोत के ऑफ़लाइन डाउनलोड भी हटा दिए जाएंगे"
        AppLanguage.Hungarian -> "A forrás offline letöltései is el lesznek távolítva"
        AppLanguage.Italian -> "Anche i download offline di questa sorgente verranno rimossi"
        AppLanguage.Japanese -> "このソースのオフラインダウンロードも削除されます"
        AppLanguage.Korean -> "이 소스의 오프라인 다운로드도 제거됩니다"
        AppLanguage.Latvian -> "Tiks noņemtas arī šī avota bezsaistes lejupielādes"
        AppLanguage.Lithuanian -> "Taip pat bus pašalinti šio šaltinio atsisiuntimai klausymui be ryšio"
        AppLanguage.Malay -> "Muat turun luar talian untuk sumber ini juga akan dialih keluar"
        AppLanguage.Macedonian -> "Ќе се отстранат и преземањата без интернет од овој извор"
        AppLanguage.Norwegian -> "Nedlastinger fra denne kilden for bruk uten nett blir også fjernet"
        AppLanguage.Polish -> "Pobrane kopie offline z tego źródła również zostaną usunięte"
        AppLanguage.Portuguese -> "As transferências offline desta fonte também serão removidas"
        AppLanguage.Russian -> "Офлайн-загрузки из этого источника также будут удалены"
        AppLanguage.Slovak -> "Odstránia sa aj offline stiahnuté súbory z tohto zdroja"
        AppLanguage.Serbian -> "Биће уклоњена и преузимања за слушање ван мреже са овог извора"
        AppLanguage.Spanish -> "También se quitarán las descargas sin conexión de esta fuente"
        AppLanguage.Swedish -> "Offlinenedladdningar från den här källan tas också bort"
        AppLanguage.Thai -> "รายการดาวน์โหลดออฟไลน์จากแหล่งนี้จะถูกนำออกด้วย"
        AppLanguage.Ukrainian -> "Офлайн-завантаження з цього джерела також буде видалено"
        AppLanguage.Urdu -> "اس ماخذ کے آف لائن ڈاؤن لوڈ بھی ہٹا دیے جائیں گے"
    }
}

internal fun offlineSourceRemovalNotice(language: AppLanguage): String = offlineSourceRemovalNoticeProvider(language)

internal data class OfflineFailureCopy(val unverifiable: String, val storage: String, val corrupt: String)

private val offlineFailureCopyProvider: (AppLanguage) -> OfflineFailureCopy = { language ->
    when (language) {
        AppLanguage.English -> OfflineFailureCopy("Server cannot verify this download", "Not enough storage", "Offline copy is missing or damaged")
        AppLanguage.Albanian -> OfflineFailureCopy("Serveri nuk mund ta verifikojë këtë shkarkim", "Nuk ka hapësirë të mjaftueshme", "Kopja jashtë linje mungon ose është dëmtuar")
        AppLanguage.Bosnian -> OfflineFailureCopy("Server ne može provjeriti ovo preuzimanje", "Nema dovoljno prostora", "Kopija za rad van mreže nedostaje ili je oštećena")
        AppLanguage.Bulgarian -> OfflineFailureCopy("Сървърът не може да провери това изтегляне", "Няма достатъчно място", "Офлайн копието липсва или е повредено")
        AppLanguage.Catalan -> OfflineFailureCopy("El servidor no pot verificar aquesta baixada", "No hi ha prou espai", "La còpia sense connexió falta o està malmesa")
        AppLanguage.Finnish -> OfflineFailureCopy("Palvelin ei voi vahvistaa tätä latausta", "Tallennustila ei riitä", "Offline-kopio puuttuu tai on vioittunut")
        AppLanguage.Romanian -> OfflineFailureCopy("Serverul nu poate verifica această descărcare", "Nu există suficient spațiu", "Copia offline lipsește sau este deteriorată")
        AppLanguage.Slovenian -> OfflineFailureCopy("Strežnik ne more preveriti tega prenosa", "Ni dovolj prostora", "Kopija brez povezave manjka ali je poškodovana")
        AppLanguage.Indonesian -> OfflineFailureCopy("Server tidak dapat memverifikasi unduhan ini", "Ruang penyimpanan tidak cukup", "Salinan offline hilang atau rusak")
        AppLanguage.Punjabi -> OfflineFailureCopy("ਸਰਵਰ ਇਸ ਡਾਊਨਲੋਡ ਦੀ ਪੁਸ਼ਟੀ ਨਹੀਂ ਕਰ ਸਕਦਾ", "ਸਟੋਰੇਜ ਵਿੱਚ ਕਾਫ਼ੀ ਥਾਂ ਨਹੀਂ", "ਆਫਲਾਈਨ ਕਾਪੀ ਗੁੰਮ ਹੈ ਜਾਂ ਖਰਾਬ ਹੈ")
        AppLanguage.ChineseSimplified -> OfflineFailureCopy("服务器无法验证此下载", "存储空间不足", "离线副本丢失或已损坏")
        AppLanguage.Croatian -> OfflineFailureCopy("Poslužitelj ne može provjeriti ovo preuzimanje", "Nema dovoljno prostora", "Izvanmrežna kopija nedostaje ili je oštećena")
        AppLanguage.Czech -> OfflineFailureCopy("Server nemůže toto stažení ověřit", "Nedostatek úložného prostoru", "Offline kopie chybí nebo je poškozená")
        AppLanguage.Danish -> OfflineFailureCopy("Serveren kan ikke bekræfte denne download", "Ikke nok lagerplads", "Offlinekopien mangler eller er beskadiget")
        AppLanguage.Dutch -> OfflineFailureCopy("De server kan deze download niet verifiëren", "Onvoldoende opslagruimte", "De offline kopie ontbreekt of is beschadigd")
        AppLanguage.Bengali -> OfflineFailureCopy("সার্ভার এই ডাউনলোড যাচাই করতে পারছে না", "পর্যাপ্ত স্টোরেজ নেই", "অফলাইন কপিটি অনুপস্থিত বা ক্ষতিগ্রস্ত")
        AppLanguage.Estonian -> OfflineFailureCopy("Server ei saa seda allalaadimist kontrollida", "Salvestusruumi pole piisavalt", "Võrguühenduseta koopia puudub või on kahjustatud")
        AppLanguage.French -> OfflineFailureCopy("Le serveur ne peut pas vérifier ce téléchargement", "Espace de stockage insuffisant", "La copie hors ligne est absente ou endommagée")
        AppLanguage.German -> OfflineFailureCopy("Der Server kann diesen Download nicht überprüfen", "Nicht genügend Speicherplatz", "Die Offline-Kopie fehlt oder ist beschädigt")
        AppLanguage.Greek -> OfflineFailureCopy("Ο διακομιστής δεν μπορεί να επαληθεύσει αυτήν τη λήψη", "Δεν υπάρχει αρκετός χώρος", "Το αντίγραφο εκτός σύνδεσης λείπει ή είναι κατεστραμμένο")
        AppLanguage.Hindi -> OfflineFailureCopy("सर्वर इस डाउनलोड की पुष्टि नहीं कर सकता", "स्टोरेज में पर्याप्त जगह नहीं है", "ऑफ़लाइन प्रति गायब है या खराब है")
        AppLanguage.Hungarian -> OfflineFailureCopy("A kiszolgáló nem tudja ellenőrizni ezt a letöltést", "Nincs elég tárhely", "Az offline másolat hiányzik vagy sérült")
        AppLanguage.Italian -> OfflineFailureCopy("Il server non può verificare questo download", "Spazio di archiviazione insufficiente", "La copia offline è mancante o danneggiata")
        AppLanguage.Japanese -> OfflineFailureCopy("サーバーでこのダウンロードを検証できません", "ストレージの空き容量が不足しています", "オフラインのコピーがないか破損しています")
        AppLanguage.Korean -> OfflineFailureCopy("서버에서 이 다운로드를 확인할 수 없습니다", "저장 공간이 부족합니다", "오프라인 사본이 없거나 손상되었습니다")
        AppLanguage.Latvian -> OfflineFailureCopy("Serveris nevar pārbaudīt šo lejupielādi", "Nepietiek krātuves vietas", "Bezsaistes kopija trūkst vai ir bojāta")
        AppLanguage.Lithuanian -> OfflineFailureCopy("Serveris negali patikrinti šio atsisiuntimo", "Nepakanka vietos saugykloje", "Kopijos be ryšio nėra arba ji sugadinta")
        AppLanguage.Malay -> OfflineFailureCopy("Pelayan tidak dapat mengesahkan muat turun ini", "Ruang storan tidak mencukupi", "Salinan luar talian tiada atau rosak")
        AppLanguage.Macedonian -> OfflineFailureCopy("Серверот не може да го потврди ова преземање", "Нема доволно простор", "Копијата без интернет недостасува или е оштетена")
        AppLanguage.Norwegian -> OfflineFailureCopy("Serveren kan ikke bekrefte denne nedlastingen", "Ikke nok lagringsplass", "Kopien for bruk uten nett mangler eller er skadet")
        AppLanguage.Polish -> OfflineFailureCopy("Serwer nie może zweryfikować tego pobrania", "Brak wystarczającej ilości miejsca", "Kopia offline nie istnieje lub jest uszkodzona")
        AppLanguage.Portuguese -> OfflineFailureCopy("O servidor não consegue verificar esta transferência", "Espaço de armazenamento insuficiente", "A cópia offline está em falta ou danificada")
        AppLanguage.Russian -> OfflineFailureCopy("Сервер не может проверить эту загрузку", "Недостаточно места в хранилище", "Офлайн-копия отсутствует или повреждена")
        AppLanguage.Slovak -> OfflineFailureCopy("Server nemôže overiť toto stiahnutie", "Nedostatok úložného priestoru", "Offline kópia chýba alebo je poškodená")
        AppLanguage.Serbian -> OfflineFailureCopy("Сервер не може да провери ово преузимање", "Нема довољно простора", "Копија ван мреже недостаје или је оштећена")
        AppLanguage.Spanish -> OfflineFailureCopy("El servidor no puede verificar esta descarga", "No hay suficiente espacio", "La copia sin conexión falta o está dañada")
        AppLanguage.Swedish -> OfflineFailureCopy("Servern kan inte verifiera nedladdningen", "Inte tillräckligt med lagringsutrymme", "Offlinekopian saknas eller är skadad")
        AppLanguage.Thai -> OfflineFailureCopy("เซิร์ฟเวอร์ตรวจสอบการดาวน์โหลดนี้ไม่ได้", "พื้นที่จัดเก็บไม่เพียงพอ", "สำเนาออฟไลน์หายไปหรือเสียหาย")
        AppLanguage.Ukrainian -> OfflineFailureCopy("Сервер не може перевірити це завантаження", "Недостатньо місця в сховищі", "Офлайн-копія відсутня або пошкоджена")
        AppLanguage.Urdu -> OfflineFailureCopy("سرور اس ڈاؤن لوڈ کی تصدیق نہیں کر سکتا", "اسٹوریج میں کافی جگہ نہیں", "آف لائن نقل موجود نہیں یا خراب ہے")
    }
}

internal fun offlineFailureCopy(language: AppLanguage): OfflineFailureCopy = offlineFailureCopyProvider(language)
