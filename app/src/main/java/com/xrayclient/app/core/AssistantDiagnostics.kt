package com.xrayclient.app.core

/**
 * Безопасная сборка диагностики для модели: находки правил + хвост лога.
 *
 * Чистая функция — тестируется на JVM без Android. Находки сохраняются всегда;
 * лог берётся с конца (свежие строки важнее старых), а молчаливая обрезка,
 * отбрасывающая свежие строки, запрещена: при нехватке бюджета добавляется
 * явный маркер усечения входных данных.
 */
object AssistantDiagnostics {

    /** Явный маркер: входные данные усечены, чтобы уложиться в бюджет. */
    const val TRUNCATED_MARKER = "[входные данные усечены: показан только самый свежий фрагмент]"

    private const val LOG_SECTION = "Лог:\n"

    /**
     * Собирает диагностику в бюджет [budgetChars] символов:
     * находки — целиком, лог — свежим хвостом; если хвост не помещается,
     * результат дополняется [TRUNCATED_MARKER]. Пустой вход безопасен.
     */
    fun build(
        findings: List<AssistantFinding>?,
        logText: String?,
        budgetChars: Int
    ): String {
        if (budgetChars <= 0) return ""
        val findingsText = (findings ?: emptyList()).joinToString("\n") {
            "[${it.severity}] ${it.title}: ${it.detail}. ${it.hint}"
        }
        val log = logText.orEmpty()
        if (log.isBlank()) return findingsText

        var head = findingsText
        if (head.isNotEmpty()) head += "\n"
        val availableForLog = budgetChars - head.length - LOG_SECTION.length
        if (availableForLog <= 0) {
            // Места под лог нет вовсе: честный маркер вместо молчаливого сброса.
            return head + LOG_SECTION + TRUNCATED_MARKER
        }
        if (log.length <= availableForLog) return head + LOG_SECTION + log
        // Бюджет превышен: сохраняем самый свежий хвост и помечаем усечение явно.
        val tailBudget = availableForLog - TRUNCATED_MARKER.length - 1
        val tail = if (tailBudget > 0) log.takeLast(tailBudget) else ""
        return head + LOG_SECTION + TRUNCATED_MARKER + "\n" + tail
    }
}
