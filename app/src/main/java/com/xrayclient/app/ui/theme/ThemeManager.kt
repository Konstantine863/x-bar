package com.xrayclient.app.ui.theme

import androidx.annotation.StringRes
import com.xrayclient.app.R

enum class ThemeCategory(@StringRes val titleRes: Int) {
    ALL(R.string.theme_category_all),
    NEW_YEAR(R.string.theme_category_new_year),
    SUMMER(R.string.theme_category_summer),
    AUTUMN(R.string.theme_category_autumn),
}

object ThemeManager {
    const val THEME_KEY = "theme_name"
    /** Ревизия однократного перехода на новогоднюю тему по умолчанию. */
    const val THEME_DEFAULT_REVISION = 1
    val defaultTheme: XrayTheme = XrayNewYearRetro

    /** @return тема и нужно ли сохранить её как результат однократной миграции. */
    fun resolveTheme(storedName: String?, savedRevision: Int): Pair<String, Boolean> {
        val migrate = savedRevision < THEME_DEFAULT_REVISION
        return if (migrate) defaultTheme.name to true else (storedName ?: defaultTheme.name) to false
    }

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
        XrayFog,
        XrayNewYearMoroz,
        XrayNewYearGinger,
        XrayNewYearRetro,
        XrayNewYearAurora,
        XrayNewYearBauble,
        XrayNewYearMorning,
    )

    private val newYearNames = listOf(
        XrayNewYearMoroz.name,
        XrayNewYearGinger.name,
        XrayNewYearRetro.name,
        XrayNewYearAurora.name,
        XrayNewYearBauble.name,
        XrayNewYearMorning.name,
    )

    private val summerNames = setOf(
        XrayOcean.name, XrayForest.name, XraySunset.name, XrayDesert.name,
        XrayRose.name, XrayLavender.name, XrayEmerald.name, XraySakura.name,
        XraySeaWave.name, XrayMandarin.name,
    )

    private val autumnNames = setOf(
        XraySunset.name, XrayEmber.name, XrayTerracotta.name, XrayCopper.name,
        XrayMandarin.name, XrayKhaki.name, XrayCherry.name,
    )

    fun getAllThemes(): List<XrayTheme> = allThemes

    fun themesFor(category: ThemeCategory): List<XrayTheme> = when (category) {
        ThemeCategory.ALL -> allThemes
        ThemeCategory.NEW_YEAR -> newYearNames.mapNotNull(::getThemeByName)
        ThemeCategory.SUMMER -> allThemes.filter { it.name in summerNames }
        ThemeCategory.AUTUMN -> allThemes.filter { it.name in autumnNames }
    }

    /** Категория для открытия списка на текущей теме; старые темы без сезона остаются во «Все». */
    fun categoryOf(themeName: String): ThemeCategory = when (themeName) {
        in newYearNames -> ThemeCategory.NEW_YEAR
        in summerNames -> ThemeCategory.SUMMER
        in autumnNames -> ThemeCategory.AUTUMN
        else -> ThemeCategory.ALL
    }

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
        XrayNewYearMoroz.name -> R.string.theme_newyear_moroz
        XrayNewYearGinger.name -> R.string.theme_newyear_ginger
        XrayNewYearRetro.name -> R.string.theme_newyear_retro
        XrayNewYearAurora.name -> R.string.theme_newyear_aurora
        XrayNewYearBauble.name -> R.string.theme_newyear_bauble
        XrayNewYearMorning.name -> R.string.theme_newyear_morning
        else -> null
    }
}
