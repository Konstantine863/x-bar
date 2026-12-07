package com.xrayclient.app.ui.theme

import androidx.annotation.StringRes
import com.xrayclient.app.R

object ThemeManager {
    const val THEME_KEY = "theme_name"

    private val allThemes = listOf(
        XrayPurple,
        XrayOcean,
        XrayForest,
        XraySunset,
        XrayMidnight,
        XrayCyber,
        XrayDesert,
        XrayArctic,
        XrayRose,
        XrayEmber,
        XrayLavender,
        XrayTerracotta,
        XrayEmerald,
        XraySakura,
        XrayGraphite,
        XrayCopper,
        XraySeaWave,
        XrayMandarin,
        XraySteel,
        XrayCobalt,
        XrayKhaki,
        XrayAurora,
        XrayCherry,
        XrayFog
    )

    fun getAllThemes(): List<XrayTheme> = allThemes

    fun getThemeByName(name: String): XrayTheme? {
        return allThemes.find { it.name == name }
    }

    /** Русское имя темы из strings.xml; null — для неизвестной темы (показываем name как есть). */
    @StringRes
    fun displayNameRes(name: String): Int? = when (name) {
        XrayPurple.name -> R.string.theme_purple
        XrayOcean.name -> R.string.theme_ocean
        XrayForest.name -> R.string.theme_forest
        XraySunset.name -> R.string.theme_sunset
        XrayMidnight.name -> R.string.theme_midnight
        XrayCyber.name -> R.string.theme_cyber
        XrayDesert.name -> R.string.theme_desert
        XrayArctic.name -> R.string.theme_arctic
        XrayRose.name -> R.string.theme_rose
        XrayEmber.name -> R.string.theme_ember
        XrayLavender.name -> R.string.theme_lavender
        XrayTerracotta.name -> R.string.theme_terracotta
        XrayEmerald.name -> R.string.theme_emerald
        XraySakura.name -> R.string.theme_sakura
        XrayGraphite.name -> R.string.theme_graphite
        XrayCopper.name -> R.string.theme_copper
        XraySeaWave.name -> R.string.theme_sea_wave
        XrayMandarin.name -> R.string.theme_mandarin
        XraySteel.name -> R.string.theme_steel
        XrayCobalt.name -> R.string.theme_cobalt
        XrayKhaki.name -> R.string.theme_khaki
        XrayAurora.name -> R.string.theme_aurora
        XrayCherry.name -> R.string.theme_cherry
        XrayFog.name -> R.string.theme_fog
        else -> null
    }
}
