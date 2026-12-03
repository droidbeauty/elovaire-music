package elovaire.music.droidbeauty.app.data.settings

import elovaire.music.droidbeauty.app.data.playback.EqValuePolicy
import elovaire.music.droidbeauty.app.domain.model.EqCustomPreset
import elovaire.music.droidbeauty.app.domain.model.EqSettings
import elovaire.music.droidbeauty.app.domain.model.ReverbProfile
import elovaire.music.droidbeauty.app.domain.model.SpaciousnessMode
import elovaire.music.droidbeauty.app.domain.model.normalizeEqPresetName
import elovaire.music.droidbeauty.app.domain.model.stableEqPresetId
import org.json.JSONArray
import org.json.JSONObject

internal object EqPresetCodec {
    private const val EQ_PRESET_CODEC_VERSION = 2

    fun decode(raw: String?, bandCount: Int): List<EqCustomPreset> {
        raw ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = normalizeEqPresetName(item.optString("name")).take(EqCustomPreset.MAX_NAME_LENGTH)
                if (name.isBlank()) continue
                val id = item.optString("id").trim().takeIf(String::isNotBlank) ?: stableEqPresetId(name)
                val settings = item.optJSONObject("settings") ?: continue
                val bandsArray = settings.optJSONArray("bands")
                val bands = List(bandCount) { bandIndex ->
                    bandsArray?.optDouble(bandIndex, 0.0)?.toFloat() ?: 0f
                }
                val mode = settings.optString("spaciousnessMode", SpaciousnessMode.Off.name)
                    .let { saved -> SpaciousnessMode.entries.firstOrNull { it.name == saved } }
                    ?: SpaciousnessMode.Off
                add(
                    EqCustomPreset(
                        id = id,
                        name = name,
                        settings = EqValuePolicy.sanitize(
                            EqSettings(
                                bands = bands,
                                preampDb = settings.optDouble("preampDb", 0.0).toFloat(),
                                bass = settings.optDouble("bass", 0.0).toFloat(),
                                midrange = settings.optDouble("midrange", 0.0).toFloat(),
                                treble = settings.optDouble("treble", 0.0).toFloat(),
                                spaciousness = settings.optDouble("spaciousness", 0.0).toFloat(),
                                spaciousnessMode = mode,
                                reverbDurationMs = settings.optInt("reverbDurationMs", 0),
                                reverbProfile = settings.optString("reverbProfile", ReverbProfile.Dry.name)
                                    .let { saved -> ReverbProfile.entries.firstOrNull { it.name == saved } }
                                    ?: ReverbProfile.Dry,
                                harmonicEnabled = settings.optBoolean("harmonicEnabled", false),
                                harmonicAmount = settings.optDouble("harmonicAmount", 0.5).toFloat(),
                            ),
                        ),
                    ),
                )
            }
        }.distinctBy { it.name.lowercase(java.util.Locale.ROOT) }.takeLast(EqCustomPreset.MAX_COUNT)
    }

    fun encode(presets: List<EqCustomPreset>): String {
        return JSONArray().apply {
            presets.forEach { preset ->
                val settings = preset.settings
                put(
                    JSONObject().apply {
                        put("version", EQ_PRESET_CODEC_VERSION)
                        put("id", preset.id)
                        put("name", preset.name)
                        put(
                            "settings",
                            JSONObject().apply {
                                put("bands", JSONArray(settings.bands))
                                put("preampDb", settings.preampDb)
                                put("bass", settings.bass)
                                put("midrange", settings.midrange)
                                put("treble", settings.treble)
                                put("spaciousness", settings.spaciousness)
                                put("spaciousnessMode", settings.spaciousnessMode.name)
                                put("reverbDurationMs", settings.reverbDurationMs)
                                put("reverbProfile", settings.reverbProfile.name)
                                put("harmonicEnabled", settings.harmonicEnabled)
                                put("harmonicAmount", settings.harmonicAmount)
                            },
                        )
                    },
                )
            }
        }.toString()
    }

}
