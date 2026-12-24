package com.xrayclient.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeManagerTest {
    private val oldThemes = listOf("Фиолетовый", "Океан", "Лес", "Закат", "Полночь", "Кибер", "Пустыня", "Арктика", "Роза", "Уголь", "Лаванда", "Терракота", "Изумруд", "Сакура", "Графит", "Медь", "Морская волна", "Мандарин", "Сталь", "Кобальт", "Хаки", "Полярное сияние", "Вишня", "Туман")
    private val newYear = listOf("Морозная ночь", "Пряничная сказка", "Ретро-открытка", "Северное сияние", "Ёлочные шары", "Снежное утро")

    @Test fun retroPostcardIsTheNewDefault() {
        val theme = ThemeManager.defaultTheme
        assertEquals("Ретро-открытка", theme.name)
        assertEquals("Ретро-открытка", ThemeManager.getThemeByName("Ретро-открытка")?.name)
        assertTrue(theme.isDark)
        assertEquals(ThemeCategory.NEW_YEAR, ThemeManager.categoryOf(theme.name))
        assertEquals(ThemeDecoration.RETRO, theme.decoration)
    }

    @Test fun seasonalThemesAreCategorizedWithoutLosingOldOnes() {
        assertEquals(30, ThemeManager.getAllThemes().size)
        for (name in oldThemes + newYear) assertNotNull(name, ThemeManager.getThemeByName(name))
        assertEquals(newYear, ThemeManager.themesFor(ThemeCategory.NEW_YEAR).map { it.name })
        assertTrue(ThemeManager.themesFor(ThemeCategory.SUMMER).isNotEmpty())
        assertTrue(ThemeManager.themesFor(ThemeCategory.AUTUMN).isNotEmpty())
        val seasonal = ThemeManager.themesFor(ThemeCategory.SUMMER) + ThemeManager.themesFor(ThemeCategory.AUTUMN)
        assertTrue(seasonal.none { it.name in newYear })
        assertEquals(30, ThemeManager.getAllThemes().map { it.name }.toSet().size)
        assertEquals(30, ThemeManager.getAllThemes().map { ThemeManager.displayNameRes(it.name) }.toSet().size)
    }

    @Test fun concreteSeasonalBucketsAndDecorations() {
        assertEquals(ThemeCategory.SUMMER, ThemeManager.categoryOf("Океан"))
        assertEquals(ThemeCategory.AUTUMN, ThemeManager.categoryOf("Медь"))
        assertEquals(ThemeCategory.NEW_YEAR, ThemeManager.categoryOf("Северное сияние"))
        assertEquals(ThemeDecoration.NONE, ThemeManager.getThemeByName("Фиолетовый")?.decoration)
        assertEquals(ThemeDecoration.GINGER, ThemeManager.getThemeByName("Пряничная сказка")?.decoration)
        assertEquals(ThemeDecoration.AURORA, ThemeManager.getThemeByName("Северное сияние")?.decoration)
        assertEquals(ThemeDecoration.BAUBLE, ThemeManager.getThemeByName("Ёлочные шары")?.decoration)
        assertEquals(ThemeDecoration.MORNING, ThemeManager.getThemeByName("Снежное утро")?.decoration)
    }

    @Test fun seasonalDefaultIsAppliedOnlyOnceAndUserChoiceWinsAfterwards() {
        assertEquals("Ретро-открытка" to true, ThemeManager.resolveTheme(null, 0))
        assertEquals("Ретро-открытка" to true, ThemeManager.resolveTheme("Фиолетовый", 0))
        assertEquals("Фиолетовый" to false, ThemeManager.resolveTheme("Фиолетовый", ThemeManager.THEME_DEFAULT_REVISION))
        assertEquals("Океан" to false, ThemeManager.resolveTheme("Океан", ThemeManager.THEME_DEFAULT_REVISION))
        assertEquals("Ретро-открытка" to false, ThemeManager.resolveTheme(null, ThemeManager.THEME_DEFAULT_REVISION))
        assertFalse(ThemeManager.THEME_DEFAULT_REVISION < 1)
    }
}
