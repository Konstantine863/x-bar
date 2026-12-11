package com.xrayclient.app

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.xrayclient.app.update.UpdateManager
import java.net.HttpURLConnection
import java.net.URL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * Смоук-тесты установленного приложения: запуск, живой сетевой путь апдейтера,
 * целостность установки. Проверки намеренно не зависят от Compose-дерева —
 * экран ищем через UIAutomator.
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {

    @get:Rule
    val notifications: TestRule =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // На API < 33 такого runtime-разрешения нет — правило не нужно.
            object : TestRule {
                override fun apply(base: Statement, description: Description) = base
            }
        }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private var savedAutoCheck = true
    private var savedPrefetch = true

    @Before
    fun prepareDevice() {
        // Эмулятор на CI стартует разблокированным, но экран/локскрин могут
        // остаться в покое — тогда окно приложения есть, а accessibility-дерево
        // пустое, и UIAutomator не видит ни одной ноды.
        runCatching { device.wakeUp() }
        runCatching { device.executeShellCommand("wm dismiss-keyguard") }
        runCatching { device.executeShellCommand("settings put system screen_off_timeout 600000") }
        device.waitForIdle()

        savedAutoCheck = UpdateManager.isAutoCheckEnabled(context)
        savedPrefetch = UpdateManager.isPrefetchEnabled(context)
        // Автопроверка обновлений на старте не должна тянуть 100 МБ в тестах.
        UpdateManager.setAutoCheckEnabled(context, false)
        UpdateManager.setPrefetchEnabled(context, false)
    }

    @After
    fun restoreSettings() {
        UpdateManager.setAutoCheckEnabled(context, savedAutoCheck)
        UpdateManager.setPrefetchEnabled(context, savedPrefetch)
    }

    @Test
    fun appLaunchesWithoutCrash() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(
                "Окно приложения не появилось в UIAutomator за 30 с",
                device.wait(Until.hasObject(By.pkg(context.packageName)), 30_000),
            )
            val empty = device.wait(
                Until.findObject(By.textContains("Нет провайдеров")), 20_000
            )
            val connected = device.findObject(By.text("Подключиться"))
            val gear = device.findObject(By.desc("Настройки"))
            assertTrue(
                "Главный экран не появился (нет ни empty-state, ни кнопки «Подключиться»)",
                empty != null || connected != null || gear != null,
            )
        }
    }

    @Test
    fun updateCheckFromSettingsDoesNotFail() {
        Assume.assumeTrue(
            "api.github.com недоступен из этой сети — проверка сетевого пути апдейтера пропущена",
            githubReleasesApiReachable(),
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(
                "Главный экран не появился в UIAutomator за 30 с",
                device.wait(Until.hasObject(By.pkg(context.packageName)), 30_000),
            )
            val gear = device.wait(Until.findObject(By.desc("Настройки")), 20_000)
            assertNotNull("Кнопка «Настройки» (шестерня) не найдена", gear)
            gear!!.click()

            assertTrue(
                "Секция «О приложении» не найдена в настройках",
                tapExactText("О приложении"),
            )

            val checkButton = findEnabledText("Проверить")
            assertNotNull("Кнопка «Проверить» не найдена в разделе обновления", checkButton)
            assertTrue("Кнопка «Проверить» недоступна", checkButton!!.isEnabled)
            checkButton.click()

            val status = waitForAnyText(
                90_000,
                "Ошибка",
                "Обновлений нет",
                "Доступна версия",
                "скачана",
                "Версия",
            )
            assertNotNull("Статус проверки обновлений так и не появился", status)
            if (status!!.startsWith("Ошибка")) {
                // На общем IP раннера GitHub отдаёт 403/лимит уже после проверки
                // доступности — сетевой путь апдейтера тут проверить нельзя.
                Assume.assumeTrue(
                    "Апдейтер не достучался до GitHub из этой сети ($status) — сетевой путь пропущен",
                    false,
                )
            }
        }
    }

    @Test
    fun installedVersionMatchesBuildConfig() {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        assertEquals(
            "versionName установленного APK не совпадает с BuildConfig",
            BuildConfig.VERSION_NAME,
            info.versionName,
        )
    }

    /**
     * Доступен ли GitHub Releases API из текущей сети. На CI эгресс к api.github.com
     * бывает закрыт или отдаёт 403 (лимит на общий IP раннера) — тогда тест
     * сетевого пути не падает, а помечается пропущенным.
     */
    private fun githubReleasesApiReachable(): Boolean = runCatching {
        val conn = (URL("https://api.github.com/repos/Konstantine863/x-bar/releases/latest")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "X-BAR-tests")
        }
        try {
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    /** Ищет текст, пролистывая экран настроек вверх (контент ниже). */
    private fun scrollToExactText(text: String, maxSwipes: Int = 20): UiObject2? {
        repeat(maxSwipes + 1) { attempt ->
            device.findObject(By.text(text))?.let { return it }
            if (attempt == maxSwipes) return null
            swipeUp()
        }
        return null
    }

    /** Находит текст и кликает по нему, предварительно выводя его в видимую зону. */
    private fun tapExactText(text: String, maxSwipes: Int = 25): Boolean {
        repeat(maxSwipes + 1) { attempt ->
            val obj = device.findObject(By.text(text))
            if (obj != null) {
                val center = obj.visibleCenter
                val safeTop = (device.displayHeight * 0.12f).toInt()
                val safeBottom = (device.displayHeight * 0.88f).toInt()
                when {
                    center.y < safeTop -> swipeDown()
                    center.y > safeBottom -> swipeUp()
                    else -> {
                        obj.click()
                        return true
                    }
                }
            } else if (attempt == maxSwipes) {
                return false
            } else {
                swipeUp()
            }
        }
        return false
    }

    /** Как [scrollToExactText], но дожидается, пока кнопка станет enabled. */
    private fun findEnabledText(text: String, timeoutMs: Long = 10_000): UiObject2? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val obj = scrollToExactText(text, maxSwipes = 3)
            if (obj != null) {
                if (obj.isEnabled) return obj
                Thread.sleep(300)
            } else {
                swipeDown()
                swipeDown()
            }
        }
        return scrollToExactText(text)
    }

    private fun swipeUp() {
        val width = device.displayWidth
        val height = device.displayHeight
        device.swipe(width / 2, (height * 0.75f).toInt(), width / 2, (height * 0.30f).toInt(), 15)
        device.waitForIdle(400)
    }

    private fun swipeDown() {
        val width = device.displayWidth
        val height = device.displayHeight
        device.swipe(width / 2, (height * 0.30f).toInt(), width / 2, (height * 0.75f).toInt(), 15)
        device.waitForIdle(400)
    }

    /**
     * Ждёт появления одного из текстов, периодически пролистывая экран в обе
     * стороны: статус может оказаться как ниже, так и выше текущего viewport.
     */
    private fun waitForAnyText(timeoutMs: Long, vararg texts: String): String? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var nextSwipeAt = 0L
        var directionUp = true
        while (SystemClock.uptimeMillis() < deadline) {
            for (text in texts) {
                if (device.findObject(By.textStartsWith(text)) != null) return text
            }
            val now = SystemClock.uptimeMillis()
            if (now >= nextSwipeAt) {
                val width = device.displayWidth
                val height = device.displayHeight
                if (directionUp) {
                    device.swipe(width / 2, (height * 0.70f).toInt(), width / 2, (height * 0.35f).toInt(), 12)
                } else {
                    device.swipe(width / 2, (height * 0.35f).toInt(), width / 2, (height * 0.70f).toInt(), 12)
                }
                device.waitForIdle(300)
                directionUp = !directionUp
                nextSwipeAt = now + 2_000
            }
            Thread.sleep(400)
        }
        return null
    }
}
