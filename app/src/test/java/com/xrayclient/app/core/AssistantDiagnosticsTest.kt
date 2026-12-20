package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** US2 (T014): диагностика собирается безопасно — находки сохраняются,
 *  свежий хвост лога не теряется, усечение входных данных помечено явно. */
class AssistantDiagnosticsTest {

    private fun finding(title: String) = AssistantFinding(
        severity = Severity.ERROR, title = title, detail = "d-$title", hint = "h-$title"
    )

    @Test
    fun findingsAreAlwaysKept() {
        val findings = listOf(finding("A"), finding("B"))
        val result = AssistantDiagnostics.build(findings, "старый лог\nсвежий лог", 200)
        assertTrue(result.contains("[ERROR] A"))
        assertTrue(result.contains("[ERROR] B"))
        assertTrue(result.contains("свежий лог"))
    }

    @Test
    fun logIsTakenFromTheEndAndFreshLinesSurvive() {
        val log = (1..500).joinToString("\n") { "old-$it" } + "\nfresh-tail"
        val result = AssistantDiagnostics.build(null, log, 300)
        assertTrue("результат не должен превышать бюджет", result.length <= 300)
        assertTrue("самые свежие строки потеряны", result.contains("fresh-tail"))
        assertTrue("свежий хвост должен быть в конце", result.endsWith("fresh-tail"))
        assertFalse("обрезка с начала не должна съедать хвост", result.contains("old-1\n"))
        assertTrue(AssistantDiagnostics.TRUNCATED_MARKER in result)
    }

    @Test
    fun markerAppearsOnlyWhenBudgetExceeded() {
        val fits = AssistantDiagnostics.build(null, "короткий лог", 500)
        assertFalse(fits.contains(AssistantDiagnostics.TRUNCATED_MARKER))
        assertTrue(fits.endsWith("короткий лог"))
        val overflow = AssistantDiagnostics.build(null, "строка лога. ".repeat(200), 100)
        assertTrue(overflow.contains(AssistantDiagnostics.TRUNCATED_MARKER))
    }

    @Test
    fun emptyInputIsSafe() {
        assertEquals("", AssistantDiagnostics.build(null, null, 100))
        assertEquals("", AssistantDiagnostics.build(emptyList(), "   ", 100))
        assertEquals("", AssistantDiagnostics.build(listOf(finding("A")), "лог", 0))
        // Находки без лога возвращаются как есть.
        assertTrue(AssistantDiagnostics.build(listOf(finding("A")), "", 100).contains("[ERROR] A"))
    }

    @Test
    fun analysisCommandGetsRaisedMaxTokensAndContext() {
        // Сценарий анализа логов: AssistantScreen передаёт ANALYSIS_MAX_TOKENS=768.
        // Длинный prompt: контекст должен вырасти, чтобы вместить prompt + ответ.
        val prompt = "вопрос о логах ".repeat(2000)
        val cmd = LlamaRunner.buildCommand(
            binaryPath = "llama", modelPath = "model.gguf", prompt = prompt,
            maxTokens = 768, contextSize = 4096, threads = 4
        )
        assertEquals("768", cmd[cmd.indexOf("-n") + 1])
        val context = cmd[cmd.indexOf("-c") + 1].toInt()
        val needed = prompt.length / LlamaRunner.CHARS_PER_TOKEN + 768 + LlamaRunner.TOKEN_MARGIN
        assertTrue("контекст не меньше заданного", context >= 4096)
        assertTrue("prompt + лимит ответа должны помещаться в контекст", context >= needed)
    }

    @Test
    fun shortQuestionKeepsDefaultBudget() {
        val cmd = LlamaRunner.buildCommand(
            binaryPath = "llama", modelPath = "model.gguf", prompt = "короткий вопрос",
            maxTokens = 192, contextSize = 4096, threads = 4
        )
        assertEquals("192", cmd[cmd.indexOf("-n") + 1])
        assertEquals("4096", cmd[cmd.indexOf("-c") + 1])
    }
}