package com.xrayclient.app.data

import com.xrayclient.app.model.Features
import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Provider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Правила настроек из подписки: переданные ключи применяются на каждом обновлении,
 * отсутствующие оставляют последнее значение, служебный «without» в UI не попадает.
 * Между обновлениями действует выбор пользователя. Без Android: чистая логика.
 */
class SettingsMergeTest {

    private fun provider(
        interval: Int = 0,
        features: Map<String, Boolean> = emptyMap(),
        disabled: List<String> = emptyList()
    ) = Provider(
        id = "p",
        url = "https://sub",
        title = "sub",
        updateIntervalMinutes = interval,
        features = features,
        disabledFeatures = disabled
    )

    // ---------------------------------------------------------- сортировка

    @Test
    fun `user sort choice is not overwritten by subscription`() {
        assertEquals(SettingsMerge.SORT_ALPHABET, SettingsMerge.sortType("alphabet", "ping"))
        assertEquals(SettingsMerge.SORT_PING, SettingsMerge.sortType("ping", "alphabet"))
        // Явный «без сортировки» — тоже выбор пользователя.
        assertEquals(SettingsMerge.SORT_WITHOUT, SettingsMerge.sortType("without", "ping"))
    }

    @Test
    fun `unset sort is filled from subscription`() {
        assertEquals(SettingsMerge.SORT_ALPHABET, SettingsMerge.sortType(null, "Alphabet"))
        assertEquals(SettingsMerge.SORT_PING, SettingsMerge.sortType(null, " ping "))
        assertEquals(SettingsMerge.SORT_WITHOUT, SettingsMerge.sortType(null, null))
    }

    @Test
    fun `without from subscription is a default and never a value`() {
        assertNull(SettingsMerge.subscriptionSort("without"))
        assertNull(SettingsMerge.subscriptionSort("WITHOUT"))
        assertNull(SettingsMerge.subscriptionSort("unknown"))
        assertEquals(SettingsMerge.SORT_WITHOUT, SettingsMerge.sortType(null, "without"))
        // Строка «из подписки» для служебного значения не показывается.
        assertNull(SettingsMerge.sortFromSubscription(null, "without"))
    }

    @Test
    fun `subscription sort is shown only when it really applies`() {
        assertEquals(SettingsMerge.SORT_ALPHABET, SettingsMerge.sortFromSubscription(null, "alphabet"))
        assertEquals(SettingsMerge.SORT_PING, SettingsMerge.sortFromSubscription(null, "ping"))
        // Пользователь выбрал — подписка не действует, строку не показываем.
        assertNull(SettingsMerge.sortFromSubscription("alphabet", "ping"))
        assertNull(SettingsMerge.sortFromSubscription("without", "ping"))
    }

    // ---------------------------------------------------------- пинг

    @Test
    fun `user ping method is not overwritten by subscription`() {
        assertEquals("icmp", SettingsMerge.pingMethod("icmp", "tcp", "proxy-head"))
        assertEquals(
            "proxy-head",
            SettingsMerge.pingMethod("proxy-head", "icmp", "proxy-head")
        )
    }

    @Test
    fun `unset ping method comes from subscription or default`() {
        assertEquals("tcp", SettingsMerge.pingMethod(null, "direct", "proxy-head"))
        assertEquals("proxy-get", SettingsMerge.pingMethod(null, "get", "proxy-head"))
        assertEquals("icmp", SettingsMerge.pingMethod(null, "icmp", "proxy-head"))
        assertEquals("tunnel", SettingsMerge.pingMethod(null, "tunnel", "proxy-head"))
        assertEquals("proxy-head", SettingsMerge.pingMethod(null, null, "proxy-head"))
        assertEquals("proxy-head", SettingsMerge.pingMethod(null, "nonsense", "proxy-head"))
    }

    @Test
    fun `user ping result is not overwritten by subscription`() {
        assertEquals(SettingsMerge.PING_RESULT_TIME, SettingsMerge.pingResult("time", "icon", "time"))
        assertEquals(SettingsMerge.PING_RESULT_ICON, SettingsMerge.pingResult("icon", "time", "time"))
    }

    @Test
    fun `unset ping result comes from subscription or default`() {
        assertEquals(SettingsMerge.PING_RESULT_ICON, SettingsMerge.pingResult(null, "icon", "time"))
        assertEquals(SettingsMerge.PING_RESULT_TIME, SettingsMerge.pingResult(null, null, "time"))
        assertEquals(SettingsMerge.PING_RESULT_TIME, SettingsMerge.pingResult(null, "bogus", "time"))
    }

    // ---------------------------------------------------------- автообновление

    @Test
    fun `user auto update interval is not overwritten by subscription`() {
        assertEquals(60, SettingsMerge.autoUpdateMinutes(60, 15))
        assertEquals(240, SettingsMerge.autoUpdateMinutes(240, null))
    }

    @Test
    fun `subscription interval applies when user has not chosen`() {
        assertEquals(30, SettingsMerge.autoUpdateMinutes(null, 30))
        // Явный выбор «из подписки» (0) — тоже «не задавал».
        assertEquals(30, SettingsMerge.autoUpdateMinutes(0, 30))
        assertEquals(0, SettingsMerge.autoUpdateMinutes(null, null))
        assertEquals(0, SettingsMerge.autoUpdateMinutes(0, 0))
    }

