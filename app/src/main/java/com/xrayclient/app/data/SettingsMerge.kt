package com.xrayclient.app.data

import com.xrayclient.app.model.Features
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Provider

/**
 * Правила слияния пользовательских настроек со значениями подписки.
 *
 * Подписка — источник истины: при каждом обновлении переданные ею ключи
 * перезаписывают сохранённые настройки (см. [settingsFromSubscription]).
 * Ключ, который подписка перестала передавать, оставляет последнее применённое
 * значение — не дефолт. Служебные значения (`without`, неизвестные типы)
 * применять нельзя: это дефолт, а не значение.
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

    /**
     * Сортировка из подписки для применения к сохранённым настройкам: «без сортировки»
     * тоже значение (переключатель встаёт на «Без сортировки»), а вот строка
     * «из подписки: …» для него не показывается — см. [sortFromSubscription].
     */
    fun subscriptionSortValue(raw: String?): String? {
        val value = raw?.trim()?.lowercase() ?: return null
        return if (value in SORT_TYPES) value else null
    }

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

    /**
     * Настройки, переданные подпиской: `null` — ключ не передан, значит действует
     * последнее применённое значение (а не дефолт).
     */
    data class SubscriptionSettings(
        val sortType: String? = null,
        val pingMethod: String? = null,
        val pingResult: String? = null,
        val collapse: Boolean? = null,
        val pingOnOpen: Boolean? = null,
        val perAppMode: String? = null,
        val perAppList: Set<String>? = null,
        val autoUpdateMinutes: Int? = null
    )

    /**
     * Что подписка передала в этот раз. Применяется к DataStore на каждом обновлении,
     * поэтому значения подписки переживают выбор пользователя, сделанный между обновлениями.
     */
    fun settingsFromSubscription(provider: Provider): SubscriptionSettings = SubscriptionSettings(
        sortType = subscriptionSortValue(provider.param(Managed.SUBSCRIPTIONS_SORT_TYPE)),
        pingMethod = subscriptionPingMethod(provider.param(Managed.PING_TYPE)),
        pingResult = provider.param(Managed.PING_RESULT)
            ?.takeIf { provider.isParamEnabled(Managed.PING_RESULT) }
            ?.trim()?.lowercase()?.takeIf { it in PING_RESULTS },
        collapse = provider.param(Managed.SUBSCRIPTIONS_COLLAPSE)
            ?.takeIf { provider.isParamEnabled(Managed.SUBSCRIPTIONS_COLLAPSE) }
            ?.let { provider.paramBool(Managed.SUBSCRIPTIONS_COLLAPSE) },
        pingOnOpen = provider.param(Managed.SUBSCRIPTION_PING_ON_OPEN)
            ?.takeIf { provider.isParamEnabled(Managed.SUBSCRIPTION_PING_ON_OPEN) }
            ?.let { provider.paramBool(Managed.SUBSCRIPTION_PING_ON_OPEN) },
        perAppMode = provider.param(Managed.PER_APP_MODE)
            ?.takeIf { provider.isParamEnabled(Managed.PER_APP_MODE) }
            ?.trim()?.lowercase()?.takeIf { it == "on" || it == "bypass" || it == "off" },
        perAppList = provider.param(Managed.PER_APP_LIST)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet(),
        // Interval из подписки (Profile-Update-Interval, часы → минуты).
        autoUpdateMinutes = subscriptionAutoUpdateMinutes(listOf(provider))
    )
}
