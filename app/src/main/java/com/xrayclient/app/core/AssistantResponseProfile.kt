package com.xrayclient.app.core

enum class AnswerLevel(val storedValue: String) {
    SIMPLE("simple"),
    EXPERT("expert");

    companion object {
        fun fromStored(value: String?): AnswerLevel =
            entries.firstOrNull { it.storedValue == value } ?: SIMPLE
    }
}

/** Общие правила ответов для локальной модели и ручных API-моделей. */
object AssistantResponseProfile {
    internal const val DEFAULT_CONTEXT_TOKENS = 4096
    private const val SIMPLE_MAX_TOKENS = 192
    private const val SIMPLE_LONG_MAX_TOKENS = 768
    private const val EXPERT_MAX_TOKENS = 512
    private const val EXPERT_LONG_MAX_TOKENS = 1536
    private const val CONTEXT_SAFETY_TOKENS = 256

    fun systemPrompt(level: AnswerLevel, local: Boolean): String {
        val base = "Ты — универсальный личный ИИ-помощник пользователя в приложении X-BAR (VPN-клиент для Android). " +
            (if (local) "Ты работаешь локально на устройстве пользователя без доступа к интернету. " else "") +
            "Отвечай на любые вопросы пользователя, а не только о VPN или X-BAR: повседневные, учебные, бытовые, о технике, культуре и работе. " +
            "Не отказывайся отвечать только потому, что вопрос не связан с приложением или подключением. " +
            "Пиши обычным текстом без Markdown-разметки: не используй ##, **, обратные кавычки и таблицы; " +
            "перечисления оформляй простыми строками с тире. "
        return when (level) {
            AnswerLevel.SIMPLE -> base +
                "Отвечай по-русски простыми словами, как для обычного пользователя без технической подготовки: " +
                "сначала коротко объясни суть, избегай лишних терминов, затем дай понятные шаги. " +
                "Если вопрос касается VPN, подключения или приложения X-BAR — опирайся на переданные логи и настройки. " +
                "Если фактов не хватает — скажи, чего именно, и не выдумывай."
            AnswerLevel.EXPERT -> base +
                "Отвечай по-русски как эксперт: подробно и точно, используй технические термины, " +
                "указывай причины, предлагай конкретные шаги и проверки. " +
                "Если вопрос касается VPN, подключения или приложения X-BAR — опирайся на переданные логи и настройки. " +
                "Отделяй подтверждённые факты от предположений; если данных не хватает — так и скажи."
        }
    }

    /** Ручной лимит модели главнее профиля; контекст — верхняя граница, а не размер ответа. */
    fun generationLimit(
        level: AnswerLevel,
        longAnswer: Boolean,
        configuredMaxTokens: Int?,
        contextTokens: Int?
    ): Int {
        val requested = configuredMaxTokens?.takeIf { it > 0 } ?: when (level) {
            AnswerLevel.SIMPLE -> if (longAnswer) SIMPLE_LONG_MAX_TOKENS else SIMPLE_MAX_TOKENS
            AnswerLevel.EXPERT -> if (longAnswer) EXPERT_LONG_MAX_TOKENS else EXPERT_MAX_TOKENS
        }
        return contextTokens?.takeIf { it > 0 }?.let { minOf(requested, it) } ?: requested
    }

    /** Диагностика в символах не должна вытеснять ответ из контекста модели. */
    fun diagnosticsBudgetChars(baseBudget: Int, contextTokens: Int?, outputTokens: Int): Int {
        val context = contextTokens?.takeIf { it > 0 } ?: DEFAULT_CONTEXT_TOKENS
        val availableTokens = context - outputTokens - CONTEXT_SAFETY_TOKENS
        if (availableTokens <= 0 || baseBudget <= 0) return 0
        return minOf(baseBudget, availableTokens * LlamaRunner.CHARS_PER_TOKEN)
    }
}
