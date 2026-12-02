package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage

internal data class UpscalerCopy(
    val title: String = "Audio upscaler",
    val enabled: String = "Enable upscaling",
    val subtitle: String = "Filtered sample-rate conversion during playback",
    val off: String = "Off",
    val multiplier: String = "Upsampling factor",
    val precision: String = "High precision filter",
    val precisionSubtitle: String = "A sharper filter with higher battery use. Balanced filtering is used when off",
    val headroom: String = "Headroom",
    val headroomSubtitle: String = "Lower the level before output to leave room for peaks created by interpolation",
    val explanation: String = "Upsampling preserves pitch, duration and audio channels. It cannot restore detail lost during compression; the highest supported factor is used, up to 384 kHz, otherwise the original rate is kept; Android may resample again for your output, and enabling this uses software processing instead of direct or offloaded playback",
)

internal data class UpscalerStateCopy(val enabled: String, val disabled: String)

private val upscalerAppliedFactorCopyByLanguage = AppLanguage.entries.associateWith { language ->
    when (language) {
        AppLanguage.Albanian -> "Faktori i zbatuar"
        AppLanguage.Bengali -> "প্রয়োগ করা গুণক"
        AppLanguage.Bosnian -> "Primijenjeni faktor"
        AppLanguage.Bulgarian -> "Приложен коефициент"
        AppLanguage.Catalan -> "Factor aplicat"
        AppLanguage.ChineseSimplified -> "实际应用的倍数"
        AppLanguage.Croatian -> "Primijenjeni faktor"
        AppLanguage.Czech -> "Použitý násobek"
        AppLanguage.Danish -> "Anvendt faktor"
        AppLanguage.Dutch -> "Toegepaste factor"
        AppLanguage.English -> "Applied factor"
        AppLanguage.Estonian -> "Rakendatud kordaja"
        AppLanguage.Finnish -> "Käytetty kerroin"
        AppLanguage.French -> "Facteur appliqué"
        AppLanguage.German -> "Angewendeter Faktor"
        AppLanguage.Greek -> "Συντελεστής που εφαρμόζεται"
        AppLanguage.Hindi -> "लागू गुणक"
        AppLanguage.Hungarian -> "Alkalmazott szorzó"
        AppLanguage.Indonesian -> "Faktor yang diterapkan"
        AppLanguage.Italian -> "Fattore applicato"
        AppLanguage.Japanese -> "適用中の倍率"
        AppLanguage.Korean -> "적용된 배율"
        AppLanguage.Latvian -> "Piemērotais koeficients"
        AppLanguage.Lithuanian -> "Taikomas daugiklis"
        AppLanguage.Macedonian -> "Применет фактор"
        AppLanguage.Malay -> "Faktor yang digunakan"
        AppLanguage.Norwegian -> "Anvendt faktor"
        AppLanguage.Polish -> "Zastosowany mnożnik"
        AppLanguage.Portuguese -> "Fator aplicado"
        AppLanguage.Punjabi -> "ਲਾਗੂ ਕੀਤਾ ਗੁਣਕ"
        AppLanguage.Romanian -> "Factor aplicat"
        AppLanguage.Russian -> "Применённый множитель"
        AppLanguage.Serbian -> "Примењени фактор"
        AppLanguage.Slovak -> "Použitý násobok"
        AppLanguage.Slovenian -> "Uporabljeni faktor"
        AppLanguage.Spanish -> "Factor aplicado"
        AppLanguage.Swedish -> "Tillämpad faktor"
        AppLanguage.Thai -> "ตัวคูณที่ใช้"
        AppLanguage.Ukrainian -> "Застосований множник"
        AppLanguage.Urdu -> "لاگو کردہ ضرب"
    }
}

internal fun upscalerAppliedFactorCopy(language: AppLanguage): String = upscalerAppliedFactorCopyByLanguage.getValue(language)

