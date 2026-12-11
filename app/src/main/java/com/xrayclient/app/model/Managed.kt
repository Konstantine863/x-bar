package com.xrayclient.app.model

import androidx.annotation.StringRes
import com.xrayclient.app.R

/**
 * Параметры управления приложением из подписки
 * (app-management).
 *
 * Храним сырые значения в Provider.params; применяем только те, что реально
 * умеем на Android, остальные пишем в лог при подключении.
 */
object Managed {
    // Подписка и профиль
    const val PROFILE_TITLE = "profile-title"
    const val PROFILE_UPDATE_INTERVAL = "profile-update-interval"
    const val PROFILE_WEB_PAGE_URL = "profile-web-page-url"
    const val SUPPORT_URL = "support-url"
    const val SUBSCRIPTION_USERINFO = "subscription-userinfo"
    const val ANNOUNCE = "announce"
    const val HIDE_SETTINGS = "hide-settings"
    const val SUBSCRIPTION_PIN = "subscription-pin"
    const val SUBSCRIPTIONS_COLLAPSE = "subscriptions-collapse"
    const val SUBSCRIPTIONS_EXPAND_NOW = "subscriptions-expand-now"
    const val SUBSCRIPTIONS_SORT_TYPE = "subscriptions-sort-type"
    const val SUBSCRIPTION_AUTOCONNECT = "subscription-autoconnect"
    const val SUBSCRIPTION_AUTOCONNECT_TYPE = "subscription-autoconnect-type"
    const val SUBSCRIPTION_PING_ON_OPEN = "subscription-ping-onopen-enabled"
    const val SUBSCRIPTION_AUTO_UPDATE = "subscription-auto-update-enable"

    // Прокси и ядро
    const val PROXY_ENABLE = "proxy-enable"
    const val APP_AUTO_START = "app-auto-start"
    const val PING_TYPE = "ping-type"
    const val PING_RESULT = "ping-result"
    const val MUX_ENABLE = "mux-enable"
    const val MUX_TCP = "mux-tcp-connections"
    const val MUX_QUIC = "mux-quic"
    const val MUX_XUDP = "mux-xudp"
    const val CUSTOM_CONFIG = "custom-tunnel-config"
    const val SOCKS_AUTH_MODE = "socks-auth-mode"
    const val SOCKS_AUTH_USER = "socks-auth-user"
    const val SOCKS_AUTH_PASSWORD = "socks-auth-password"
    const val TUN_ENABLE = "tun-enable"
    const val CHECK_URL = "check-url-via-proxy"

    // Маршрутизация Android
    const val INCLUDE_ALL = "include-all-networks-enable"
    const val EXCLUDE_LOCAL = "exclude-local-networks-enable"
    const val EXCLUDE_ROUTES = "exclude-routes"
    const val PER_APP_MODE = "per-app-proxy-mode"
    const val PER_APP_LIST = "per-app-proxy-list"
    const val PER_APP_BYPASS = "per-app-proxy-list-invert"

    // Ключи, которые шлют панели (Remnawave/INCY) сверх app-management.
    const val HIDE_URL = "hide-url"
    const val ROUTING = "routing"
    const val REFILL_DATE = "subscription-refill-date"
    const val CONTENT_DISPOSITION = "content-disposition"
    const val PROVIDER_ID_KEY = "providerid"
    const val X_HWID_ACTIVE = "x-hwid-active"
    const val X_HWID_NOT_SUPPORTED = "x-hwid-not-supported"
    const val X_HWID_LIMIT = "x-hwid-max-devices-reached"

    // Фрагментирование TLS-handshake из app-management подписки.
    const val FRAGMENTATION_ENABLE = "fragmentation-enable"
    const val FRAGMENTATION_LENGTH = "fragmentation-length"
    const val FRAGMENTATION_INTERVAL = "fragmentation-interval"
    const val FRAGMENTATION_PACKETS = "fragmentation-packets"

    /** Параметры, которые приложение применяет (для них показываем переключатель в настройках). */
    val APPLIED = listOf(
        ANNOUNCE,
        PROXY_ENABLE,
        APP_AUTO_START,
        PING_TYPE,
        PING_RESULT,
        SUBSCRIPTION_AUTOCONNECT,
        SUBSCRIPTION_AUTOCONNECT_TYPE,
        SUBSCRIPTION_PING_ON_OPEN,
        SUBSCRIPTIONS_COLLAPSE,
        SUBSCRIPTIONS_SORT_TYPE,
        SUBSCRIPTION_PIN,
        MUX_ENABLE,
        CUSTOM_CONFIG,
        SOCKS_AUTH_MODE,
        TUN_ENABLE,
        CHECK_URL,
        INCLUDE_ALL,
        EXCLUDE_LOCAL,
        EXCLUDE_ROUTES,
        PER_APP_MODE,
        PER_APP_LIST
    ).toSet()

    /** Порядок показа в настройках: сначала информационные, затем управляющие. */
    val ORDER = listOf(
        ANNOUNCE,
        PROFILE_TITLE,
        PROFILE_UPDATE_INTERVAL,
        PROFILE_WEB_PAGE_URL,
        SUPPORT_URL,
        SUBSCRIPTION_USERINFO,
        PROXY_ENABLE,
        SUBSCRIPTION_AUTOCONNECT,
        SUBSCRIPTION_AUTOCONNECT_TYPE,
        SUBSCRIPTION_PING_ON_OPEN,
        SUBSCRIPTIONS_COLLAPSE,
        SUBSCRIPTIONS_SORT_TYPE,
        SUBSCRIPTION_PIN,
        PING_TYPE,
        PING_RESULT,
        MUX_ENABLE,
        MUX_TCP,
        MUX_QUIC,
        MUX_XUDP,
        SOCKS_AUTH_MODE,
        SOCKS_AUTH_USER,
        SOCKS_AUTH_PASSWORD,
        TUN_ENABLE,
        CUSTOM_CONFIG,
        CHECK_URL,
        INCLUDE_ALL,
        EXCLUDE_LOCAL,
        EXCLUDE_ROUTES,
        PER_APP_MODE,
        PER_APP_LIST,
        PER_APP_BYPASS,
        APP_AUTO_START
    )

