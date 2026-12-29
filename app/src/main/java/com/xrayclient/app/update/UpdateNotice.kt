package com.xrayclient.app.update

import android.content.Context
import com.xrayclient.app.BuildConfig

/**
 * Чистая логика gate-а уведомления «Обновление успешно установлено» (без Android-зависимостей —
 * все сценарии покрыты JVM-тестами в UpdateNoticeTest).
 *
 * Ключ KEY_RESOLVED_VERSION в update_prefs запоминает версию, для которой окно уже закрыто
 * («Посмотреть изменения», «Позже», Back/тап вне окна), и одновременно служит базовой записью,
 * сделанной при чистой установке. Предыдущие версии приложения не писали этот ключ, поэтому его
 * отсутствие НЕ означает чистую установку: у существующих пользователей, обновившихся на версию с
 * этой функцией, ключа тоже нет, и окно должно появиться у них при следующем запуске.
 * Чистая установка отличается временами установки пакета: при чистой установке firstInstallTime
 * совпадает с lastUpdateTime (выставляются в одной транзакции установки), а при обновлении
 * lastUpdateTime становится строго новее (см. [isUpdatedInstall]).
 */
object UpdateNoticePolicy {

    /**
     * Допуск для «чистой установки»: при чистой установке оба времени выставляются в одной
     * транзакции установки, а реальное обновление заменяет APK не быстрее чем за несколько секунд
     * (скачивание + системный установщик). Небольшой запас страхует от особенностей прошивок.
     */
    const val FRESH_INSTALL_MARGIN_MS = 2_000L

    /** Решение gate-а для текущего запуска. */
    data class Decision(
        val show: Boolean,
        /** Предыдущая версия для пилюли «предыдущая → новая»; null — неизвестна (миграция) или не нужна. */
        val previousVersion: String?,
        val currentVersion: String,
        /**
         * Версия, которую нужно записать базой при решении «не показывать», если валидной записи
         * нет (чистая установка, восстановление из резервной копии). null — ничего не писать.
         */
        val persistBaseline: String?
    )

    /** Пакет обновлён поверх предыдущей установки (а не установлен начисто). */
    fun isUpdatedInstall(firstInstallTime: Long, lastUpdateTime: Long): Boolean =
        lastUpdateTime - firstInstallTime > FRESH_INSTALL_MARGIN_MS

    /** Строка похожа на номер версии; отфильтровывает повреждённые/устаревшие данные. */
    fun looksLikeVersion(value: String?): Boolean {
        val v = value?.trim()
        return !v.isNullOrEmpty() && VERSION_REGEX.matches(v)
    }

    private val VERSION_REGEX = Regex("""\d+(\.\d+)*[A-Za-z0-9._+-]*""")

    /**
     * Матрица решений (см. тесты):
     * 1. Значение ключа совпадает с текущей версией — не показывать (включая «уже закрыто»: любое
     *    закрытие записывает текущую версию).
     * 2. Ключ есть, версия изменилась, пакет реально обновлён — показать, предыдущая версия из ключа.
     * 3. Ключ есть, но таймстемпы говорят о чистой установке (восстановление из бэкапа с prefs старой
     *    версии) — правило чистой установки приоритетнее: не показывать, перезаписать базовую запись.
     * 4. Валидного ключа нет, но пакет обновлён — миграция с версии без функции: показать;
     *    предыдущая версия неизвестна; базовую запись НЕ писать (не помечать просмотренным до показа).
     * 5. Чистая установка — не показывать; записать базовую версию, чтобы следующие запуски не
     *    принимали отсутствие ключа за миграцию.
     */
    fun decide(storedVersion: String?, currentVersion: String, updatedInstall: Boolean): Decision {
        val trimmedStored = storedVersion?.trim()
        // Сырое равенство: даже при неожиданном формате версии «то же, что в прошлый раз» означает
        // «не показывать» — ключ записывает сам acknowledge().
        if (!trimmedStored.isNullOrEmpty() && trimmedStored == currentVersion.trim()) {
            return Decision(false, null, currentVersion, null)
        }
        val stored = trimmedStored?.takeIf { looksLikeVersion(it) }
        return when {
            stored != null && updatedInstall -> Decision(true, stored, currentVersion, null)
            stored != null -> Decision(false, null, currentVersion, currentVersion)
            updatedInstall -> Decision(true, null, currentVersion, null)
            else -> Decision(false, null, currentVersion, currentVersion)
        }
    }
}

/**
 * Android-обвязка для [UpdateNoticePolicy]: читает ключ из update_prefs (общего с [UpdateManager]),
 * берёт установленную версию и времена установки из PackageManager.
 * Вызывается один раз при первой композиции XrayApp; решение не блокирует запуск.
 */
object UpdateNotice {

    /** Версия, для которой окно уже закрыто; одновременно базовая запись чистой установки. */
    const val KEY_RESOLVED_VERSION = "notice_resolved_version"

    /** Фактическая установленная версия; при сбое PackageManager — версия сборки. */
    fun currentVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: BuildConfig.VERSION_NAME

    /**
     * Решение gate-а для текущего запуска. Если решение «не показывать» и валидной записи нет,
     * записывает базовую версию, чтобы следующие запуски не спутали её с миграцией.
     * Сбой чтения времён установки трактуется как чистая установка: лучше пропустить окно,
     * чем показать его на fresh install.
     */
    fun evaluate(context: Context): UpdateNoticePolicy.Decision {
        val prefs = context.getSharedPreferences(UpdateManager.PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY_RESOLVED_VERSION, null)
        val current = currentVersion(context)
        val updatedInstall = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            UpdateNoticePolicy.isUpdatedInstall(info.firstInstallTime, info.lastUpdateTime)
        }.getOrDefault(false)
        val decision = UpdateNoticePolicy.decide(stored, current, updatedInstall)
        decision.persistBaseline?.let { version ->
            prefs.edit().putString(KEY_RESOLVED_VERSION, version).apply()
        }
        return decision
    }

    /**
     * Помечает окно закрытым для текущей версии. Вызывается при любом закрытии («Посмотреть
     * изменения», «Позже», Back, тап вне окна) — НЕ вызывается до фактического показа, поэтому
     * убитый до закрытия процесс покажет окно снова при следующем запуске.
     */
    fun acknowledge(context: Context) {
        context.getSharedPreferences(UpdateManager.PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_RESOLVED_VERSION, currentVersion(context)).apply()
    }
}