private val upscalerOutputErrorCopyByLanguage = AppLanguage.entries.associateWith { language ->
    when (language) {
        AppLanguage.Albanian -> "Rritja e frekuencës nuk është e disponueshme pas një gabimi të daljes audio"
        AppLanguage.Bengali -> "অডিও আউটপুটে ত্রুটির পর আপস্যাম্পলিং উপলব্ধ নয়"
        AppLanguage.Bosnian -> "Povećanje frekvencije nije dostupno nakon greške audio izlaza"
        AppLanguage.Bulgarian -> "Повишаването на честотата не е достъпно след грешка в аудио изхода"
        AppLanguage.Catalan -> "El sobremostreig no està disponible després d'un error de sortida d'àudio"
        AppLanguage.ChineseSimplified -> "音频输出出错后无法进行升采样"
        AppLanguage.Croatian -> "Povećanje frekvencije nije dostupno nakon pogreške audio izlaza"
        AppLanguage.Czech -> "Převzorkování není po chybě zvukového výstupu dostupné"
        AppLanguage.Danish -> "Opsampling er ikke tilgængelig efter en fejl i lydoutputtet"
        AppLanguage.Dutch -> "Upsampling is niet beschikbaar na een fout in de audio-uitvoer"
        AppLanguage.English -> "Upsampling is unavailable after an audio output error"
        AppLanguage.Estonian -> "Ülesdiskreetimine pole pärast heliväljundi viga saadaval"
        AppLanguage.Finnish -> "Ylinäytteistys ei ole käytettävissä äänilähdön virheen jälkeen"
        AppLanguage.French -> "Le suréchantillonnage est indisponible après une erreur de sortie audio"
        AppLanguage.German -> "Upsampling ist nach einem Audioausgabefehler nicht verfügbar"
        AppLanguage.Greek -> "Η υπερδειγματοληψία δεν είναι διαθέσιμη μετά από σφάλμα εξόδου ήχου"
        AppLanguage.Hindi -> "ऑडियो आउटपुट त्रुटि के बाद अपसैंपलिंग उपलब्ध नहीं है"
        AppLanguage.Hungarian -> "A felmintavételezés hangkimeneti hiba után nem érhető el"
        AppLanguage.Indonesian -> "Upsampling tidak tersedia setelah kesalahan output audio"
        AppLanguage.Italian -> "Il sovracampionamento non è disponibile dopo un errore dell'uscita audio"
        AppLanguage.Japanese -> "音声出力エラーのためアップサンプリングを利用できません"
        AppLanguage.Korean -> "오디오 출력 오류로 업샘플링을 사용할 수 없습니다"
        AppLanguage.Latvian -> "Pēc audio izvades kļūdas diskretizācijas frekvences palielināšana nav pieejama"
        AppLanguage.Lithuanian -> "Po garso išvesties klaidos diskretizavimo dažnio didinimas nepasiekiamas"
        AppLanguage.Macedonian -> "Зголемувањето на фреквенцијата не е достапно по грешка на аудио излезот"
        AppLanguage.Malay -> "Peningkatan kadar sampel tidak tersedia selepas ralat output audio"
        AppLanguage.Norwegian -> "Oppsampling er ikke tilgjengelig etter en lydutgangsfeil"
        AppLanguage.Polish -> "Upsampling jest niedostępny po błędzie wyjścia audio"
        AppLanguage.Portuguese -> "A sobreamostragem não está disponível após um erro de saída de áudio"
        AppLanguage.Punjabi -> "ਆਡੀਓ ਆਉਟਪੁੱਟ ਗਲਤੀ ਤੋਂ ਬਾਅਦ ਅਪਸੈਂਪਲਿੰਗ ਉਪਲਬਧ ਨਹੀਂ ਹੈ"
        AppLanguage.Romanian -> "Supraeșantionarea nu este disponibilă după o eroare a ieșirii audio"
        AppLanguage.Russian -> "Повышение частоты дискретизации недоступно после ошибки аудиовыхода"
        AppLanguage.Serbian -> "Повећање фреквенције није доступно након грешке аудио излаза"
        AppLanguage.Slovak -> "Prevzorkovanie nie je po chybe zvukového výstupu dostupné"
        AppLanguage.Slovenian -> "Povišanje frekvence vzorčenja po napaki zvočnega izhoda ni na voljo"
        AppLanguage.Spanish -> "El sobremuestreo no está disponible tras un error de salida de audio"
        AppLanguage.Swedish -> "Uppsampling är inte tillgänglig efter ett ljudutgångsfel"
        AppLanguage.Thai -> "ไม่สามารถเพิ่มอัตราสุ่มได้หลังจากเกิดข้อผิดพลาดเอาต์พุตเสียง"
        AppLanguage.Ukrainian -> "Підвищення частоти дискретизації недоступне після помилки аудіовиходу"
        AppLanguage.Urdu -> "آڈیو آؤٹ پٹ کی خرابی کے بعد اپ سیمپلنگ دستیاب نہیں ہے"
    }
}

