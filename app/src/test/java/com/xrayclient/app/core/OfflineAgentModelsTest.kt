package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** П.4/П.6: вкладки моделей и требования к телефону заполнены у каждой модели. */
class OfflineAgentModelsTest {

    @Test
    fun tabsHaveFourModelsEach() {
        assertEquals(8, OfflineAgent.MODELS.size)
        assertEquals(4, OfflineAgent.MODELS.count { it.tier == ModelTier.LIGHT })
        assertEquals(4, OfflineAgent.MODELS.count { it.tier == ModelTier.HEAVY })
        assertEquals(4, OfflineAgent.MODELS.count { it.recommended })
        assertEquals(
            OfflineAgent.MODELS.size,
            OfflineAgent.MODELS.map { it.id }.distinct().size
        )
    }

    @Test
    fun everyModelDescribesRequirementsAndRisk() {
        OfflineAgent.MODELS.forEach { model ->
            assertTrue(model.id, model.url.startsWith("https://"))
            assertTrue(model.id, model.url.contains(".gguf"))
            assertTrue(model.id, model.risk.isNotBlank())
            assertTrue(model.id, model.chip.isNotBlank())
            assertTrue(model.id, model.freeMb >= model.sizeMb)
            assertTrue(model.id, model.ramGb > 0)
        }
    }
}
