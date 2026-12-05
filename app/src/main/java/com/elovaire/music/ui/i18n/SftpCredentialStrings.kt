package elovaire.music.droidbeauty.app.ui.i18n

import elovaire.music.droidbeauty.app.domain.model.AppLanguage

internal data class SftpCredentialCopy(val privateKey: String, val passphrase: String)

private val sftpCredentialCopies = mapOf(
    AppLanguage.Albanian to SftpCredentialCopy("Çelësi privat", "Fjalëkalimi i çelësit"),
    AppLanguage.Bosnian to SftpCredentialCopy("Privatni ključ", "Pristupna fraza"),
    AppLanguage.Bulgarian to SftpCredentialCopy("Частен ключ", "Паролна фраза"),
    AppLanguage.Catalan to SftpCredentialCopy("Clau privada", "Contrasenya de la clau"),
    AppLanguage.Finnish to SftpCredentialCopy("Yksityinen avain", "Tunnuslause"),
    AppLanguage.Romanian to SftpCredentialCopy("Cheie privată", "Frază de acces"),
    AppLanguage.Slovenian to SftpCredentialCopy("Zasebni ključ", "Geselna fraza"),
    AppLanguage.Indonesian to SftpCredentialCopy("Kunci privat", "Frasa sandi"),
    AppLanguage.Punjabi to SftpCredentialCopy("ਨਿੱਜੀ ਕੁੰਜੀ", "ਪਾਸਫਰੇਜ਼"),
    AppLanguage.English to SftpCredentialCopy("Private key", "Passphrase"),
    AppLanguage.ChineseSimplified to SftpCredentialCopy("私钥", "密钥口令"),
    AppLanguage.Croatian to SftpCredentialCopy("Privatni ključ", "Lozinka ključa"),
    AppLanguage.Czech to SftpCredentialCopy("Soukromý klíč", "Přístupová fráze"),
    AppLanguage.Danish to SftpCredentialCopy("Privat nøgle", "Adgangssætning"),
    AppLanguage.Dutch to SftpCredentialCopy("Privésleutel", "Wachtwoordzin"),
    AppLanguage.Bengali to SftpCredentialCopy("ব্যক্তিগত কী", "পাসফ্রেজ"),
    AppLanguage.Estonian to SftpCredentialCopy("Privaatvõti", "Paroolifraas"),
    AppLanguage.French to SftpCredentialCopy("Clé privée", "Phrase secrète"),
    AppLanguage.German to SftpCredentialCopy("Privater Schlüssel", "Passwortphrase"),
    AppLanguage.Greek to SftpCredentialCopy("Ιδιωτικό κλειδί", "Συνθηματική φράση"),
    AppLanguage.Hindi to SftpCredentialCopy("निजी कुंजी", "पासफ़्रेज़"),
    AppLanguage.Hungarian to SftpCredentialCopy("Privát kulcs", "Jelmondat"),
    AppLanguage.Italian to SftpCredentialCopy("Chiave privata", "Frase segreta"),
    AppLanguage.Japanese to SftpCredentialCopy("秘密鍵", "パスフレーズ"),
    AppLanguage.Korean to SftpCredentialCopy("개인 키", "암호 구문"),
    AppLanguage.Latvian to SftpCredentialCopy("Privātā atslēga", "Ieejas frāze"),
    AppLanguage.Lithuanian to SftpCredentialCopy("Privatusis raktas", "Slaptafrazė"),
    AppLanguage.Malay to SftpCredentialCopy("Kunci persendirian", "Frasa laluan"),
    AppLanguage.Macedonian to SftpCredentialCopy("Приватен клуч", "Лозинска фраза"),
    AppLanguage.Norwegian to SftpCredentialCopy("Privat nøkkel", "Passfrase"),
    AppLanguage.Polish to SftpCredentialCopy("Klucz prywatny", "Hasło klucza"),
    AppLanguage.Portuguese to SftpCredentialCopy("Chave privada", "Frase-passe"),
    AppLanguage.Russian to SftpCredentialCopy("Закрытый ключ", "Кодовая фраза"),
    AppLanguage.Slovak to SftpCredentialCopy("Súkromný kľúč", "Prístupová fráza"),
    AppLanguage.Serbian to SftpCredentialCopy("Приватни кључ", "Лозинка кључа"),
    AppLanguage.Spanish to SftpCredentialCopy("Clave privada", "Frase de contraseña"),
    AppLanguage.Swedish to SftpCredentialCopy("Privat nyckel", "Lösenordsfras"),
    AppLanguage.Thai to SftpCredentialCopy("คีย์ส่วนตัว", "วลีรหัสผ่าน"),
    AppLanguage.Ukrainian to SftpCredentialCopy("Приватний ключ", "Кодова фраза"),
    AppLanguage.Urdu to SftpCredentialCopy("نجی کلید", "پاس فریز"),
)

internal fun sftpCredentialCopy(language: AppLanguage): SftpCredentialCopy = sftpCredentialCopies.getValue(language)