internal fun upscalerOutputErrorCopy(language: AppLanguage): String = upscalerOutputErrorCopyByLanguage.getValue(language)

private val upscalerStateCopyByLanguage = AppLanguage.entries.associateWith { language ->
    when (language) {
        AppLanguage.Albanian -> UpscalerStateCopy("Aktivizuar", "Çaktivizuar")
        AppLanguage.Bengali -> UpscalerStateCopy("সক্রিয়", "নিষ্ক্রিয়")
        AppLanguage.Bosnian -> UpscalerStateCopy("Omogućeno", "Onemogućeno")
        AppLanguage.Bulgarian -> UpscalerStateCopy("Включено", "Изключено")
        AppLanguage.Catalan -> UpscalerStateCopy("Activat", "Desactivat")
        AppLanguage.ChineseSimplified -> UpscalerStateCopy("已启用", "已停用")
        AppLanguage.Croatian -> UpscalerStateCopy("Omogućeno", "Onemogućeno")
        AppLanguage.Czech -> UpscalerStateCopy("Zapnuto", "Vypnuto")
        AppLanguage.Danish -> UpscalerStateCopy("Aktiveret", "Deaktiveret")
        AppLanguage.Dutch -> UpscalerStateCopy("Ingeschakeld", "Uitgeschakeld")
        AppLanguage.English -> UpscalerStateCopy("Enabled", "Disabled")
        AppLanguage.Estonian -> UpscalerStateCopy("Lubatud", "Keelatud")
        AppLanguage.Finnish -> UpscalerStateCopy("Käytössä", "Ei käytössä")
        AppLanguage.French -> UpscalerStateCopy("Activé", "Désactivé")
        AppLanguage.German -> UpscalerStateCopy("Aktiviert", "Deaktiviert")
        AppLanguage.Greek -> UpscalerStateCopy("Ενεργό", "Ανενεργό")
        AppLanguage.Hindi -> UpscalerStateCopy("चालू", "बंद")
        AppLanguage.Hungarian -> UpscalerStateCopy("Bekapcsolva", "Kikapcsolva")
        AppLanguage.Indonesian -> UpscalerStateCopy("Aktif", "Nonaktif")
        AppLanguage.Italian -> UpscalerStateCopy("Attivo", "Disattivato")
        AppLanguage.Japanese -> UpscalerStateCopy("有効", "無効")
        AppLanguage.Korean -> UpscalerStateCopy("사용", "사용 안 함")
        AppLanguage.Latvian -> UpscalerStateCopy("Ieslēgts", "Izslēgts")
        AppLanguage.Lithuanian -> UpscalerStateCopy("Įjungta", "Išjungta")
        AppLanguage.Macedonian -> UpscalerStateCopy("Овозможено", "Оневозможено")
        AppLanguage.Malay -> UpscalerStateCopy("Diaktifkan", "Dilumpuhkan")
        AppLanguage.Norwegian -> UpscalerStateCopy("Aktivert", "Deaktivert")
        AppLanguage.Polish -> UpscalerStateCopy("Włączony", "Wyłączony")
        AppLanguage.Portuguese -> UpscalerStateCopy("Ativado", "Desativado")
        AppLanguage.Punjabi -> UpscalerStateCopy("ਚਾਲੂ", "ਬੰਦ")
        AppLanguage.Romanian -> UpscalerStateCopy("Activat", "Dezactivat")
        AppLanguage.Russian -> UpscalerStateCopy("Включено", "Выключено")
        AppLanguage.Serbian -> UpscalerStateCopy("Омогућено", "Онемогућено")
        AppLanguage.Slovak -> UpscalerStateCopy("Zapnuté", "Vypnuté")
        AppLanguage.Slovenian -> UpscalerStateCopy("Omogočeno", "Onemogočeno")
        AppLanguage.Spanish -> UpscalerStateCopy("Activado", "Desactivado")
        AppLanguage.Swedish -> UpscalerStateCopy("Aktiverad", "Inaktiverad")
        AppLanguage.Thai -> UpscalerStateCopy("เปิดใช้งาน", "ปิดใช้งาน")
        AppLanguage.Ukrainian -> UpscalerStateCopy("Увімкнено", "Вимкнено")
        AppLanguage.Urdu -> UpscalerStateCopy("فعال", "غیر فعال")
    }
}

internal fun upscalerStateCopy(language: AppLanguage): UpscalerStateCopy = upscalerStateCopyByLanguage.getValue(language)