    /** Известные ключи: остальные из ответа подписки игнорируем. */
    val ALL = APPLIED + setOf(
        PROFILE_TITLE,
        PROFILE_UPDATE_INTERVAL,
        PROFILE_WEB_PAGE_URL,
        SUPPORT_URL,
        SUBSCRIPTION_USERINFO,
        HIDE_SETTINGS,
        SUBSCRIPTIONS_EXPAND_NOW,
        MUX_TCP,
        MUX_QUIC,
        MUX_XUDP,
        SOCKS_AUTH_USER,
        SOCKS_AUTH_PASSWORD,
        PER_APP_BYPASS,
        HIDE_URL,
        ROUTING,
        REFILL_DATE,
        CONTENT_DISPOSITION,
        PROVIDER_ID_KEY,
        X_HWID_ACTIVE,
        X_HWID_NOT_SUPPORTED,
        X_HWID_LIMIT,
        FRAGMENTATION_ENABLE,
        FRAGMENTATION_LENGTH,
        FRAGMENTATION_INTERVAL,
        FRAGMENTATION_PACKETS
    )

    /** Человекочитаемые подписи для настроек. */
    @StringRes
    fun labelRes(key: String): Int? = when (key) {
        ANNOUNCE -> R.string.param_announce
        PROFILE_TITLE -> R.string.param_profile_title
        PROFILE_UPDATE_INTERVAL -> R.string.param_update_interval
        PROFILE_WEB_PAGE_URL -> R.string.param_web_page
        SUPPORT_URL -> R.string.param_support_url
        SUBSCRIPTION_USERINFO -> R.string.param_userinfo
        MUX_TCP -> R.string.param_mux_tcp
        MUX_QUIC -> R.string.param_mux_quic
        MUX_XUDP -> R.string.param_mux_xudp
        SOCKS_AUTH_USER -> R.string.param_socks_user
        SOCKS_AUTH_PASSWORD -> R.string.param_socks_password
        PER_APP_BYPASS -> R.string.param_per_app_invert
        PROXY_ENABLE -> R.string.param_proxy_enable
        APP_AUTO_START -> R.string.param_autostart
        PING_TYPE -> R.string.param_ping_type
        PING_RESULT -> R.string.param_ping_result
        SUBSCRIPTION_AUTOCONNECT -> R.string.param_autoconnect
        SUBSCRIPTION_AUTOCONNECT_TYPE -> R.string.param_autoconnect_type
        SUBSCRIPTION_PING_ON_OPEN -> R.string.param_ping_on_open
        SUBSCRIPTIONS_COLLAPSE -> R.string.param_collapse
        SUBSCRIPTIONS_SORT_TYPE -> R.string.param_sort
        SUBSCRIPTION_PIN -> R.string.param_pin
        MUX_ENABLE -> R.string.param_mux
        CUSTOM_CONFIG -> R.string.param_custom_config
        SOCKS_AUTH_MODE -> R.string.param_socks_auth
        TUN_ENABLE -> R.string.param_tun
        CHECK_URL -> R.string.param_check_url
        INCLUDE_ALL -> R.string.param_include_all
        EXCLUDE_LOCAL -> R.string.param_exclude_local
        EXCLUDE_ROUTES -> R.string.param_exclude_routes
        PER_APP_MODE -> R.string.param_per_app
        PER_APP_LIST -> R.string.param_per_app_list
        else -> null
    }

    /** Категории для группировки параметров подписки в настройках. */
    object Category {
        const val CONNECTION = "connection"
        const val PING = "ping"
        const val INTERFACE = "interface"
        const val SUBSCRIPTIONS = "subscriptions"
        const val OTHER = "other"

        val ORDER = listOf(CONNECTION, PING, INTERFACE, SUBSCRIPTIONS, OTHER)
    }

    fun category(key: String): String = when (key) {
        MUX_ENABLE, MUX_TCP, MUX_QUIC, MUX_XUDP, TUN_ENABLE, SOCKS_AUTH_MODE,
        SOCKS_AUTH_USER, SOCKS_AUTH_PASSWORD, CUSTOM_CONFIG, CHECK_URL,
        INCLUDE_ALL, EXCLUDE_LOCAL, EXCLUDE_ROUTES, PER_APP_MODE, PER_APP_LIST,
        PER_APP_BYPASS -> Category.CONNECTION
        PING_TYPE, PING_RESULT, SUBSCRIPTION_PING_ON_OPEN -> Category.PING
        ANNOUNCE, PROFILE_TITLE, PROFILE_WEB_PAGE_URL, SUPPORT_URL -> Category.INTERFACE
        PROFILE_UPDATE_INTERVAL, SUBSCRIPTIONS_COLLAPSE, SUBSCRIPTIONS_SORT_TYPE,
        SUBSCRIPTION_PIN, SUBSCRIPTION_AUTOCONNECT, SUBSCRIPTION_AUTOCONNECT_TYPE,
        PROXY_ENABLE, APP_AUTO_START, SUBSCRIPTION_USERINFO -> Category.SUBSCRIPTIONS
        else -> Category.OTHER
    }
}
