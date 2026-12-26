package com.xrayclient.app.ui.screens

import com.xrayclient.app.core.AiModel
import com.xrayclient.app.core.ModelTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Вкладки моделей: состав и приоритет категорий. */
class AssistantModelTabsTest {

    private fun model(
        id: String,
        recommended: Boolean = false,
        tier: ModelTier = ModelTier.LIGHT,
        custom: Boolean = false
    ) =
        AiModel(
            id = id, name = id, params = "0,5 млрд", sizeMb = 100, ramGb = 2,
            note = "", url = "https://example.com/$id.gguf", recommended = recommended, tier = tier,
            custom = custom
        )

    private val models = listOf(
        model("a", recommended = true, tier = ModelTier.LIGHT),
        model("b", recommended = false, tier = ModelTier.HEAVY),
        model("c", recommended = true, tier = ModelTier.HEAVY),
        model("d", recommended = false, tier = ModelTier.LIGHT)
    )

    @Test
    fun downloadedTabShowsOnlyDownloadedIds() {
        val result = modelsForTab(models, ModelTab.DOWNLOADED, setOf("b", "d"))
        assertEquals(listOf("b", "d"), result.map { it.id })
    }

    @Test
    fun downloadedTabIsEmptyWhenNothingDownloaded() {
        assertTrue(modelsForTab(models, ModelTab.DOWNLOADED, emptySet()).isEmpty())
    }

    @Test
    fun otherTabsKeepPreviousComposition() {
        val downloaded = setOf("a", "b")
        assertEquals(
            listOf("a", "c"),
            modelsForTab(models, ModelTab.RECOMMENDED, downloaded).map { it.id }
        )
        assertEquals(
            listOf("a", "d"),
            modelsForTab(models, ModelTab.LIGHT, downloaded).map { it.id }
        )
        assertEquals(
            listOf("b", "c"),
            modelsForTab(models, ModelTab.HEAVY, downloaded).map { it.id }
        )
    }

    @Test
    fun fallbackNeverPicksUndownloadedModel() {
        assertNull(modelsForTab(models, ModelTab.DOWNLOADED, emptySet()).firstOrNull())
        val downloaded = setOf("c")
        modelsForTab(models, ModelTab.DOWNLOADED, downloaded).forEach {
            assertTrue(it.id in downloaded)
        }
    }

    @Test
    fun customTabShowsOnlyManualModelsAndOtherTabsExcludeThem() {
        val own = listOf(
            model("own1", recommended = true, tier = ModelTier.LIGHT, custom = true),
            model("own2", recommended = false, tier = ModelTier.HEAVY, custom = true)
        )
        val all = models + own
        val downloaded = setOf("a", "own2")

        assertEquals(listOf("own1", "own2"), modelsForTab(all, ModelTab.CUSTOM, downloaded).map { it.id })
        assertTrue(modelsForTab(models, ModelTab.CUSTOM, downloaded).isEmpty())
        assertEquals(listOf("a", "own2"), modelsForTab(all, ModelTab.DOWNLOADED, downloaded).map { it.id })
        assertEquals(listOf("a", "c"), modelsForTab(all, ModelTab.RECOMMENDED, downloaded).map { it.id })
        assertEquals(listOf("a", "d"), modelsForTab(all, ModelTab.LIGHT, downloaded).map { it.id })
        assertEquals(listOf("b", "c"), modelsForTab(all, ModelTab.HEAVY, downloaded).map { it.id })
    }

    @Test
    fun visibleTabsHideEmptyCategoriesAndKeepPriority() {
        val own = listOf(model("own", custom = true))
        assertEquals(
            listOf(ModelTab.RECOMMENDED, ModelTab.LIGHT, ModelTab.HEAVY),
            visibleModelTabs(models, emptySet())
        )
        assertEquals(
            listOf(ModelTab.DOWNLOADED, ModelTab.RECOMMENDED, ModelTab.LIGHT, ModelTab.HEAVY),
            visibleModelTabs(models, setOf("b"))
        )
        assertEquals(
            listOf(ModelTab.CUSTOM, ModelTab.RECOMMENDED, ModelTab.LIGHT, ModelTab.HEAVY),
            visibleModelTabs(models + own, emptySet())
        )
        assertEquals(
            listOf(ModelTab.CUSTOM, ModelTab.DOWNLOADED, ModelTab.RECOMMENDED, ModelTab.LIGHT, ModelTab.HEAVY),
            visibleModelTabs(models + own, setOf("b", "own"))
        )
        // Удаление последней своей модели скрывает её категорию и возвращает прежний порядок.
        assertEquals(
            listOf(ModelTab.DOWNLOADED, ModelTab.RECOMMENDED, ModelTab.LIGHT, ModelTab.HEAVY),
            visibleModelTabs(models, setOf("b"))
        )
        // Без реально присутствующих загруженных моделей пустой вкладки нет.
        assertEquals(
            listOf(ModelTab.RECOMMENDED, ModelTab.LIGHT, ModelTab.HEAVY),
            visibleModelTabs(models, setOf("missing"))
        )
    }
}