internal fun upscalerCopy(language: AppLanguage): UpscalerCopy = when (language) {
    AppLanguage.Albanian -> AlbanianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Bengali -> BengaliTranslations.upscaler_upscalerCopy_1
    AppLanguage.Hindi -> HindiTranslations.upscaler_upscalerCopy_1
    AppLanguage.Malay -> MalayTranslations.upscaler_upscalerCopy_1
    AppLanguage.Thai -> ThaiTranslations.upscaler_upscalerCopy_1
    AppLanguage.Urdu -> UrduTranslations.upscaler_upscalerCopy_1
    AppLanguage.Estonian -> EstonianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Greek -> GreekTranslations.upscaler_upscalerCopy_1
    AppLanguage.Hungarian -> HungarianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Latvian -> LatvianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Lithuanian -> LithuanianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Macedonian -> MacedonianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Russian -> RussianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Ukrainian -> UkrainianTranslations.upscaler_upscalerCopy_1
    AppLanguage.ChineseSimplified -> ChineseSimplifiedTranslations.upscaler_upscalerCopy_1
    AppLanguage.Japanese -> JapaneseTranslations.upscaler_upscalerCopy_1
    AppLanguage.Korean -> KoreanTranslations.upscaler_upscalerCopy_1
    AppLanguage.Danish -> DanishTranslations.upscaler_upscalerCopy_1
    AppLanguage.Swedish -> SwedishTranslations.upscaler_upscalerCopy_1
    AppLanguage.Norwegian -> NorwegianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Czech -> CzechTranslations.upscaler_upscalerCopy_1
    AppLanguage.Slovak -> SlovakTranslations.upscaler_upscalerCopy_1
    AppLanguage.Croatian -> CroatianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Serbian -> SerbianTranslations.upscaler_upscalerCopy_1
    AppLanguage.German -> GermanTranslations.upscaler_upscalerCopy_1
    AppLanguage.French -> FrenchTranslations.upscaler_upscalerCopy_1
    AppLanguage.Spanish -> SpanishTranslations.upscaler_upscalerCopy_1
    AppLanguage.Italian -> ItalianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Portuguese -> PortugueseTranslations.upscaler_upscalerCopy_1
    AppLanguage.Dutch -> DutchTranslations.upscaler_upscalerCopy_1
    AppLanguage.Bulgarian -> BulgarianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Catalan -> CatalanTranslations.upscaler_upscalerCopy_1
    AppLanguage.Finnish -> FinnishTranslations.upscaler_upscalerCopy_1
    AppLanguage.Romanian -> RomanianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Slovenian -> SlovenianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Bosnian -> BosnianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Indonesian -> IndonesianTranslations.upscaler_upscalerCopy_1
    AppLanguage.Punjabi -> PunjabiTranslations.upscaler_upscalerCopy_1
    AppLanguage.Polish -> PolishTranslations.upscaler_upscalerCopy_multiline_1
    AppLanguage.English -> UpscalerCopy()
}

internal fun upscalerSetToDefault(language: AppLanguage): String = when (language) {
    AppLanguage.Albanian -> AlbanianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Bengali -> BengaliTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Bosnian -> BosnianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Bulgarian -> BulgarianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Catalan -> CatalanTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.ChineseSimplified -> ChineseSimplifiedTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Croatian -> CroatianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Czech -> CzechTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Danish -> DanishTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Dutch -> DutchTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.English -> EnglishTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Estonian -> EstonianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Finnish -> FinnishTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.French -> FrenchTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.German -> GermanTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Greek -> GreekTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Hindi -> HindiTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Hungarian -> HungarianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Indonesian -> IndonesianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Italian -> ItalianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Japanese -> JapaneseTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Korean -> KoreanTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Latvian -> LatvianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Lithuanian -> LithuanianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Macedonian -> MacedonianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Malay -> MalayTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Norwegian -> NorwegianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Polish -> PolishTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Portuguese -> PortugueseTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Punjabi -> PunjabiTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Romanian -> RomanianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Russian -> RussianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Serbian -> SerbianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Slovak -> SlovakTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Slovenian -> SlovenianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Spanish -> SpanishTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Swedish -> SwedishTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Thai -> ThaiTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Ukrainian -> UkrainianTranslations.upscaler_upscalerSetToDefault_1
    AppLanguage.Urdu -> UrduTranslations.upscaler_upscalerSetToDefault_1
}
