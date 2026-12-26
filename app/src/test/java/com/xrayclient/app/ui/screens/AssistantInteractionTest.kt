package com.xrayclient.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Доступность модели и маршрутизация свободных вопросов личного помощника. */
class AssistantInteractionTest {
    @Test
    fun reachableModelShowsPingWithoutHttpStatus() {
        val message = modelAvailabilityMessage(432)

        assertEquals("Модель доступна · пинг 432\u00A0мс", message)
        assertFalse(message.contains("HTTP", ignoreCase = true))
    }

    @Test
    fun onlyExplicitXbarOrVpnQuestionsReceiveConnectionLogs() {
        for (question in listOf(
            "Почему VPN не подключается?",
            "Помоги с ошибкой AmneziaWG",
            "Как настроить DNS и TLS для VLESS?",
            "Почему X-BAR показывает ошибку?"
        )) {
            assertTrue(question, shouldAttachConnectionDiagnostics(question))
        }
        for (question in listOf(
            "Почему небо голубое?",
            "Что такое сервер простыми словами?",
            "Почему не работает доставка?",
            "Почему не работает интернет?",
            "Как приготовить борщ?",
            "Помоги написать письмо руководителю"
        )) {
            assertFalse(question, shouldAttachConnectionDiagnostics(question))
        }
    }
}