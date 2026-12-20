package com.xrayclient.app.ui.screens

import com.xrayclient.app.core.AiModel
import com.xrayclient.app.core.ModelTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** US3 (T018): вкладка «Загруженные модели» и чистая фильтрация modelsForTab. */
class AssistantModelTabsTest {

    private fun model(id: String, recommended: Boolean = false, tier: ModelTier = ModelTier.LIGHT) =
        AiModel(
            id = id, name = id, params = "0,5 млрд", sizeMb = 100, ramGb = 2,
            note = "", url = "https://example.com/$id.gguf", recommended = recommended, tier = tier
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
        // Экран при переключении вкладки выбирает первую модель вкладки;
        // если скачанных нет, выбирать нечего — fallback оставляет текущий выбор.
        assertNull(modelsForTab(models, ModelTab.DOWNLOADED, emptySet()).firstOrNull())
        val downloaded = setOf("c")
        modelsForTab(models, ModelTab.DOWNLOADED, downloaded).forEach {
            assertTrue("выбор со вкладки DOWNLOADED обязан быть скачанной моделью", it.id in downloaded)
        }
    }
}