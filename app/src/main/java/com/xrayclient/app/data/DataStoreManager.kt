package com.xrayclient.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xrayclient.app.core.XrayBackend
import com.xrayclient.app.core.AnswerLevel
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import com.xrayclient.app.ui.theme.ThemeManager
import com.xrayclient.app.ui.tv.TvMode
import com.xrayclient.app.ui.tv.TvModeSetting
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "xray_settings")

class DataStoreManager(
    private val context: Context
) {
    companion object {
        private const val TAG = "DataStore"
        private val SERVERS_KEY = stringPreferencesKey("saved_servers")
        private val PROVIDERS_KEY = stringPreferencesKey("providers")
        private val DARK_MODE_KEY = booleanPreferencesKey("dark_mode")
        private val AUTO_START_KEY = booleanPreferencesKey("auto_start")
    private val WATCHDOG_KEY = booleanPreferencesKey("watchdog_enabled")

    // Что показывать в строке уведомления (каждый пункт — отдельной строкой).
    private val NOTIF_SPEED_KEY = booleanPreferencesKey("notif_speed")
    private val NOTIF_TRAFFIC_KEY = booleanPreferencesKey("notif_traffic")
    private val NOTIF_CONNECTION_KEY = booleanPreferencesKey("notif_connection")
    private val NOTIF_DURATION_KEY = booleanPreferencesKey("notif_duration")
private val NOTIF_IP_KEY = booleanPreferencesKey("notif_ip")
        private val VPN_MODE_KEY = booleanPreferencesKey("vpn_mode")
        private val THEME_KEY = stringPreferencesKey("theme")
        private val THEME_REVISION_KEY = intPreferencesKey("theme_seasonal_revision")
    private val VERBOSE_LOGGING_KEY = booleanPreferencesKey("verbose_logging")
        private val BACKGROUND_MODE_KEY = stringPreferencesKey("background_mode")
        private val BACKGROUND_URI_KEY = stringPreferencesKey("background_uri")
        private val BACKGROUND_DIM_KEY = stringPreferencesKey("background_dim")
        private val BACKGROUND_IMAGE_OPACITY_KEY = stringPreferencesKey("background_image_opacity")
        private val BACKGROUND_IMAGE_SCALE_KEY = stringPreferencesKey("background_image_scale")
        private val BACKGROUND_IMAGE_OFFSET_X_KEY = stringPreferencesKey("background_image_offset_x")
        private val BACKGROUND_IMAGE_OFFSET_Y_KEY = stringPreferencesKey("background_image_offset_y")
        private val BACKGROUND_IMAGE_ROTATION_KEY = stringPreferencesKey("background_image_rotation")
    private val USAGE_STATS_ENABLED_KEY = booleanPreferencesKey("usage_stats_enabled")
    private val USAGE_STATS_MODE_KEY = stringPreferencesKey("usage_stats_mode")
    private val FONT_SCALE_KEY = stringPreferencesKey("font_scale")
    private val TEXT_COLOR_KEY = stringPreferencesKey("text_color")
    private val MENU_TEXT_COLOR_KEY = stringPreferencesKey("menu_text_color")
    private val BACKGROUND_BLUR_KEY = booleanPreferencesKey("background_blur")
    private val BACKGROUND_ANIMATION_ENABLED_KEY = booleanPreferencesKey("background_animation_enabled")
    private val BACKGROUND_ANIMATION_SPEED_KEY = stringPreferencesKey("background_animation_speed")
    /** Пустая строка — встроенная палитра; иначе — ARGB единственного настраиваемого цвета. */
    private val BACKGROUND_ANIMATION_COLOR_KEY = stringPreferencesKey("background_animation_color")
        private val PING_MODE_KEY = stringPreferencesKey("ping_mode")
        private val PING_METHOD_KEY = stringPreferencesKey("ping_method")
        private val PING_VIAPROXY_KEY = stringPreferencesKey("ping_viaproxy_mode")
        private val PING_TIMEOUT_KEY = stringPreferencesKey("ping_timeout")
        private val PING_URL_KEY = stringPreferencesKey("ping_url")
        private val PING_RESULT_KEY = stringPreferencesKey("ping_result")
        private val SORT_TYPE_KEY = stringPreferencesKey("sort_type")
        private val AUTO_UPDATE_MINUTES_KEY = intPreferencesKey("auto_update_minutes")
        private val COLLAPSE_KEY = booleanPreferencesKey("collapse")
        private val PING_ON_OPEN_KEY = booleanPreferencesKey("ping_on_open")
    private val PING_ON_STARTUP_KEY = booleanPreferencesKey("ping_on_startup")
    private val PING_ON_CONNECT_KEY = booleanPreferencesKey("ping_on_connect")
    private val PING_ON_UPDATE_KEY = booleanPreferencesKey("ping_on_subscription_update")
        private val MUX_KEY = booleanPreferencesKey("mux_enable")
private val HIDE_CONNECT_KEY = booleanPreferencesKey("hide_connect_button")
private val PICKED_TARGET_KEY = stringPreferencesKey("picked_target")
        private val LAST_SERVER_KEY = stringPreferencesKey("last_server_id")
        private val HWID_KEY = stringPreferencesKey("hwid")
    /** Ключи, которые переживают сброс настроек (подписки и выбранное подключение). */
    private val PRESERVED_ON_SETTINGS_RESET = setOf("providers", "saved_servers", "picked_target", "last_server_id")
        private val TUNNEL_SOCKS_PORT_KEY = stringPreferencesKey("tunnel_socks_port")
        private val TUNNEL_HTTP_INBOUND_KEY = booleanPreferencesKey("tunnel_http_inbound")
        private val TUNNEL_HTTP_PORT_KEY = stringPreferencesKey("tunnel_http_port")
        private val TUNNEL_SOCKS_AUTH_KEY = booleanPreferencesKey("tunnel_socks_auth")
        private val TUNNEL_SOCKS_USER_KEY = stringPreferencesKey("tunnel_socks_user")
        private val TUNNEL_SOCKS_PASS_KEY = stringPreferencesKey("tunnel_socks_pass")
        private val TUNNEL_MUX_KEY = booleanPreferencesKey("tunnel_mux")
        private val TUNNEL_MUX_TCP_KEY = stringPreferencesKey("tunnel_mux_tcp")
        private val TUNNEL_MUX_XUDP_KEY = stringPreferencesKey("tunnel_mux_xudp")
        private val TUNNEL_MUX_QUIC_KEY = stringPreferencesKey("tunnel_mux_quic")
        private val TUNNEL_FRAGMENT_KEY = booleanPreferencesKey("tunnel_fragment")
        private val TUNNEL_SNIFFING_KEY = booleanPreferencesKey("tunnel_sniffing")
        private val TUNNEL_DNS_LOCAL_KEY = booleanPreferencesKey("tunnel_dns_local")
        private val TUNNEL_DNS_PORT_KEY = stringPreferencesKey("tunnel_dns_port")
        private val TUNNEL_DNS_JSON_KEY = booleanPreferencesKey("tunnel_dns_json")
        private val TUNNEL_DNS_IP_KEY = stringPreferencesKey("tunnel_dns_ip")
        private val TUNNEL_DNS_DOH_KEY = stringPreferencesKey("tunnel_dns_doh")
        private val TUNNEL_LAN_KEY = booleanPreferencesKey("tunnel_lan")
        private val TUNNEL_PER_APP_MODE_KEY = stringPreferencesKey("tunnel_per_app_mode")
        private val TUNNEL_PER_APP_LIST_KEY = stringSetPreferencesKey("tunnel_per_app_list")
        private val TUNNEL_PER_APP_VPN_KEY = stringSetPreferencesKey("tunnel_per_app_vpn_list")
        private val TUNNEL_PER_APP_DIRECT_KEY = stringSetPreferencesKey("tunnel_per_app_direct_list")
        private val TUNNEL_ROUTING_UA_KEY = stringPreferencesKey("tunnel_routing_ua")
        private val TUNNEL_CORE_KEY = stringPreferencesKey("tunnel_core")
        private val ASSISTANT_ANSWER_LEVEL_KEY = stringPreferencesKey("assistant_answer_level")
        private val SHOW_SUB_RULES_KEY = booleanPreferencesKey("show_subscription_rules")
        private val TV_MODE_KEY = stringPreferencesKey("tv_mode")

        // Режим разработчика и переопределения интерфейса.
        val DEV_MODE_KEY = booleanPreferencesKey("dev_mode")
        private val DEV_MENU_KEY = booleanPreferencesKey("dev_menu_enabled")
        private val DEV_SHOW_ALL_FEATURES_KEY = booleanPreferencesKey("dev_show_all_features")
        private val DEV_SHOW_RAW_PARAMS_KEY = booleanPreferencesKey("dev_show_raw_params")
        private val DEV_SHOW_DISABLED_PROVIDERS_KEY = booleanPreferencesKey("dev_show_disabled_providers")
        private val DEV_FORCE_NODE_LIST_KEY = booleanPreferencesKey("dev_force_node_list")
        private val DEV_FORCE_PROVIDER_LIST_KEY = booleanPreferencesKey("dev_force_provider_list")
        private val DEV_FORCE_RULE_LIST_KEY = booleanPreferencesKey("dev_force_rule_list")
        private val DEV_FORCE_BANNER_KEY = booleanPreferencesKey("dev_force_banner")
        private val DEV_FORCE_UPDATE_BUTTON_KEY = booleanPreferencesKey("dev_force_update_button")
        private val DEV_SHOW_MODEL_PROCESS_KEY = booleanPreferencesKey("dev_show_model_process")
        private val DEFAULT_THEME = ThemeManager.defaultTheme.name
        const val DEFAULT_BACKGROUND_MODE = "default"
        const val DEFAULT_BACKGROUND_URI = ""
        const val DEFAULT_BACKGROUND_DIM = 0.45f
        const val DEFAULT_BACKGROUND_BLUR = false
        const val DEFAULT_BACKGROUND_IMAGE_OPACITY = 1f
        const val DEFAULT_BACKGROUND_IMAGE_SCALE = 1f
        const val DEFAULT_BACKGROUND_IMAGE_ROTATION = 0f
        const val DEFAULT_BACKGROUND_ANIMATION_ENABLED = true
        const val DEFAULT_BACKGROUND_ANIMATION_SPEED = 1f
        private const val DEFAULT_PING_MODE = "group"
        private const val DEFAULT_SORT_TYPE = "without"
        const val DEFAULT_PING_METHOD = "proxy-head"
        const val DEFAULT_PING_VIAPROXY = "double"
        const val DEFAULT_PING_TIMEOUT = "5"
        const val DEFAULT_PING_URL = "https://www.gstatic.com/generate_204"
        const val DEFAULT_PING_RESULT = "time"
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun saveDarkMode(enabled: Boolean) {
        AppLog.d(TAG, "saveDarkMode($enabled)")
        context.dataStore.edit { it[DARK_MODE_KEY] = enabled }
    }

    suspend fun loadDarkMode(): Boolean {
        val stored = context.dataStore.data.first()[DARK_MODE_KEY]
        val value = stored ?: false
        AppLog.d(TAG, "loadDarkMode -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun saveAutoStart(enabled: Boolean) {
        AppLog.d(TAG, "saveAutoStart($enabled)")
        context.dataStore.edit { it[AUTO_START_KEY] = enabled }
    }

    suspend fun loadAutoStart(): Boolean {
        val stored = context.dataStore.data.first()[AUTO_START_KEY]
        val value = stored ?: false
        AppLog.d(TAG, "loadAutoStart -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    /** Watchdog: переподключаться, если трафик перестал идти (по умолчанию выключен). */
    suspend fun saveWatchdogEnabled(enabled: Boolean) {
        AppLog.d(TAG, "saveWatchdogEnabled($enabled)")
        context.dataStore.edit { it[WATCHDOG_KEY] = enabled }
    }

    suspend fun loadWatchdogEnabled(): Boolean {
        val value = context.dataStore.data.first()[WATCHDOG_KEY] ?: false
        AppLog.d(TAG, "loadWatchdogEnabled -> $value")
        return value
    }

    /** Какие строки показывать в уведомлении. По умолчанию — все. */
    data class NotificationLines(
        val speed: Boolean = false,
        val traffic: Boolean = false,
        val connection: Boolean = false,
        val duration: Boolean = false,
        val ip: Boolean = false,
    )

    suspend fun saveNotificationLine(line: String, enabled: Boolean) {
        val key = when (line) {
            "speed" -> NOTIF_SPEED_KEY
            "traffic" -> NOTIF_TRAFFIC_KEY
            "connection" -> NOTIF_CONNECTION_KEY
            "duration" -> NOTIF_DURATION_KEY
            "ip" -> NOTIF_IP_KEY
            else -> return
        }
        AppLog.d(TAG, "saveNotificationLine($line=$enabled)")
        context.dataStore.edit { it[key] = enabled }
    }

    suspend fun loadNotificationLines(): NotificationLines {
        val prefs = context.dataStore.data.first()
        val lines = NotificationLines(
            speed = prefs[NOTIF_SPEED_KEY] ?: false,
            traffic = prefs[NOTIF_TRAFFIC_KEY] ?: false,
            connection = prefs[NOTIF_CONNECTION_KEY] ?: false,
            duration = prefs[NOTIF_DURATION_KEY] ?: false,
            ip = prefs[NOTIF_IP_KEY] ?: false,
        )
        AppLog.d(TAG, "loadNotificationLines -> speed=${lines.speed}, traffic=${lines.traffic}, " +
            "connection=${lines.connection}, duration=${lines.duration}")
        return lines
    }

    suspend fun saveVpnMode(enabled: Boolean) {
        AppLog.d(TAG, "saveVpnMode($enabled)")
        context.dataStore.edit { it[VPN_MODE_KEY] = enabled }
    }

    suspend fun loadVpnMode(): Boolean {
        val stored = context.dataStore.data.first()[VPN_MODE_KEY]
        val value = stored ?: true
        AppLog.d(TAG, "loadVpnMode -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    /** Настройка «Режим ТВ»: auto по умолчанию, телефон без изменений. */
    val tvMode: Flow<TvModeSetting> = context.dataStore.data.map { prefs ->
        TvMode.parse(prefs[TV_MODE_KEY])
    }

    suspend fun saveTvMode(setting: TvModeSetting) {
        AppLog.d(TAG, "saveTvMode(" + TvMode.serialize(setting) + ")")
        context.dataStore.edit { it[TV_MODE_KEY] = TvMode.serialize(setting) }
    }

    suspend fun loadTvMode(): TvModeSetting =
        TvMode.parse(context.dataStore.data.first()[TV_MODE_KEY])

    suspend fun saveTheme(name: String) {
        AppLog.d(TAG, "saveTheme(\"$name\")")
        context.dataStore.edit {
            it[THEME_KEY] = name
            it[THEME_REVISION_KEY] = ThemeManager.THEME_DEFAULT_REVISION
        }
    }

    suspend fun saveVerboseLogging(enabled: Boolean) {
        AppLog.d(TAG, "saveVerboseLogging($enabled)")
        context.dataStore.edit { it[VERBOSE_LOGGING_KEY] = enabled }
    }

    suspend fun loadVerboseLogging(): Boolean {
        val stored = context.dataStore.data.first()[VERBOSE_LOGGING_KEY]
        return stored ?: true
    }

    suspend fun loadTheme(): String {
        val prefs = context.dataStore.data.first()
        // Один раз после обновления ставим «Ретро-открытку» даже тем, кто раньше выбирал другую тему.
        // Дальнейший выбор пользователя сохраняется: ревизия не меняется.
        val (value, migrated) = ThemeManager.resolveTheme(
            prefs[THEME_KEY],
            prefs[THEME_REVISION_KEY] ?: 0
        )
        if (migrated) {
            context.dataStore.edit {
                it[THEME_KEY] = value
                it[THEME_REVISION_KEY] = ThemeManager.THEME_DEFAULT_REVISION
            }
            AppLog.i(TAG, "loadTheme -> \"$value\" (новая тема по умолчанию)")
        } else {
            AppLog.d(TAG, "loadTheme -> \"$value\"${if (prefs[THEME_KEY] == null) " (default)" else ""}")
        }
        return value
    }

    suspend fun saveBackgroundMode(mode: String) {
        AppLog.d(TAG, "saveBackgroundMode(\"$mode\")")
        context.dataStore.edit { it[BACKGROUND_MODE_KEY] = mode }
    }

    suspend fun loadBackgroundMode(): String {
        val stored = context.dataStore.data.first()[BACKGROUND_MODE_KEY]
        val value = stored ?: DEFAULT_BACKGROUND_MODE
        AppLog.d(TAG, "loadBackgroundMode -> \"$value\"${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun saveBackgroundUri(uri: String) {
        AppLog.d(TAG, "saveBackgroundUri(\"$uri\")")
        context.dataStore.edit { it[BACKGROUND_URI_KEY] = uri }
    }

    suspend fun loadBackgroundUri(): String {
        val stored = context.dataStore.data.first()[BACKGROUND_URI_KEY]
        val value = stored ?: DEFAULT_BACKGROUND_URI
        AppLog.d(TAG, "loadBackgroundUri -> \"$value\"${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun saveBackgroundDim(dim: Float) {
        val value = dim.coerceIn(0f, 0.8f)
        AppLog.d(TAG, "saveBackgroundDim($value)")
        context.dataStore.edit { it[BACKGROUND_DIM_KEY] = value.toString() }
    }

    suspend fun loadBackgroundDim(): Float {
        val stored = context.dataStore.data.first()[BACKGROUND_DIM_KEY]
        val value = stored?.toFloatOrNull()?.coerceIn(0f, 1f) ?: DEFAULT_BACKGROUND_DIM
        AppLog.d(TAG, "loadBackgroundDim -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun saveFontScale(scale: Float) {
        val value = scale.coerceIn(0.85f, 1.35f)
        AppLog.d(TAG, "saveFontScale($value)")
        context.dataStore.edit { it[FONT_SCALE_KEY] = value.toString() }
    }

    suspend fun loadFontScale(): Float {
        val stored = context.dataStore.data.first()[FONT_SCALE_KEY]
        val value = stored?.toFloatOrNull()?.coerceIn(0.85f, 1.35f) ?: 1f
        AppLog.d(TAG, "loadFontScale -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    /** Цвет основного текста; -1 — как в теме. */
    suspend fun saveTextColor(argb: Int) {
        AppLog.d(TAG, "saveTextColor(0x${argb.toUInt().toString(16)})")
        context.dataStore.edit { it[TEXT_COLOR_KEY] = argb.toString() }
    }

    suspend fun saveMenuTextColor(argb: Int) {
        context.dataStore.edit { it[MENU_TEXT_COLOR_KEY] = argb.toString() }
    }

    suspend fun loadMenuTextColor(): Int {
        val stored = context.dataStore.data.first()[MENU_TEXT_COLOR_KEY]
        val value = stored?.toIntOrNull() ?: -1
        AppLog.d(TAG, "loadMenuTextColor -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun loadTextColor(): Int {
        val stored = context.dataStore.data.first()[TEXT_COLOR_KEY]
        val value = stored?.toIntOrNull() ?: -1
        AppLog.d(TAG, "loadTextColor -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun saveBackgroundBlur(enabled: Boolean) {
        AppLog.d(TAG, "saveBackgroundBlur($enabled)")
        context.dataStore.edit { it[BACKGROUND_BLUR_KEY] = enabled }
    }

    suspend fun loadBackgroundBlur(): Boolean {
        val stored = context.dataStore.data.first()[BACKGROUND_BLUR_KEY]
        val value = stored ?: DEFAULT_BACKGROUND_BLUR
        AppLog.d(TAG, "loadBackgroundBlur -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun saveBackgroundImageOpacity(value: Float) = saveStringPref(
        BACKGROUND_IMAGE_OPACITY_KEY, value.coerceIn(0f, 1f).toString())

    suspend fun loadBackgroundImageOpacity(): Float = stringPref(
        BACKGROUND_IMAGE_OPACITY_KEY, DEFAULT_BACKGROUND_IMAGE_OPACITY.toString()
    ).toFloatOrNull()?.coerceIn(0f, 1f) ?: DEFAULT_BACKGROUND_IMAGE_OPACITY

    suspend fun saveBackgroundImageScale(value: Float) = saveStringPref(
        BACKGROUND_IMAGE_SCALE_KEY, value.coerceIn(1f, 3f).toString())

    suspend fun loadBackgroundImageScale(): Float = stringPref(
        BACKGROUND_IMAGE_SCALE_KEY, DEFAULT_BACKGROUND_IMAGE_SCALE.toString()
    ).toFloatOrNull()?.coerceIn(1f, 3f) ?: DEFAULT_BACKGROUND_IMAGE_SCALE

    suspend fun saveBackgroundImageOffsetX(value: Float) = saveStringPref(
        BACKGROUND_IMAGE_OFFSET_X_KEY, value.coerceIn(-1f, 1f).toString())

    suspend fun loadBackgroundImageOffsetX(): Float = stringPref(
        BACKGROUND_IMAGE_OFFSET_X_KEY, "0.0"
    ).toFloatOrNull()?.coerceIn(-1f, 1f) ?: 0f

    suspend fun saveBackgroundImageOffsetY(value: Float) = saveStringPref(
        BACKGROUND_IMAGE_OFFSET_Y_KEY, value.coerceIn(-1f, 1f).toString())

    suspend fun loadBackgroundImageOffsetY(): Float = stringPref(
        BACKGROUND_IMAGE_OFFSET_Y_KEY, "0.0"
    ).toFloatOrNull()?.coerceIn(-1f, 1f) ?: 0f

    suspend fun saveBackgroundImageRotation(value: Float) = saveStringPref(
        BACKGROUND_IMAGE_ROTATION_KEY, value.coerceIn(-180f, 180f).toString())

    suspend fun loadBackgroundImageRotation(): Float = stringPref(
        BACKGROUND_IMAGE_ROTATION_KEY, "0.0"
    ).toFloatOrNull()?.coerceIn(-180f, 180f) ?: 0f

    suspend fun saveBackgroundAnimationEnabled(enabled: Boolean) = saveBoolPref(BACKGROUND_ANIMATION_ENABLED_KEY, enabled)
    suspend fun loadBackgroundAnimationEnabled(): Boolean = boolPref(BACKGROUND_ANIMATION_ENABLED_KEY, DEFAULT_BACKGROUND_ANIMATION_ENABLED)
    suspend fun saveBackgroundAnimationSpeed(speed: Float) = saveStringPref(
        BACKGROUND_ANIMATION_SPEED_KEY, speed.coerceIn(com.xrayclient.app.ui.theme.MIN_ANIMATION_SPEED, com.xrayclient.app.ui.theme.MAX_ANIMATION_SPEED).toString())
    suspend fun loadBackgroundAnimationSpeed(): Float = stringPref(
        BACKGROUND_ANIMATION_SPEED_KEY, DEFAULT_BACKGROUND_ANIMATION_SPEED.toString()
    ).toFloatOrNull()?.coerceIn(com.xrayclient.app.ui.theme.MIN_ANIMATION_SPEED, com.xrayclient.app.ui.theme.MAX_ANIMATION_SPEED) ?: DEFAULT_BACKGROUND_ANIMATION_SPEED
    suspend fun saveBackgroundAnimationColor(argb: Int?) = saveStringPref(
        BACKGROUND_ANIMATION_COLOR_KEY, argb?.let { (it or 0xFF000000.toInt()).toString() }.orEmpty())
    suspend fun loadBackgroundAnimationColor(): Int? = stringPref(BACKGROUND_ANIMATION_COLOR_KEY, "")
        .toIntOrNull()?.let { it or 0xFF000000.toInt() }

    suspend fun loadUsageStatsEnabled(): Boolean = boolPref(USAGE_STATS_ENABLED_KEY, false)

    suspend fun saveUsageStatsEnabled(enabled: Boolean) = saveBoolPref(USAGE_STATS_ENABLED_KEY, enabled)

    suspend fun loadUsageStatsMode(): String = stringPref(USAGE_STATS_MODE_KEY, "simple")

    suspend fun saveUsageStatsMode(mode: String) {
        saveStringPref(USAGE_STATS_MODE_KEY, if (mode == "detailed") "detailed" else "simple")
    }

    suspend fun savePingMode(mode: String) {
        AppLog.d(TAG, "savePingMode(\"$mode\")")
        context.dataStore.edit { it[PING_MODE_KEY] = mode }
    }

    suspend fun loadPingMode(): String {
        val stored = context.dataStore.data.first()[PING_MODE_KEY]
        val value = stored ?: DEFAULT_PING_MODE
        AppLog.d(TAG, "loadPingMode -> \"$value\"${if (stored == null) " (default)" else ""}")
        return value
    }

    suspend fun savePingMethod(method: String) = saveStringPref(PING_METHOD_KEY, method)

    /** Тип пинга, выбранный пользователем; null — не выбирал (действует подписка или дефолт). */
    suspend fun loadPingMethodOrNull(): String? {
        val stored = context.dataStore.data.first()[PING_METHOD_KEY]
        AppLog.d(TAG, "loadPingMethodOrNull -> ${stored ?: "не выбран"}")
        return stored
    }

    suspend fun loadPingMethod(): String = loadPingMethodOrNull() ?: DEFAULT_PING_METHOD

    suspend fun savePingViaProxyMode(mode: String) = saveStringPref(PING_VIAPROXY_KEY, mode)

    suspend fun loadPingViaProxyMode(): String = stringPref(PING_VIAPROXY_KEY, DEFAULT_PING_VIAPROXY)

    suspend fun savePingTimeout(seconds: String) = saveStringPref(PING_TIMEOUT_KEY, seconds)

    suspend fun loadPingTimeout(): String = stringPref(PING_TIMEOUT_KEY, DEFAULT_PING_TIMEOUT)

    suspend fun savePingUrl(url: String) = saveStringPref(PING_URL_KEY, url)

    suspend fun loadPingUrl(): String = stringPref(PING_URL_KEY, DEFAULT_PING_URL)

    suspend fun savePingResult(result: String) = saveStringPref(PING_RESULT_KEY, result)

    /** Вид результата пинга, выбранный пользователем; null — не выбирал. */
    suspend fun loadPingResultOrNull(): String? {
        val stored = context.dataStore.data.first()[PING_RESULT_KEY]
        AppLog.d(TAG, "loadPingResultOrNull -> ${stored ?: "не выбран"}")
        return stored
    }

    suspend fun loadPingResult(): String = loadPingResultOrNull() ?: DEFAULT_PING_RESULT

    suspend fun saveSortType(type: String) {
        AppLog.d(TAG, "saveSortType(\"$type\")")
        context.dataStore.edit { it[SORT_TYPE_KEY] = type }
    }

    /** Сортировка, выбранная пользователем; null — не выбирал. */
    suspend fun loadSortTypeOrNull(): String? {
        val stored = context.dataStore.data.first()[SORT_TYPE_KEY]
        AppLog.d(TAG, "loadSortTypeOrNull -> ${stored ?: "не выбран"}")
        return stored
    }

    suspend fun loadSortType(): String = loadSortTypeOrNull() ?: DEFAULT_SORT_TYPE

    suspend fun saveCollapse(enabled: Boolean) {
        AppLog.d(TAG, "saveCollapse($enabled)")
        context.dataStore.edit { it[COLLAPSE_KEY] = enabled }
    }

    /** Интервал автообновления в минутах; 0 — брать из подписки. */
    suspend fun saveAutoUpdateMinutes(minutes: Int) {
        AppLog.d(TAG, "saveAutoUpdateMinutes($minutes)")
        context.dataStore.edit { it[AUTO_UPDATE_MINUTES_KEY] = minutes }
    }

    /** Интервал, заданный пользователем; null — не задавал (брать из подписки). */
    suspend fun loadAutoUpdateMinutesOrNull(): Int? =
        context.dataStore.data.first()[AUTO_UPDATE_MINUTES_KEY]

    suspend fun loadAutoUpdateMinutes(): Int = loadAutoUpdateMinutesOrNull() ?: 0

    suspend fun loadShowSubRules(): Boolean {
        val value = context.dataStore.data.first()[SHOW_SUB_RULES_KEY] ?: false
        AppLog.d(TAG, "loadShowSubRules -> $value")
        return value
    }

    suspend fun saveShowSubRules(enabled: Boolean) {
        AppLog.d(TAG, "saveShowSubRules($enabled)")
        context.dataStore.edit { it[SHOW_SUB_RULES_KEY] = enabled }
    }

    // ------------------------------------------------------------ режим разработчика

    suspend fun saveDevMode(enabled: Boolean) = saveBoolPref(DEV_MODE_KEY, enabled)

    suspend fun loadDevMode(): Boolean = boolPref(DEV_MODE_KEY, false)

    suspend fun saveDevMenuEnabled(enabled: Boolean) = saveBoolPref(DEV_MENU_KEY, enabled)

    /** Меню разработчика показывается только если включено и сам режим разработчика. */
    suspend fun loadDevMenuEnabled(): Boolean = boolPref(DEV_MENU_KEY, true)

    suspend fun saveDevShowAllFeatures(enabled: Boolean) =
        saveBoolPref(DEV_SHOW_ALL_FEATURES_KEY, enabled)

    suspend fun loadDevShowAllFeatures(): Boolean = boolPref(DEV_SHOW_ALL_FEATURES_KEY, false)

    suspend fun saveDevShowRawParams(enabled: Boolean) =
        saveBoolPref(DEV_SHOW_RAW_PARAMS_KEY, enabled)

    suspend fun loadDevShowRawParams(): Boolean = boolPref(DEV_SHOW_RAW_PARAMS_KEY, false)

    suspend fun saveDevShowDisabledProviders(enabled: Boolean) =
        saveBoolPref(DEV_SHOW_DISABLED_PROVIDERS_KEY, enabled)

    suspend fun loadDevShowDisabledProviders(): Boolean =
        boolPref(DEV_SHOW_DISABLED_PROVIDERS_KEY, false)

    suspend fun saveDevForceNodeList(enabled: Boolean) =
        saveBoolPref(DEV_FORCE_NODE_LIST_KEY, enabled)

    suspend fun loadDevForceNodeList(): Boolean = boolPref(DEV_FORCE_NODE_LIST_KEY, false)

    suspend fun saveDevForceProviderList(enabled: Boolean) =
        saveBoolPref(DEV_FORCE_PROVIDER_LIST_KEY, enabled)

    suspend fun loadDevForceProviderList(): Boolean = boolPref(DEV_FORCE_PROVIDER_LIST_KEY, false)

    suspend fun saveDevForceRuleList(enabled: Boolean) =
        saveBoolPref(DEV_FORCE_RULE_LIST_KEY, enabled)

    suspend fun loadDevForceRuleList(): Boolean = boolPref(DEV_FORCE_RULE_LIST_KEY, false)

    suspend fun saveDevForceBanner(enabled: Boolean) = saveBoolPref(DEV_FORCE_BANNER_KEY, enabled)

    suspend fun loadDevForceBanner(): Boolean = boolPref(DEV_FORCE_BANNER_KEY, false)

    suspend fun saveDevForceUpdateButton(enabled: Boolean) =
        saveBoolPref(DEV_FORCE_UPDATE_BUTTON_KEY, enabled)

    suspend fun loadDevForceUpdateButton(): Boolean = boolPref(DEV_FORCE_UPDATE_BUTTON_KEY, false)

    /** Режим разработчика: показывать в помощнике панель процесса обработки запроса моделью. */
    suspend fun saveDevShowModelProcess(enabled: Boolean) =
        saveBoolPref(DEV_SHOW_MODEL_PROCESS_KEY, enabled)

    suspend fun loadDevShowModelProcess(): Boolean = boolPref(DEV_SHOW_MODEL_PROCESS_KEY, false)

    /** Сворачивание провайдеров, выбранное пользователем; null — не выбирал (действует подписка). */
    suspend fun loadCollapseOrNull(): Boolean? =
        context.dataStore.data.first()[COLLAPSE_KEY]

    suspend fun loadCollapse(): Boolean = loadCollapseOrNull() ?: true

    suspend fun savePingOnOpen(enabled: Boolean) {
        AppLog.d(TAG, "savePingOnOpen($enabled)")
        context.dataStore.edit { it[PING_ON_OPEN_KEY] = enabled }
    }

    suspend fun loadPingOnOpen(): Boolean {
        val stored = context.dataStore.data.first()[PING_ON_OPEN_KEY]
        val value = stored ?: false
        AppLog.d(TAG, "loadPingOnOpen -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    /**
     * Применяет настройки, переданные подпиской: переданные ключи перезаписывают
     * сохранённые, отсутствующие — не трогают (остаётся последнее применённое значение).
     */
    suspend fun applySubscriptionSettings(settings: SettingsMerge.SubscriptionSettings) {
        AppLog.i(
            TAG,
            "[SUB] настройки из подписки: sort=${settings.sortType}, ping=${settings.pingMethod}," +
                " ping-result=${settings.pingResult}, collapse=${settings.collapse}," +
                " ping-onopen=${settings.pingOnOpen}, per-app=${settings.perAppMode}," +
                " apps=${settings.perAppList?.size}, auto=${settings.autoUpdateMinutes}"
        )
        settings.sortType?.let { saveSortType(it) }
        settings.pingMethod?.let { savePingMethod(it) }
        settings.pingResult?.let { savePingResult(it) }
        settings.collapse?.let { saveCollapse(it) }
        settings.pingOnOpen?.let { savePingOnOpen(it) }
        settings.perAppMode?.let { savePerAppMode(it) }
        settings.perAppList?.let { savePerAppList(it) }
        settings.autoUpdateMinutes?.let { saveAutoUpdateMinutes(it) }
    }

    /** Пинг всех провайдеров при запуске приложения. По умолчанию выключен. */
    suspend fun savePingOnStartup(enabled: Boolean) {
        AppLog.d(TAG, "savePingOnStartup($enabled)")
        context.dataStore.edit { it[PING_ON_STARTUP_KEY] = enabled }
    }

    suspend fun loadPingOnStartup(): Boolean = context.dataStore.data.first()[PING_ON_STARTUP_KEY] ?: false

    /** Пинг всех провайдеров при включении VPN. По умолчанию выключен. */
    suspend fun savePingOnConnect(enabled: Boolean) {
        AppLog.d(TAG, "savePingOnConnect($enabled)")
        context.dataStore.edit { it[PING_ON_CONNECT_KEY] = enabled }
    }

    suspend fun loadPingOnConnect(): Boolean = context.dataStore.data.first()[PING_ON_CONNECT_KEY] ?: false

    /** Пинг всех провайдеров после обновления подписки. По умолчанию выключен. */
    suspend fun savePingOnUpdate(enabled: Boolean) {
        AppLog.d(TAG, "savePingOnUpdate($enabled)")
        context.dataStore.edit { it[PING_ON_UPDATE_KEY] = enabled }
    }

    suspend fun loadPingOnUpdate(): Boolean = context.dataStore.data.first()[PING_ON_UPDATE_KEY] ?: false

    suspend fun saveMuxEnable(enabled: Boolean) {
        AppLog.d(TAG, "saveMuxEnable($enabled)")
        context.dataStore.edit { it[MUX_KEY] = enabled }
    }

    suspend fun loadMuxEnable(): Boolean {
        val stored = context.dataStore.data.first()[MUX_KEY]
        val value = stored ?: true
        AppLog.d(TAG, "loadMuxEnable -> $value${if (stored == null) " (default)" else ""}")
        return value
    }

    // ------------------------------------------------------------ настройки туннеля

    suspend fun loadSocksPort(): String = stringPref(TUNNEL_SOCKS_PORT_KEY, "10808")
    suspend fun saveSocksPort(value: String) = saveStringPref(TUNNEL_SOCKS_PORT_KEY, value)

    suspend fun loadHttpInbound(): Boolean = boolPref(TUNNEL_HTTP_INBOUND_KEY, false)
    suspend fun saveHttpInbound(value: Boolean) = saveBoolPref(TUNNEL_HTTP_INBOUND_KEY, value)

    suspend fun loadHttpPort(): String = stringPref(TUNNEL_HTTP_PORT_KEY, "10809")
    suspend fun saveHttpPort(value: String) = saveStringPref(TUNNEL_HTTP_PORT_KEY, value)

    suspend fun loadSocksAuth(): Boolean = boolPref(TUNNEL_SOCKS_AUTH_KEY, false)
    suspend fun saveSocksAuth(value: Boolean) = saveBoolPref(TUNNEL_SOCKS_AUTH_KEY, value)

    suspend fun loadSocksUser(): String = stringPref(TUNNEL_SOCKS_USER_KEY, "")
    suspend fun saveSocksUser(value: String) = saveStringPref(TUNNEL_SOCKS_USER_KEY, value)

    suspend fun loadSocksPass(): String = stringPref(TUNNEL_SOCKS_PASS_KEY, "")
    suspend fun saveSocksPass(value: String) = saveStringPref(TUNNEL_SOCKS_PASS_KEY, value)

    suspend fun loadMux(): Boolean = boolPref(TUNNEL_MUX_KEY, true)
    suspend fun saveMux(value: Boolean) = saveBoolPref(TUNNEL_MUX_KEY, value)

    suspend fun loadHideConnectButton(): Boolean = boolPref(HIDE_CONNECT_KEY, false)
    suspend fun saveHideConnectButton(value: Boolean) = saveBoolPref(HIDE_CONNECT_KEY, value)

    /** Сброс настроек. keepSubscriptions=true — подписки и выбранное подключение остаются. */
    suspend fun factoryReset(keepSubscriptions: Boolean) {
        val prefs = context.dataStore.data.first().asMap()
        val preserved = if (keepSubscriptions) {
            prefs.filterKeys { it.name in PRESERVED_ON_SETTINGS_RESET }
        } else {
            prefs.filterKeys { it.name == HWID_KEY.name }
        }
        context.dataStore.edit {
            it.clear()
            @Suppress("UNCHECKED_CAST")
            preserved.forEach { (key, value) -> it[key as Preferences.Key<Any>] = value }
        }
        AppLog.i(TAG, "factoryReset(keepSubscriptions=$keepSubscriptions), сохранено ключей: ${preserved.size}")
    }

    suspend fun loadPickedTarget(): String = stringPref(PICKED_TARGET_KEY, "")
    suspend fun savePickedTarget(value: String) = saveStringPref(PICKED_TARGET_KEY, value)

    suspend fun loadMuxTcp(): String = stringPref(TUNNEL_MUX_TCP_KEY, "8")
    suspend fun saveMuxTcp(value: String) = saveStringPref(TUNNEL_MUX_TCP_KEY, value)

    suspend fun loadMuxXudp(): String = stringPref(TUNNEL_MUX_XUDP_KEY, "8")
    suspend fun saveMuxXudp(value: String) = saveStringPref(TUNNEL_MUX_XUDP_KEY, value)

    suspend fun loadMuxQuic(): String = stringPref(TUNNEL_MUX_QUIC_KEY, "skip")
    suspend fun saveMuxQuic(value: String) = saveStringPref(TUNNEL_MUX_QUIC_KEY, value)

    suspend fun loadFragment(): Boolean = boolPref(TUNNEL_FRAGMENT_KEY, false)
    suspend fun saveFragment(value: Boolean) = saveBoolPref(TUNNEL_FRAGMENT_KEY, value)

    suspend fun loadSniffing(): Boolean = boolPref(TUNNEL_SNIFFING_KEY, true)
    suspend fun saveSniffing(value: Boolean) = saveBoolPref(TUNNEL_SNIFFING_KEY, value)

    suspend fun loadDnsLocal(): Boolean = boolPref(TUNNEL_DNS_LOCAL_KEY, false)
    suspend fun saveDnsLocal(value: Boolean) = saveBoolPref(TUNNEL_DNS_LOCAL_KEY, value)

    suspend fun loadDnsPort(): String = stringPref(TUNNEL_DNS_PORT_KEY, "10853")
    suspend fun saveDnsPort(value: String) = saveStringPref(TUNNEL_DNS_PORT_KEY, value)

    suspend fun loadDnsJson(): Boolean = boolPref(TUNNEL_DNS_JSON_KEY, true)
    suspend fun saveDnsJson(value: Boolean) = saveBoolPref(TUNNEL_DNS_JSON_KEY, value)

    suspend fun loadDnsIp(): String = stringPref(TUNNEL_DNS_IP_KEY, "8.8.8.8")
    suspend fun saveDnsIp(value: String) = saveStringPref(TUNNEL_DNS_IP_KEY, value)

    suspend fun loadDnsDoh(): String = stringPref(TUNNEL_DNS_DOH_KEY, "https://dns.google/dns-query")
    suspend fun saveDnsDoh(value: String) = saveStringPref(TUNNEL_DNS_DOH_KEY, value)

    suspend fun loadLan(): Boolean = boolPref(TUNNEL_LAN_KEY, false)
    suspend fun saveLan(value: Boolean) = saveBoolPref(TUNNEL_LAN_KEY, value)

    /** Режим «по приложениям», выбранный пользователем; null — не выбирал (действует подписка). */
    suspend fun loadPerAppModeOrNull(): String? =
        context.dataStore.data.first()[TUNNEL_PER_APP_MODE_KEY]

    suspend fun loadPerAppMode(): String = loadPerAppModeOrNull() ?: "off"
    suspend fun savePerAppMode(value: String) = saveStringPref(TUNNEL_PER_APP_MODE_KEY, value)

    suspend fun loadPerAppList(): Set<String> =
        context.dataStore.data.first()[TUNNEL_PER_APP_LIST_KEY] ?: emptySet()

    suspend fun savePerAppList(value: Set<String>) {
        AppLog.d(TAG, "save tunnel_per_app_list: ${value.size} приложений")
        context.dataStore.edit { it[TUNNEL_PER_APP_LIST_KEY] = value }
    }

    /** Приложения, которые идут через VPN (allowlist). Старые настройки мигрируют при первом чтении. */
    suspend fun loadPerAppVpnList(): Set<String> {
        val prefs = context.dataStore.data.first()
        val vpn = prefs[TUNNEL_PER_APP_VPN_KEY]
        if (vpn != null || prefs[TUNNEL_PER_APP_DIRECT_KEY] != null) return vpn ?: emptySet()
        val legacyMode = (prefs[TUNNEL_PER_APP_MODE_KEY] ?: "off").trim().lowercase()
        return if (legacyMode == "on") prefs[TUNNEL_PER_APP_LIST_KEY] ?: emptySet() else emptySet()
    }

    suspend fun savePerAppVpnList(value: Set<String>) {
        AppLog.d(TAG, "save tunnel_per_app_vpn_list: ${value.size} приложений")
        context.dataStore.edit { it[TUNNEL_PER_APP_VPN_KEY] = value }
    }

    /** Приложения, которые идут напрямую, без VPN (denylist). */
    suspend fun loadPerAppDirectList(): Set<String> {
        val prefs = context.dataStore.data.first()
        val direct = prefs[TUNNEL_PER_APP_DIRECT_KEY]
        if (direct != null || prefs[TUNNEL_PER_APP_VPN_KEY] != null) return direct ?: emptySet()
        val legacyMode = (prefs[TUNNEL_PER_APP_MODE_KEY] ?: "off").trim().lowercase()
        return if (legacyMode == "bypass") prefs[TUNNEL_PER_APP_LIST_KEY] ?: emptySet() else emptySet()
    }

    suspend fun savePerAppDirectList(value: Set<String>) {
        AppLog.d(TAG, "save tunnel_per_app_direct_list: ${value.size} приложений")
        context.dataStore.edit { it[TUNNEL_PER_APP_DIRECT_KEY] = value }
    }

    suspend fun loadRoutingUa(): String = stringPref(TUNNEL_ROUTING_UA_KEY, "chrome-android")
    suspend fun saveRoutingUa(value: String) = saveStringPref(TUNNEL_ROUTING_UA_KEY, value)

    suspend fun loadCoreBackend(): String = stringPref(TUNNEL_CORE_KEY, XrayBackend.GO.storedValue)
    suspend fun saveCoreBackend(value: String) = saveStringPref(TUNNEL_CORE_KEY, XrayBackend.fromStored(value).storedValue)

    suspend fun loadAssistantAnswerLevel(): AnswerLevel =
        AnswerLevel.fromStored(stringPref(ASSISTANT_ANSWER_LEVEL_KEY, AnswerLevel.SIMPLE.storedValue))

    suspend fun saveAssistantAnswerLevel(value: AnswerLevel) = saveStringPref(ASSISTANT_ANSWER_LEVEL_KEY, value.storedValue)

    private suspend fun stringPref(key: Preferences.Key<String>, default: String): String =
        context.dataStore.data.first()[key] ?: default

    private suspend fun boolPref(key: Preferences.Key<Boolean>, default: Boolean): Boolean =
        context.dataStore.data.first()[key] ?: default

    private suspend fun saveStringPref(key: Preferences.Key<String>, value: String) {
        AppLog.d(TAG, "save ${key.name}")
        context.dataStore.edit { it[key] = value }
    }

    private suspend fun saveBoolPref(key: Preferences.Key<Boolean>, value: Boolean) {
        AppLog.d(TAG, "save ${key.name} = $value")
        context.dataStore.edit { it[key] = value }
    }

    suspend fun saveLastServerId(serverId: String) {
        AppLog.d(TAG, "saveLastServerId($serverId)")
        context.dataStore.edit { it[LAST_SERVER_KEY] = serverId }
    }

    suspend fun loadLastServerId(): String? {
        val value = context.dataStore.data.first()[LAST_SERVER_KEY]
        AppLog.d(TAG, "loadLastServerId -> ${value ?: "null"}")
        return value
    }

    /** HWID устройства: 32 hex-символа в верхнем регистре, генерируется один раз и сохраняется. */
    suspend fun getOrCreateHwid(): String {
        hwid()?.let { return it }
        val generated = generateDeviceHwid()
        // ponytail: запись не перезаписывает уже созданный параллельным вызовом HWID.
        context.dataStore.edit { prefs ->
            if (prefs[HWID_KEY].isNullOrBlank()) prefs[HWID_KEY] = generated
        }
        val saved = hwid() ?: generated
        AppLog.i(TAG, "getOrCreateHwid: ${if (saved == generated) "сгенерирован" else "использован существующий"}")
        return saved
    }

    /**
     * HWID = SHA-256(ANDROID_ID + fingerprint + package + соль), 32 hex в верхнем регистре.
     * Стабилен для устройства: соль хранится в prefs и меняется только при сбросе данных приложения.
     */
    private fun generateDeviceHwid(): String {
        val androidId = runCatching {
            android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val salt = context.getSharedPreferences("hwid_prefs", Context.MODE_PRIVATE)
            .let { prefs ->
                prefs.getString("hwid_salt", null) ?: java.util.UUID.randomUUID().toString().also { value ->
                    prefs.edit().putString("hwid_salt", value).apply()
                }
            }
        val material = "$androidId|${android.os.Build.FINGERPRINT}|${context.packageName}|$salt"
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(material.toByteArray())
        return digest.joinToString("") { "%02X".format(it) }.take(32)
    }

    suspend fun hwid(): String? {
        val value = context.dataStore.data.first()[HWID_KEY]?.trim()
        return value?.takeIf { it.isNotEmpty() }
    }

    suspend fun saveServers(servers: List<Server>) {
        val jsonStr = json.encodeToString(servers)
        AppLog.d(TAG, "saveServers: ${servers.size} сервер(ов), ${jsonStr.length} символов JSON")
        context.dataStore.edit { it[SERVERS_KEY] = jsonStr }
    }

    suspend fun loadServers(): List<Server> {
        val jsonStr = context.dataStore.data.first()[SERVERS_KEY]
        if (jsonStr.isNullOrBlank()) {
            AppLog.d(TAG, "loadServers: пусто (ключа нет или пустая строка)")
            return emptyList()
        }
        return try {
            val servers = json.decodeFromString<List<Server>>(jsonStr)
            AppLog.d(TAG, "loadServers: ${servers.size} сервер(ов), ${jsonStr.length} символов JSON")
            servers
        } catch (e: Exception) {
            AppLog.e(TAG, "loadServers: ошибка десериализации (${jsonStr.length} символов JSON)", e)
            emptyList()
        }
    }

    suspend fun addServer(server: Server) {
        val existing = loadServers()
        saveServers(existing + server)
        AppLog.d(TAG, "addServer: было ${existing.size} + 1 = ${existing.size + 1} (id=${server.id}, ${server.protocol} ${server.address}:${server.port})")
    }

    suspend fun addServers(servers: List<Server>) {
        if (servers.isEmpty()) {
            AppLog.d(TAG, "addServers: пустой список, пропуск")
            return
        }
        val existing = loadServers()
        saveServers(existing + servers)
        AppLog.d(TAG, "addServers: было ${existing.size} + добавлено ${servers.size} = ${existing.size + servers.size}")
    }

    suspend fun removeServer(serverId: String) {
        val existing = loadServers()
        val remaining = existing.filter { it.id != serverId }
        saveServers(remaining)
        AppLog.d(TAG, "removeServer: id=$serverId, было ${existing.size}, удалено ${existing.size - remaining.size}, осталось ${remaining.size}")
    }

    suspend fun updateServer(server: Server) {
        val existing = loadServers()
        var found = false
        val updated = existing.map {
            if (it.id == server.id) {
                found = true
                server
            } else {
                it
            }
        }
        saveServers(updated)
        AppLog.d(TAG, "updateServer: id=${server.id} (${server.protocol} ${server.address}:${server.port}), найдено=$found, всего ${updated.size}")
    }

    // ------------------------------------------------------------ провайдеры

    suspend fun loadProviders(): List<Provider> {
        val jsonStr = context.dataStore.data.first()[PROVIDERS_KEY]
        if (jsonStr.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString<List<Provider>>(jsonStr).sortedWith(
                compareByDescending<Provider> { it.pinned }.thenBy { it.order }.thenBy { it.updatedAt }
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "loadProviders: ошибка десериализации", e)
            emptyList()
        }
    }

    suspend fun saveProviders(providers: List<Provider>) {
        context.dataStore.edit { it[PROVIDERS_KEY] = json.encodeToString(providers) }
        AppLog.d(TAG, "saveProviders: ${providers.size} провайдер(ов)")
    }

    /** Добавляет провайдера или заменяет существующего с тем же id (или с той же ссылкой). Возвращает id сохранённой записи. */
    suspend fun upsertProvider(provider: Provider): String {
        val existing = loadProviders()
        val sameUrl = existing.firstOrNull { it.url.isNotBlank() && it.url == provider.url }
        val merged = when {
            existing.any { it.id == provider.id } -> existing.map {
                if (it.id == provider.id) provider.copy(order = it.order) else it
            }
            // подписку вставили повторно — обновляем запись, не плодим дубликат
            sameUrl != null -> existing.map {
                if (it.id == sameUrl.id) {
                    provider.copy(
                        id = sameUrl.id,
                        order = sameUrl.order,
                        pinned = sameUrl.pinned,
                        disabledFeatures = provider.disabledFeatures
                    )
                } else {
                    it
                }
            }
            else -> existing + provider.copy(order = existing.size)
        }
        saveProviders(merged)
        val savedId = when {
            existing.any { it.id == provider.id } -> provider.id
            sameUrl != null -> sameUrl.id
            else -> provider.id
        }
        AppLog.i(TAG, "upsertProvider: id=$savedId, title=${provider.title}, всего ${merged.size}")
        return savedId
    }

    /** Удаляет провайдера вместе с его узлами. */
    suspend fun deleteProvider(providerId: String) {
        val providers = loadProviders().filter { it.id != providerId }
        saveProviders(providers)
        val servers = loadServers()
        val removed = servers.filter { it.providerId == providerId }
        val remaining = servers.filter { it.providerId != providerId }
        saveServers(remaining)
        // Цели, которые после удаления больше не указывают на существующий узел/группу,
        // сбрасываем: после повторного добавления подписки подпись статуса на ТВ должна
        // быть пустой до реального подключения, даже если id совпадут.
        val remainingIds = remaining.map { it.id }.toSet()
        val remainingProviderIds = providers.map { it.id }.toSet()
        fun stillValid(key: String?): Boolean {
            if (key.isNullOrBlank()) return false
            if (!key.startsWith("group:")) return key in remainingIds
            val rest = key.removePrefix("group:")
            val sep = rest.indexOf('|')
            if (sep <= 0) return false
            val pid = rest.substring(0, sep)
            val grp = rest.substring(sep + 1)
            return pid in remainingProviderIds &&
                remaining.any { it.providerId == pid && (grp.isBlank() || it.group == grp) }
        }
        val data = context.dataStore.data.first()
        val lastId = data[LAST_SERVER_KEY]
        val pickedTarget = data[PICKED_TARGET_KEY]
        val clearLast = lastId != null && !stillValid(lastId)
        val clearPicked = !pickedTarget.isNullOrEmpty() && !stillValid(pickedTarget)
        if (clearLast || clearPicked) {
            context.dataStore.edit { prefs ->
                if (clearLast) prefs.remove(LAST_SERVER_KEY)
                if (clearPicked) prefs.remove(PICKED_TARGET_KEY)
            }
            AppLog.i(TAG, "deleteProvider: очищены устаревшие цели, удалён провайдер $providerId")
        }
        AppLog.i(TAG, "deleteProvider: id=$providerId, узлов удалено ${servers.size - remaining.size}")
    }

    /** Меняет порядок: список id в нужной последовательности. */
    suspend fun reorderProviders(orderedIds: List<String>) {
        val byId = loadProviders().associateBy { it.id }
        val reordered = orderedIds.mapNotNull { id -> byId[id]?.copy(order = orderedIds.indexOf(id)) }
        saveProviders(reordered)
        AppLog.i(TAG, "reorderProviders: ${orderedIds.joinToString { it.take(6) }}")
    }

    /** Функция включена, если её передаёт хоть один провайдер и она не выключена вручную в нём. */
    suspend fun isFeatureEnabled(feature: String): Boolean =
        loadProviders().any { it.isFeatureEnabled(feature) }

    suspend fun disableFeature(providerId: String, feature: String) {
        val provider = loadProviders().firstOrNull { it.id == providerId } ?: return
        if (feature in provider.disabledFeatures) return
        upsertProvider(provider.copy(disabledFeatures = provider.disabledFeatures + feature))
    }

    suspend fun enableFeature(providerId: String, feature: String) {
        val provider = loadProviders().firstOrNull { it.id == providerId } ?: return
        upsertProvider(provider.copy(disabledFeatures = provider.disabledFeatures - feature))
    }

    /** Параметр подписки выключен вручную. */
    suspend fun disableParam(providerId: String, key: String) {
        val provider = loadProviders().firstOrNull { it.id == providerId } ?: return
        if (key in provider.disabledParams) return
        upsertProvider(provider.copy(disabledParams = provider.disabledParams + key))
        AppLog.d(TAG, "disableParam: $key у провайдера $providerId")
    }

    /** Параметр подписки включён вручную. */
    suspend fun enableParam(providerId: String, key: String) {
        val provider = loadProviders().firstOrNull { it.id == providerId } ?: return
        upsertProvider(provider.copy(disabledParams = provider.disabledParams - key))
        AppLog.d(TAG, "enableParam: $key у провайдера $providerId")
    }

    /** Узлы провайдера. */
    suspend fun serversOf(providerId: String): List<Server> = loadServers().filter { it.providerId == providerId }

    /** Заменяет узлы провайдера при обновлении подписки. */
    suspend fun replaceProviderServers(providerId: String, servers: List<Server>) {
        val existing = loadServers().filter { it.providerId != providerId }
        saveServers(existing + servers)
        AppLog.i(TAG, "replaceProviderServers: id=$providerId, новых ${servers.size}, всего ${existing.size + servers.size}")
    }

    // ------------------------------------------------------------ резервная копия

    /** Настройки, которые попадают в резервную копию: ключ DataStore -> значение строкой. */
    suspend fun exportSettings(): Map<String, String> {
        val settings = linkedMapOf(
            DARK_MODE_KEY.name to loadDarkMode().toString(),
            THEME_KEY.name to loadTheme(),
            AUTO_START_KEY.name to loadAutoStart().toString(),
            WATCHDOG_KEY.name to loadWatchdogEnabled().toString(),
            PING_MODE_KEY.name to loadPingMode(),
            PING_VIAPROXY_KEY.name to loadPingViaProxyMode(),
            PING_TIMEOUT_KEY.name to loadPingTimeout(),
            PING_URL_KEY.name to loadPingUrl(),
            MUX_KEY.name to loadMuxEnable().toString(),
            TUNNEL_SOCKS_PORT_KEY.name to loadSocksPort(),
            TUNNEL_HTTP_INBOUND_KEY.name to loadHttpInbound().toString(),
            TUNNEL_HTTP_PORT_KEY.name to loadHttpPort(),
            TUNNEL_SOCKS_AUTH_KEY.name to loadSocksAuth().toString(),
            TUNNEL_SOCKS_USER_KEY.name to loadSocksUser(),
            TUNNEL_SOCKS_PASS_KEY.name to loadSocksPass(),
            TUNNEL_MUX_KEY.name to loadMux().toString(),
            TUNNEL_MUX_TCP_KEY.name to loadMuxTcp(),
            TUNNEL_MUX_XUDP_KEY.name to loadMuxXudp(),
            TUNNEL_MUX_QUIC_KEY.name to loadMuxQuic(),
            TUNNEL_FRAGMENT_KEY.name to loadFragment().toString(),
            TUNNEL_SNIFFING_KEY.name to loadSniffing().toString(),
            TUNNEL_DNS_LOCAL_KEY.name to loadDnsLocal().toString(),
            TUNNEL_DNS_PORT_KEY.name to loadDnsPort(),
            TUNNEL_DNS_JSON_KEY.name to loadDnsJson().toString(),
            TUNNEL_DNS_IP_KEY.name to loadDnsIp(),
            TUNNEL_DNS_DOH_KEY.name to loadDnsDoh(),
            TUNNEL_LAN_KEY.name to loadLan().toString(),
            TUNNEL_ROUTING_UA_KEY.name to loadRoutingUa(),
            TUNNEL_CORE_KEY.name to loadCoreBackend(),
            BACKGROUND_MODE_KEY.name to loadBackgroundMode(),
            BACKGROUND_URI_KEY.name to loadBackgroundUri(),
            BACKGROUND_DIM_KEY.name to loadBackgroundDim().toString(),
            BACKGROUND_BLUR_KEY.name to loadBackgroundBlur().toString(),
            BACKGROUND_IMAGE_OPACITY_KEY.name to loadBackgroundImageOpacity().toString(),
            BACKGROUND_IMAGE_SCALE_KEY.name to loadBackgroundImageScale().toString(),
            BACKGROUND_IMAGE_OFFSET_X_KEY.name to loadBackgroundImageOffsetX().toString(),
            BACKGROUND_IMAGE_OFFSET_Y_KEY.name to loadBackgroundImageOffsetY().toString(),
        BACKGROUND_IMAGE_ROTATION_KEY.name to loadBackgroundImageRotation().toString(),
        BACKGROUND_ANIMATION_ENABLED_KEY.name to loadBackgroundAnimationEnabled().toString(),
        BACKGROUND_ANIMATION_SPEED_KEY.name to loadBackgroundAnimationSpeed().toString(),
        BACKGROUND_ANIMATION_COLOR_KEY.name to loadBackgroundAnimationColor()?.toString().orEmpty(),
            USAGE_STATS_ENABLED_KEY.name to loadUsageStatsEnabled().toString(),
            USAGE_STATS_MODE_KEY.name to loadUsageStatsMode(),
            FONT_SCALE_KEY.name to loadFontScale().toString(),
            TEXT_COLOR_KEY.name to loadTextColor().toString(),
            MENU_TEXT_COLOR_KEY.name to loadMenuTextColor().toString(),
            PING_ON_OPEN_KEY.name to loadPingOnOpen().toString(),
            PING_ON_STARTUP_KEY.name to loadPingOnStartup().toString(),
            PING_ON_CONNECT_KEY.name to loadPingOnConnect().toString(),
            PING_ON_UPDATE_KEY.name to loadPingOnUpdate().toString()
        ).toMutableMap()
        // Явный выбор пользователя: незаданные настройки в копию не пишем, иначе
        // при восстановлении дефолт станет «выбором» и перебьёт значение из подписки.
        loadPingMethodOrNull()?.let { settings[PING_METHOD_KEY.name] = it }
        loadPingResultOrNull()?.let { settings[PING_RESULT_KEY.name] = it }
        loadSortTypeOrNull()?.let { settings[SORT_TYPE_KEY.name] = it }
        loadAutoUpdateMinutesOrNull()?.let { settings[AUTO_UPDATE_MINUTES_KEY.name] = it.toString() }
        loadPerAppModeOrNull()?.let { settings[TUNNEL_PER_APP_MODE_KEY.name] = it }
        loadPerAppList().takeIf { it.isNotEmpty() }
            ?.let { settings[TUNNEL_PER_APP_LIST_KEY.name] = it.joinToString(",") }
        AppLog.d(TAG, "exportSettings: ${settings.size} настроек")
        return settings
    }

    /**
     * Восстанавливает провайдеров, узлы и настройки из резервной копии.
     * Каждая настройка применяется отдельно: битое значение не срывает остальной импорт.
     */
    suspend fun restoreBackup(
        providers: List<Provider>,
        servers: List<Server>,
        settings: Map<String, String>
    ) {
        saveProviders(providers)
        saveServers(servers)
        AppLog.i(TAG, "restoreBackup: провайдеров ${providers.size}, узлов ${servers.size}, настроек ${settings.size}")
        var applied = 0
        settings.forEach { (key, raw) ->
            val ok = try {
                applySetting(key, raw)
            } catch (e: Exception) {
                AppLog.w(TAG, "restoreBackup: настройка $key пропущена (${e.message})")
                false
            }
            if (ok) applied++
        }
        AppLog.i(TAG, "restoreBackup: применено $applied из ${settings.size} настроек")
    }

    /** Применяет одну настройку; false — ключ неизвестен или значение не разобралось. */
    private suspend fun applySetting(key: String, raw: String): Boolean {
        when (key) {
            DARK_MODE_KEY.name -> saveDarkMode(raw.toBooleanStrictOrNull() ?: return false)
            THEME_KEY.name -> saveTheme(raw)
            AUTO_START_KEY.name -> saveAutoStart(raw.toBooleanStrictOrNull() ?: return false)
            WATCHDOG_KEY.name -> saveWatchdogEnabled(raw.toBooleanStrictOrNull() ?: return false)
            PING_MODE_KEY.name -> savePingMode(raw)
            PING_METHOD_KEY.name -> savePingMethod(raw)
            PING_VIAPROXY_KEY.name -> savePingViaProxyMode(raw)
            PING_TIMEOUT_KEY.name -> savePingTimeout(raw)
            PING_URL_KEY.name -> savePingUrl(raw)
            PING_RESULT_KEY.name -> savePingResult(raw)
            MUX_KEY.name -> saveMuxEnable(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_SOCKS_PORT_KEY.name -> saveSocksPort(raw)
            TUNNEL_HTTP_INBOUND_KEY.name -> saveHttpInbound(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_HTTP_PORT_KEY.name -> saveHttpPort(raw)
            TUNNEL_SOCKS_AUTH_KEY.name -> saveSocksAuth(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_SOCKS_USER_KEY.name -> saveSocksUser(raw)
            TUNNEL_SOCKS_PASS_KEY.name -> saveSocksPass(raw)
            TUNNEL_MUX_KEY.name -> saveMux(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_MUX_TCP_KEY.name -> saveMuxTcp(raw)
            TUNNEL_MUX_XUDP_KEY.name -> saveMuxXudp(raw)
            TUNNEL_MUX_QUIC_KEY.name -> saveMuxQuic(raw)
            TUNNEL_FRAGMENT_KEY.name -> saveFragment(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_SNIFFING_KEY.name -> saveSniffing(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_DNS_LOCAL_KEY.name -> saveDnsLocal(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_DNS_PORT_KEY.name -> saveDnsPort(raw)
            TUNNEL_DNS_JSON_KEY.name -> saveDnsJson(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_DNS_IP_KEY.name -> saveDnsIp(raw)
            TUNNEL_DNS_DOH_KEY.name -> saveDnsDoh(raw)
            TUNNEL_LAN_KEY.name -> saveLan(raw.toBooleanStrictOrNull() ?: return false)
            TUNNEL_PER_APP_MODE_KEY.name -> savePerAppMode(raw)
            TUNNEL_PER_APP_LIST_KEY.name -> {
                savePerAppList(raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet())
            }
            TUNNEL_ROUTING_UA_KEY.name -> saveRoutingUa(raw)
            TUNNEL_CORE_KEY.name -> saveCoreBackend(raw)
            BACKGROUND_MODE_KEY.name -> saveBackgroundMode(raw)
            BACKGROUND_URI_KEY.name -> saveBackgroundUri(raw)
            BACKGROUND_DIM_KEY.name -> saveBackgroundDim(raw.toFloatOrNull() ?: return false)
            BACKGROUND_BLUR_KEY.name -> saveBackgroundBlur(raw.toBooleanStrictOrNull() ?: return false)
            BACKGROUND_IMAGE_OPACITY_KEY.name -> saveBackgroundImageOpacity(raw.toFloatOrNull() ?: return false)
            BACKGROUND_IMAGE_SCALE_KEY.name -> saveBackgroundImageScale(raw.toFloatOrNull() ?: return false)
            BACKGROUND_IMAGE_OFFSET_X_KEY.name -> saveBackgroundImageOffsetX(raw.toFloatOrNull() ?: return false)
            BACKGROUND_IMAGE_OFFSET_Y_KEY.name -> saveBackgroundImageOffsetY(raw.toFloatOrNull() ?: return false)
            BACKGROUND_IMAGE_ROTATION_KEY.name -> saveBackgroundImageRotation(raw.toFloatOrNull() ?: return false)
            BACKGROUND_ANIMATION_ENABLED_KEY.name -> saveBackgroundAnimationEnabled(raw.toBooleanStrictOrNull() ?: return false)
            BACKGROUND_ANIMATION_SPEED_KEY.name -> saveBackgroundAnimationSpeed(raw.toFloatOrNull() ?: return false)
            BACKGROUND_ANIMATION_COLOR_KEY.name -> {
                val argb = if (raw.isBlank()) null else raw.toIntOrNull() ?: return false
                saveBackgroundAnimationColor(argb)
            }
            USAGE_STATS_ENABLED_KEY.name -> saveUsageStatsEnabled(raw.toBooleanStrictOrNull() ?: return false)
            USAGE_STATS_MODE_KEY.name -> saveUsageStatsMode(raw)
            FONT_SCALE_KEY.name -> saveFontScale(raw.toFloatOrNull() ?: return false)
            TEXT_COLOR_KEY.name -> saveTextColor(raw.toIntOrNull() ?: return false)
            MENU_TEXT_COLOR_KEY.name -> saveMenuTextColor(raw.toIntOrNull() ?: return false)
            PING_ON_OPEN_KEY.name -> savePingOnOpen(raw.toBooleanStrictOrNull() ?: return false)
            PING_ON_STARTUP_KEY.name -> savePingOnStartup(raw.toBooleanStrictOrNull() ?: return false)
            PING_ON_CONNECT_KEY.name -> savePingOnConnect(raw.toBooleanStrictOrNull() ?: return false)
            PING_ON_UPDATE_KEY.name -> savePingOnUpdate(raw.toBooleanStrictOrNull() ?: return false)
            AUTO_UPDATE_MINUTES_KEY.name -> saveAutoUpdateMinutes(raw.toIntOrNull() ?: return false)
            else -> return false
        }
        return true
    }

    // --- Период хранения логов ---

    /** Период хранения лога в днях (1/3/7/14/30). */
    suspend fun loadLogRetentionDays(): Int =
        context.dataStore.data.first()[LOG_RETENTION_DAYS_KEY] ?: AppLog.DEFAULT_RETENTION_DAYS

    suspend fun saveLogRetentionDays(days: Int) {
        val value = days.coerceIn(1, 90)
        AppLog.d(TAG, "save log_retention_days = $value")
        context.dataStore.edit { it[LOG_RETENTION_DAYS_KEY] = value }
    }

    // --- Расширенные параметры фрагментирования (локальные значения по умолчанию) ---

    suspend fun loadFragmentPackets(): String = stringPref(FRAGMENT_PACKETS_KEY, "tlshello")
    suspend fun saveFragmentPackets(value: String) = saveStringPref(FRAGMENT_PACKETS_KEY, value)

    suspend fun loadFragmentLength(): String = stringPref(FRAGMENT_LENGTH_KEY, "100-200")
    suspend fun saveFragmentLength(value: String) = saveStringPref(FRAGMENT_LENGTH_KEY, value)

    suspend fun loadFragmentInterval(): String = stringPref(FRAGMENT_INTERVAL_KEY, "10-20")
    suspend fun saveFragmentInterval(value: String) = saveStringPref(FRAGMENT_INTERVAL_KEY, value)
}

// Ключи добавлены отдельным блоком, чтобы не пересекаться с правками других агентов.
/** Период хранения логов в днях. */
private val LOG_RETENTION_DAYS_KEY = intPreferencesKey("log_retention_days")
private val FRAGMENT_PACKETS_KEY = stringPreferencesKey("tunnel_fragment_packets")
private val FRAGMENT_LENGTH_KEY = stringPreferencesKey("tunnel_fragment_length")
private val FRAGMENT_INTERVAL_KEY = stringPreferencesKey("tunnel_fragment_interval")
