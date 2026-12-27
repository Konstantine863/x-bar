package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantResponseProfileTest {
    @Test
    fun everyLevelIdentifiesAppAsXBarWithoutCannedModelIdentity() {
        for (level in AnswerLevel.entries) {
            for (local in listOf(true, false)) {
                val prompt = AssistantResponseProfile.systemPrompt(level, local)
                assertTrue(prompt.contains("X-BAR"))
                assertFalse(prompt.contains("BAR-COM", ignoreCase = true))
                assertFalse(prompt.contains("Qwen", ignoreCase = true))
                assertFalse(prompt.contains("llama.cpp", ignoreCase = true))
                assertTrue(prompt.contains("без Markdown", ignoreCase = true))
                assertEquals(local, prompt.contains("локально"))
            }
        }
    }

    @Test
    fun levelsGiveDifferentInstructionsAndGenerationBudgets() {
        val simple = AssistantResponseProfile.systemPrompt(AnswerLevel.SIMPLE, local = false)
        val expert = AssistantResponseProfile.systemPrompt(AnswerLevel.EXPERT, local = false)
        assertNotEquals(simple, expert)
        assertTrue(simple.contains("простым", ignoreCase = true) || simple.contains("простыми", ignoreCase = true))
        assertTrue(expert.contains("эксперт", ignoreCase = true))
        assertEquals(192, AssistantResponseProfile.generationLimit(AnswerLevel.SIMPLE, false, null, null))
        assertEquals(768, AssistantResponseProfile.generationLimit(AnswerLevel.SIMPLE, true, null, null))
        assertEquals(512, AssistantResponseProfile.generationLimit(AnswerLevel.EXPERT, false, null, null))
        assertEquals(1536, AssistantResponseProfile.generationLimit(AnswerLevel.EXPERT, true, null, null))
    }

    @Test
    fun manualTokenLimitOverridesDefaultAndCannotExceedContext() {
        assertEquals(1024, AssistantResponseProfile.generationLimit(AnswerLevel.SIMPLE, false, 1024, null))
        assertEquals(1024, AssistantResponseProfile.generationLimit(AnswerLevel.EXPERT, true, 1024, 8192))
        assertEquals(512, AssistantResponseProfile.generationLimit(AnswerLevel.EXPERT, false, null, 512))
        assertEquals(4096, AssistantResponseProfile.generationLimit(AnswerLevel.EXPERT, false, 8192, 4096))
    }

    @Test
    fun diagnosticsBudgetFitsConfiguredOrDefaultContext() {
        assertEquals(6000, AssistantResponseProfile.diagnosticsBudgetChars(6000, 1_048_576, 768))
        assertEquals(2048, AssistantResponseProfile.diagnosticsBudgetChars(6000, 2048, 768))
        assertEquals(4608, AssistantResponseProfile.diagnosticsBudgetChars(6000, null, 1536))
        assertEquals(0, AssistantResponseProfile.diagnosticsBudgetChars(6000, 1000, 900))
        assertEquals(1200, AssistantResponseProfile.diagnosticsBudgetChars(1200, 4096, 192))
    }

    @Test
    fun everyLevelAndTransportAnswersGeneralQuestionsBeyondVpn() {
        for (level in AnswerLevel.entries) {
            for (local in listOf(false, true)) {
                val prompt = AssistantResponseProfile.systemPrompt(level, local)
                assertTrue(prompt.contains("любые вопросы"))
                assertTrue(prompt.contains("Не отказывайся отвечать"))
                assertTrue(prompt.contains("касается VPN"))
            }
        }
    }

    @Test
    fun storedLevelFallsBackToSimple() {
        assertEquals(AnswerLevel.SIMPLE, AnswerLevel.fromStored(null))
        assertEquals(AnswerLevel.SIMPLE, AnswerLevel.fromStored("unknown"))
        assertEquals(AnswerLevel.EXPERT, AnswerLevel.fromStored(AnswerLevel.EXPERT.storedValue))
    }
}