    @Test
    fun `subscription interval is the minimum among providers`() {
        assertEquals(
            15,
            SettingsMerge.subscriptionAutoUpdateMinutes(
                listOf(provider(interval = 60), provider(interval = 15), provider(interval = 240))
            )
        )
        assertNull(SettingsMerge.subscriptionAutoUpdateMinutes(listOf(provider(interval = 0))))
        assertNull(SettingsMerge.subscriptionAutoUpdateMinutes(emptyList()))
    }

    @Test
    fun `explicitly disabled auto update excludes provider`() {
        assertFalse(
            SettingsMerge.providerAutoUpdates(
                provider(interval = 30, features = mapOf(Features.AUTO_UPDATE to false))
            )
        )
        assertFalse(
            SettingsMerge.providerAutoUpdates(
                provider(interval = 30, features = mapOf(Features.AUTO_UPDATE to true), disabled = listOf(Features.AUTO_UPDATE))
            )
        )
        // Флаг не передан, интервал есть — обновление работает.
        assertTrue(SettingsMerge.providerAutoUpdates(provider(interval = 30)))
        assertTrue(
            SettingsMerge.providerAutoUpdates(
                provider(interval = 30, features = mapOf(Features.AUTO_UPDATE to true))
            )
        )
        assertFalse(SettingsMerge.providerAutoUpdates(provider(interval = 0)))
    }

    // ------------------------------------------- настройки из подписки на обновлении

    private fun providerParams(
        params: Map<String, String>,
        disabled: List<String> = emptyList()
    ) = Provider(id = "p", url = "https://sub", title = "sub", params = params, disabledParams = disabled)

    @Test
    fun `subscription settings carry every transmitted key`() {
        val settings = SettingsMerge.settingsFromSubscription(
            providerParams(
                mapOf(
                    Managed.SUBSCRIPTIONS_SORT_TYPE to "Ping",
                    Managed.PING_TYPE to "icmp",
                    Managed.PING_RESULT to "icon",
                    Managed.SUBSCRIPTIONS_COLLAPSE to "false",
                    Managed.SUBSCRIPTION_PING_ON_OPEN to "true",
                    Managed.PER_APP_MODE to "On",
                    Managed.PER_APP_LIST to "com.a, com.b ,,com.c"
                )
            )
        )
        assertEquals(SettingsMerge.SORT_PING, settings.sortType)
        assertEquals("icmp", settings.pingMethod)
        assertEquals(SettingsMerge.PING_RESULT_ICON, settings.pingResult)
        assertEquals(false, settings.collapse)
        assertEquals(true, settings.pingOnOpen)
        assertEquals("on", settings.perAppMode)
        assertEquals(setOf("com.a", "com.b", "com.c"), settings.perAppList)
    }

    @Test
    fun `missing subscription keys stay null so last applied value survives`() {
        val settings = SettingsMerge.settingsFromSubscription(providerParams(emptyMap()))
        assertNull(settings.sortType)
        assertNull(settings.pingMethod)
        assertNull(settings.pingResult)
        assertNull(settings.collapse)
        assertNull(settings.pingOnOpen)
        assertNull(settings.perAppMode)
        assertNull(settings.perAppList)
        assertNull(settings.autoUpdateMinutes)
    }

    @Test
    fun `subscription interval overwrites saved auto update minutes`() {
        // Profile-Update-Interval пришёл (1 ч) — интервал применяется как значение настройки.
        assertEquals(
            60,
            SettingsMerge.settingsFromSubscription(provider(interval = 60)).autoUpdateMinutes
        )
        // Интервала нет — ключ не передан, остаётся последнее применённое значение.
        assertNull(SettingsMerge.settingsFromSubscription(provider(interval = 0)).autoUpdateMinutes)
        // Подписка выключила автообновление — интервал не применяем.
        assertNull(
            SettingsMerge.settingsFromSubscription(
                provider(interval = 60, features = mapOf(Features.AUTO_UPDATE to false))
            ).autoUpdateMinutes
        )
    }

    @Test
    fun `service values from subscription are not applied to settings`() {
        val settings = SettingsMerge.settingsFromSubscription(
            providerParams(
                mapOf(
                    Managed.SUBSCRIPTIONS_SORT_TYPE to "bogus",
                    Managed.PING_TYPE to "nonsense",
                    Managed.PING_RESULT to "bogus",
                    Managed.PER_APP_MODE to "unknown"
                )
            )
        )
        assertNull(settings.sortType)
        assertNull(settings.pingMethod)
        assertNull(settings.pingResult)
        assertNull(settings.perAppMode)
    }

    @Test
    fun `without from subscription selects no-sorting without showing it`() {
        val settings = SettingsMerge.settingsFromSubscription(
            providerParams(mapOf(Managed.SUBSCRIPTIONS_SORT_TYPE to "WITHOUT"))
        )
        // Переключатель встаёт на «Без сортировки»…
        assertEquals(SettingsMerge.SORT_WITHOUT, settings.sortType)
        // …но строкой «из подписки: without» это не показывается (баг 2).
        assertNull(SettingsMerge.sortFromSubscription(null, "without"))
    }

    @Test
    fun `manually disabled subscription key is not applied`() {
        val settings = SettingsMerge.settingsFromSubscription(
            providerParams(
                mapOf(
                    Managed.PING_RESULT to "icon",
                    Managed.SUBSCRIPTIONS_COLLAPSE to "false"
                ),
                disabled = listOf(Managed.PING_RESULT, Managed.SUBSCRIPTIONS_COLLAPSE)
            )
        )
        assertNull(settings.pingResult)
        assertNull(settings.collapse)
    }
}
