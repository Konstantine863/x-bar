package com.xrayclient.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM-тесты gate-политики уведомления «Обновление успешно установлено».
 * Чистый JUnit4 без Android-зависимостей: политика работает на чистых данных;
 * обвязка UpdateNotice (Context/PackageManager) в этих тестах не участвует.
 */
class UpdateNoticeTest {

    private val current = "1.2.3"

    // --- Чистая установка против обновления ---

    @Test
    fun `fresh install does not show the notice and records baseline`() {
        val d = UpdateNoticePolicy.decide(null, current, updatedInstall = false)
        assertFalse(d.show)
        assertNull(d.previousVersion)
        assertEquals(current, d.persistBaseline)
    }

    @Test
    fun `migrated user without the key sees the notice after an update`() {
        // Существующий пользователь с версии без функции: ключа ещё нет,
        // но пакет обновлён поверх старой установки.
        val d = UpdateNoticePolicy.decide(null, current, updatedInstall = true)
        assertTrue(d.show)
        assertNull(d.previousVersion) // предыдущую версию восстановить негде
        assertNull(d.persistBaseline) // не помечать просмотренным до фактического показа
    }

    @Test
    fun `regular upgrade shows notice with previous version from the key`() {
        val d = UpdateNoticePolicy.decide("1.2.2", current, updatedInstall = true)
        assertTrue(d.show)
        assertEquals("1.2.2", d.previousVersion)
        assertNull(d.persistBaseline)
    }

    // --- Отсутствие повторов ---

    @Test
    fun `same version never shows again`() {
        val d = UpdateNoticePolicy.decide(current, current, updatedInstall = true)
        assertFalse(d.show)
        assertNull(d.persistBaseline)
    }

    @Test
    fun `acknowledged version stays closed on repeat launches`() {
        // acknowledge() записывает текущую версию; следующие запуски той же версии — тишина.
        val d = UpdateNoticePolicy.decide(current, current, updatedInstall = false)
        assertFalse(d.show)
    }

    @Test
    fun `acknowledged unusual version string stays closed`() {
        // Сырое равенство работает независимо от формата версии.
        val d = UpdateNoticePolicy.decide("custom-build", "custom-build", updatedInstall = true)
        assertFalse(d.show)
    }

    @Test
    fun `process killed before dismissal shows the notice again`() {
        // Окно не закрыто -> ключ не записан -> решение повторяется при следующем запуске.
        val first = UpdateNoticePolicy.decide(null, current, updatedInstall = true)
        val second = UpdateNoticePolicy.decide(null, current, updatedInstall = true)
        assertTrue(first.show)
        assertEquals(first, second)
    }

    @Test
    fun `next release shows the notice again with new previous version`() {
        val d = UpdateNoticePolicy.decide("1.2.3", "1.2.4", updatedInstall = true)
        assertTrue(d.show)
        assertEquals("1.2.3", d.previousVersion)
        assertEquals("1.2.4", d.currentVersion)
    }

    // --- Восстановление из бэкапа и повреждённые данные ---

    @Test
    fun `backup restore on fresh install does not show and overwrites baseline`() {
        // Восстановление бэкапа: ключ старой версии есть, но таймстемпы —
        // чистая установка. Правило чистой установки приоритетнее.
        val d = UpdateNoticePolicy.decide("1.0.0", current, updatedInstall = false)
        assertFalse(d.show)
        assertEquals(current, d.persistBaseline)
    }

    @Test
    fun `blank stored value is treated as absent`() {
        val fresh = UpdateNoticePolicy.decide("   ", current, updatedInstall = false)
        assertFalse(fresh.show)
        assertEquals(current, fresh.persistBaseline)
        val upgrade = UpdateNoticePolicy.decide("", current, updatedInstall = true)
        assertTrue(upgrade.show)
        assertNull(upgrade.previousVersion)
    }

    @Test
    fun `corrupted stored value is treated as absent`() {
        val fresh = UpdateNoticePolicy.decide("garbage!!", current, updatedInstall = false)
        assertFalse(fresh.show)
        assertEquals(current, fresh.persistBaseline)
        val upgrade = UpdateNoticePolicy.decide("not-a-version", current, updatedInstall = true)
        assertTrue(upgrade.show)
        assertNull(upgrade.previousVersion)
    }

    // --- Таймстемпы установки ---

    @Test
    fun `fresh install has equal timestamps`() {
        assertFalse(UpdateNoticePolicy.isUpdatedInstall(1_000L, 1_000L))
    }

    @Test
    fun `timestamps within the margin count as fresh install`() {
        assertFalse(
            UpdateNoticePolicy.isUpdatedInstall(
                1_000L,
                1_000L + UpdateNoticePolicy.FRESH_INSTALL_MARGIN_MS
            )
        )
    }

    @Test
    fun `timestamps beyond the margin count as update`() {
        assertTrue(
            UpdateNoticePolicy.isUpdatedInstall(
                1_000L,
                1_000L + UpdateNoticePolicy.FRESH_INSTALL_MARGIN_MS + 1
            )
        )
    }

    // --- Формат версии ---

    @Test
    fun `version-like strings are accepted`() {
        assertTrue(UpdateNoticePolicy.looksLikeVersion("1.2.2"))
        assertTrue(UpdateNoticePolicy.looksLikeVersion("1.2.3-beta.1"))
        assertTrue(UpdateNoticePolicy.looksLikeVersion(" 2.0 "))
    }

    @Test
    fun `non-version strings are rejected`() {
        assertFalse(UpdateNoticePolicy.looksLikeVersion(null))
        assertFalse(UpdateNoticePolicy.looksLikeVersion(""))
        assertFalse(UpdateNoticePolicy.looksLikeVersion("latest"))
        assertFalse(UpdateNoticePolicy.looksLikeVersion("v1.2"))
    }
}
