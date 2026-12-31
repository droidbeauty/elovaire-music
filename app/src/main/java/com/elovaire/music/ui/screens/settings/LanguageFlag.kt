package elovaire.music.droidbeauty.app.ui.screens

import androidx.annotation.DrawableRes
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.domain.model.AppLanguage

@get:DrawableRes
internal val AppLanguage.flagResource: Int
    get() = when (this) {
        AppLanguage.Albanian -> R.drawable.flag_al
        AppLanguage.Bengali -> R.drawable.flag_bd
        AppLanguage.Bosnian -> R.drawable.flag_ba
        AppLanguage.Bulgarian -> R.drawable.flag_bg
        AppLanguage.Catalan -> R.drawable.flag_es_ct
        AppLanguage.ChineseSimplified -> R.drawable.flag_cn
        AppLanguage.Croatian -> R.drawable.flag_hr
        AppLanguage.Czech -> R.drawable.flag_cz
        AppLanguage.Danish -> R.drawable.flag_dk
        AppLanguage.Dutch -> R.drawable.flag_nl
        AppLanguage.English -> R.drawable.flag_gb
        AppLanguage.Estonian -> R.drawable.flag_ee
        AppLanguage.Finnish -> R.drawable.flag_fi
        AppLanguage.French -> R.drawable.flag_fr
        AppLanguage.German -> R.drawable.flag_de
        AppLanguage.Greek -> R.drawable.flag_gr
        AppLanguage.Hindi -> R.drawable.flag_in
        AppLanguage.Hungarian -> R.drawable.flag_hu
        AppLanguage.Indonesian -> R.drawable.flag_id
        AppLanguage.Italian -> R.drawable.flag_it
        AppLanguage.Japanese -> R.drawable.flag_jp
        AppLanguage.Korean -> R.drawable.flag_kr
        AppLanguage.Latvian -> R.drawable.flag_lv
        AppLanguage.Lithuanian -> R.drawable.flag_lt
        AppLanguage.Macedonian -> R.drawable.flag_mk
        AppLanguage.Malay -> R.drawable.flag_my
        AppLanguage.Norwegian -> R.drawable.flag_no
        AppLanguage.Polish -> R.drawable.flag_pl
        AppLanguage.Portuguese -> R.drawable.flag_pt
        AppLanguage.Punjabi -> R.drawable.flag_in
        AppLanguage.Romanian -> R.drawable.flag_ro
        AppLanguage.Russian -> R.drawable.flag_ru
        AppLanguage.Serbian -> R.drawable.flag_rs
        AppLanguage.Slovak -> R.drawable.flag_sk
        AppLanguage.Slovenian -> R.drawable.flag_si
        AppLanguage.Spanish -> R.drawable.flag_es
        AppLanguage.Swedish -> R.drawable.flag_se
        AppLanguage.Thai -> R.drawable.flag_th
        AppLanguage.Ukrainian -> R.drawable.flag_ua
        AppLanguage.Urdu -> R.drawable.flag_pk
    }
