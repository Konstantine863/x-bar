package com.xrayclient.app.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Провайдер — одна подписка: ссылка, метаданные, лимиты и флаги функций.
 * Узлы провайдера хранятся в Server.providerId.
 */
@Serializable
data class Provider(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "",
    val title: String = "",
    val description: String = "",
    val supportUrl: String = "",
    val webPageUrl: String = "",
    val updateIntervalMinutes: Int = 0,
    val updatedAt: Long = 0L,
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L,
    val expireAt: Long = 0L,
    val pinned: Boolean = false,
    /** Позиция в списке провайдеров (перестановка вверх/вниз). */
    val order: Int = 0,
    /** Что передаёт подписка: ключ функции -> вкл/выкл. */
    val features: Map<String, Boolean> = emptyMap(),
    /** Функции, выключенные вручную; обновление подписки снимает флаг, если функция передана. */
    val disabledFeatures: List<String> = emptyList(),
    /** Сырые параметры управления приложением из подписки (см. Managed). */
    val params: Map<String, String> = emptyMap(),
    /** Параметры, выключенные вручную; обновление подписки снова их включает. */
    val disabledParams: List<String> = emptyList(),
    /** Готовые конфиги xray по группам (группа -> JSON): в них уже есть balancers/burstObservatory подписки. */
    val rawConfigs: Map<String, String> = emptyMap(),
    /** Резервные адреса подписки: если основной не ответил, пробуем следующий. */
    val backupUrls: List<String> = emptyList(),
    /** Примечания панели к статусу подписки (Remnawave custom remarks). */
    val statusRemarks: List<String> = emptyList()
) {
    /** Все адреса в порядке приоритета: основной, затем резервные. */
    val endpoints: List<String>
        get() = (listOf(url) + backupUrls).filter { it.isNotBlank() }.distinct()
    val used: Long get() = upload + download

    fun featureTransmitted(key: String): Boolean = features[key] == true

    fun isFeatureEnabled(key: String): Boolean = featureTransmitted(key) && key !in disabledFeatures

    fun param(key: String): String? = params[key]?.takeIf { it.isNotBlank() }

    fun paramBool(key: String): Boolean {
        val raw = param(key) ?: return false
        return raw == "1" || raw.equals("true", ignoreCase = true) || raw.equals("on", ignoreCase = true)
    }

    /** Параметр передан подпиской и не выключен вручную. */
    fun isParamEnabled(key: String): Boolean = params.containsKey(key) && key !in disabledParams
}

/** Ключи функций, которыми управляет подписка. */
object Features {
    const val NODE_LIST = "node_list"
    const val PROVIDER_LIST = "provider_list"
    const val RULE_LIST = "rule_list"
    const val BANNER = "banner"
    const val UPDATE_BUTTON = "update_button"
    /** Автообновление подписки (Profile-Update-Interval). */
    const val AUTO_UPDATE = "auto_update"

    /** Стабильный порядок для экрана настроек. */
    val ORDER = listOf(AUTO_UPDATE, NODE_LIST, PROVIDER_LIST, RULE_LIST, BANNER, UPDATE_BUTTON)
}
