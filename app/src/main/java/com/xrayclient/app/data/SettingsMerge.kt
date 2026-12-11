package com.xrayclient.app.data

import com.xrayclient.app.model.Features
import com.xrayclient.app.model.Provider

/**
 * Правила слияния пользовательских настроек со значениями подписки.
 *
 * Пользовательское значение хранится в DataStore как есть, а «пользователь не выбирал» —
 * это отсутствие ключа (`null`). Поэтому дефолт и значение из подписки не затирают выбор:
 * подписка заполняет только незаданные настройки, а служебные значения
 * (`without`, неизвестные типы) применять нельзя.
 *
 * Модуль чистый (без Android): правила покрываются юнит-тестами.
 */
object SettingsMerge {
    const val SORT_WITHOUT = "without"
    const val SORT_ALPHABET = "alphabet"
    const val SORT_PING = "ping"
    const val PING_RESULT_TIME = "time"
    const val PING_RESULT_ICON = "icon"

    private val SORT_TYPES = setOf(SORT_WITHOUT, SORT_ALPHABET, SORT_PING)
    private val PING_RESULTS = setOf(PING_RESULT_TIME, PING_RESULT_ICON)
    private val PING_METHODS = setOf("proxy-head", "proxy-get", "tcp", "icmp", "tunnel")

    /**
     * Сортировка из подписки: `without` — служебное «не сортировать» (дефолт),
     * его не показываем и не применяем как значение из подписки.
     */
    fun subscriptionSort(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { it == SORT_ALPHABET || it == SORT_PING }

    /** Действующая сортировка: явный выбор пользователя важнее подписки. */
    fun sortType(userChoice: String?, subscription: String?): String =
        userChoice?.takeIf { it in SORT_TYPES } ?: subscriptionSort(subscription) ?: SORT_WITHOUT

    /** Что реально задала подписка (для строки «из подписки: …»); null — не задавала. */
    fun sortFromSubscription(userChoice: String?, subscription: String?): String? =
        if (userChoice == null) subscriptionSort(subscription) else null

    /** ping-type из подписки → значение экрана «Пинг»; null — не передан или неизвестен. */
    fun subscriptionPingMethod(raw: String?): String? = when (raw?.trim()?.lowercase()) {
        "tcp", "direct" -> "tcp"
        "icmp" -> "icmp"
        "tunnel" -> "tunnel"
        "proxy-get", "get" -> "proxy-get"
        "proxy", "proxy-head", "head" -> "proxy-head"
        else -> null
    }

    /** Тип замера: явный выбор пользователя важнее подписки. */
    fun pingMethod(userChoice: String?, subscription: String?, default: String): String =
        userChoice?.takeIf { it in PING_METHODS }
            ?: subscriptionPingMethod(subscription)
            ?: default

    /** Вид результата пинга (время/иконка): подписка не перебивает выбор пользователя. */
    fun pingResult(userChoice: String?, subscription: String?, default: String): String =
        userChoice?.takeIf { it in PING_RESULTS }
            ?: subscription?.trim()?.lowercase()?.takeIf { it in PING_RESULTS }
            ?: default

    /**
     * Автообновление провайдера включено: интервал из подписки (`Profile-Update-Interval`)
     * учитывается, пока подписка не передала `auto_update=false`;
     * отсутствие флага не отменяет уже сохранённый интервал.
     */
    fun providerAutoUpdates(provider: Provider): Boolean {
        val flagTransmitted = provider.features.containsKey(Features.AUTO_UPDATE)
        return provider.updateIntervalMinutes > 0 &&
            (!flagTransmitted || provider.isFeatureEnabled(Features.AUTO_UPDATE))
    }

    /** Интервал автообновления из подписки в минутах (минимальный среди провайдеров); null — не задан. */
    fun subscriptionAutoUpdateMinutes(providers: List<Provider>): Int? =
        providers.filter { providerAutoUpdates(it) }.minOfOrNull { it.updateIntervalMinutes }

    /** Действующий интервал в минутах: 0 и null у пользователя значат «как в подписке». */
    fun autoUpdateMinutes(userChoice: Int?, subscription: Int?): Int =
        userChoice?.takeIf { it > 0 } ?: subscription?.takeIf { it > 0 } ?: 0
}
