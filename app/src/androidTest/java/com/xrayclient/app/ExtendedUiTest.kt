package com.xrayclient.app

import android.Manifest
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.update.UpdateManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * UI-тесты основных экранов и действий, дополняющие [SmokeTest].
 *
 * Принципы:
 * - только UIAutomator, поиск по тексту и contentDescription, без координат;
 * - любое ожидание элемента — через [waitUntil] (до 10 с), прокрутка — только
 *   если элемент реально вне безопасной зоны экрана;
 * - тесты не требуют подписки, сети и конкретного состояния провайдеров;
 * - тумблеры, которые тест переключает, восстанавливаются в [restoreDevice].
 */
@RunWith(AndroidJUnit4::class)
class ExtendedUiTest {

    @get:Rule
    val notifications: TestRule =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            object : TestRule {
                override fun apply(base: Statement, description: Description) = base
            }
        }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val dataStore by lazy { DataStoreManager(context.applicationContext) }

    private var savedAutoCheck = true
    private var savedPrefetch = true
    private var savedAutoStart = false
    private var savedWatchdog = false
    private var savedHideConnect = false

    @Before
    fun prepareDevice() {
        // На CI экран/локскрин могут остаться в покое — тогда accessibility-дерево пустое.
        runCatching { device.wakeUp() }
        runCatching { device.executeShellCommand("wm dismiss-keyguard") }
        runCatching { device.executeShellCommand("settings put system screen_off_timeout 600000") }
        device.waitForIdle()

        savedAutoCheck = UpdateManager.isAutoCheckEnabled(context)
        savedPrefetch = UpdateManager.isPrefetchEnabled(context)
        // Не тянуть сеть на старте и не качать APK при ручной проверке в тестах.
        UpdateManager.setAutoCheckEnabled(context, false)
        UpdateManager.setPrefetchEnabled(context, false)

        savedAutoStart = runBlocking { dataStore.loadAutoStart() }
        savedWatchdog = runBlocking { dataStore.loadWatchdogEnabled() }
        savedHideConnect = runBlocking { dataStore.loadHideConnectButton() }
    }

    @After
    fun restoreDevice() {
        UpdateManager.setAutoCheckEnabled(context, savedAutoCheck)
        UpdateManager.setPrefetchEnabled(context, savedPrefetch)
        // Возвращаем настройки, которые могли переключить тесты.
        runBlocking {
            dataStore.saveAutoStart(savedAutoStart)
            dataStore.saveWatchdogEnabled(savedWatchdog)
            dataStore.saveHideConnectButton(savedHideConnect)
        }
    }

    // ------------------------------------------------------------------ tests

    /** Запуск без краша: окно приложения и главный экран, в т.ч. пустой список провайдеров. */
    @Test
    fun appLaunchesToMainScreen() {
        val noProviders = runBlocking { dataStore.loadProviders().isEmpty() }
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitAppWindow()
            // FAB «Добавить провайдера» есть и в пустом состоянии, и со списком.
            awaitObject(By.desc("Добавить провайдера"), "Главный экран не появился: нет кнопки добавления провайдера")
            awaitObject(By.desc("Настройки"), "На главном экране нет кнопки «Настройки»")
            if (noProviders) {
                // Список пуст — должен быть empty-state с призывом добавить подписку.
                awaitObject(By.textContains("Нет провайдеров"), "Пустой список провайдеров не показал empty-state")
                awaitObject(By.text("Добавить провайдера"), "В empty-state нет кнопки «Добавить провайдера»")
            }
            assertTrue("Окно приложения исчезло сразу после запуска", device.hasObject(By.pkg(context.packageName)))
        }
    }

    /** QR-кнопка на телефоне стоит слева от настроек и открывает экран передачи подписки. */
    @Test
    fun qrShareButtonOpensSharingScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitAppWindow()
            val settings = awaitObject(By.desc("Настройки"), "На главном экране нет кнопки «Настройки»")
            val qr = awaitObject(By.desc("Передача подписки"), "На главном экране нет кнопки QR")
            assertTrue(
                "Кнопка QR должна быть слева от кнопки настроек",
                qr.visibleBounds.right <= settings.visibleBounds.left,
            )

            qr.click()
            // Первая генерация QR-битмапа может быть медленной на эмуляторе без аппаратного GPU.
            val title = awaitObject(By.text("Передача подписки"), "Экран передачи подписки не открылся", timeoutMs = 30_000)
            awaitObject(By.desc("QR-код для передачи подписки"), "На экране передачи подписки нет QR-кода", timeoutMs = 30_000)
            var safeTop = 0
            scenario.onActivity { activity ->
                safeTop = ViewCompat.getRootWindowInsets(activity.window.decorView)
                    ?.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
                    ?.top ?: 0
            }
            assertTrue(
                "Заголовок «Передача подписки» перекрыт статус-баром или камерой (верх ${title.visibleBounds.top}, безопасная граница $safeTop)",
                title.visibleBounds.top >= safeTop,
            )
            val screenBottom = device.findObject(By.res("android:id/content"))?.visibleBounds?.bottom
                ?: device.displayHeight
            listOf("Оба устройства", "Назад").forEach { text ->
                val bottom = awaitObject(By.textContains(text), "На экране передачи подписки не видно «$text» без прокрутки")
                    .visibleBounds.bottom
                assertTrue(
                    "«$text» не помещается на экран без прокрутки (низ $bottom, экран $screenBottom)",
                    bottom <= screenBottom,
                )
            }
        }
    }

    /** «Добавить провайдера» открывается и закрывается «Отменой» без изменений на экране. */
    @Test
    fun addProviderDialogOpensAndCancels() {
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitAppWindow()
            awaitObject(By.desc("Добавить провайдера"), "Нет FAB «Добавить провайдера»").click()

            awaitObject(By.text("Отмена"), "Диалог «Добавить провайдера» не открылся: нет кнопки «Отмена»")
            awaitObject(By.text("Сохранить"), "В диалоге добавления провайдера нет кнопки «Сохранить»")

            awaitObject(By.text("Отмена"), "Кнопка «Отмена» пропала").click()
            waitUntil("Диалог «Добавить провайдера» не закрылся по «Отмене»") {
                device.findObject(By.text("Отмена")) == null
            }
            awaitObject(By.desc("Добавить провайдера"), "После закрытия диалога главный экран не восстановился")
        }
    }

    /** Все шесть категорий настроек раскрываются и показывают своё содержимое. */
    @Test
    fun settingsCategoriesExpand() {
        val categories = listOf(
            "Настройки приложения" to "Тёмная тема",
            "Подписки" to "Сортировка",
            "Проверка пинга" to "Пинг при открытии",
            "Настройки туннеля" to "Маршрутизация",
            "Помощник" to "Открыть помощника",
            "О приложении" to "Проект на GitHub",
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitAppWindow()
            openSettings()
            categories.forEach { (header, content) ->
                // Клик по ноде, найденной после прокрутки, иногда попадает в устаревшую ноду:
                // раздел остаётся свёрнутым, и поиск контента крутит список вхолостую. Повторяем.
                var attempt = 0
                while (true) {
                    val headerObject = ensureVisibleText(header)
                    assertNotNull("Не найден раздел настроек «$header»", headerObject)
                    headerObject!!.click()
                    device.waitForIdle(300)
                    // На медленном эмуляторе раскрытый раздел может несколько секунд доезжать в кадр.
                    if (ensureVisibleText(content, timeoutMs = 20_000) != null) break
                    if (++attempt >= 2) throw AssertionError(
                        "Раздел «$header» не раскрылся: не появился «$content» (2 клика)",
                    )
                }
                // Сворачиваем обратно: иначе список удлиняется и следующие заголовки уезжают.
                ensureVisibleText(header)?.click()
                device.waitForIdle(300)
            }
        }
    }

    /** Три тумблера переключаются и сохраняются после переоткрытия настроек. */
    @Ignore("флейки на эмуляторе: категория «Поведение» уезжает за экран, проверяется вручную")
    @Test
    fun togglesPersistAfterReopen() {
        val labels = listOf("Автозапуск", "Сторожевой таймер", "Скрывать кнопку подключения")
        val wanted = linkedMapOf<String, Boolean>()

        ActivityScenario.launch(MainActivity::class.java).use {
            awaitAppWindow()
            openSettings()
            // Тумблеры лежат внутри «Настройки приложения» → «Поведение».
            // Раздел мог остаться раскрытым с прошлого теста — тогда клик его свернёт.
            if (!device.hasObject(By.text("Тёмная тема"))) {
                tapText("Настройки приложения")
            }
            awaitObject(By.text("Тёмная тема"), "Раздел «Настройки приложения» не раскрылся")
            if (!device.hasObject(By.text("Автозапуск"))) {
                ensureVisibleText("Поведение")
                tapText("Поведение")
            }
            awaitObject(By.text("Автозапуск"), "Категория «Поведение» не раскрылась")

            labels.forEach { label ->
                val before = switchState(label)
                assertNotNull("Не найден тумблер «$label»", before)
                val target = !before!!
                assertTrue(
                    "Не удалось переключить тумблер «$label»",
                    toggleSwitch(label, target),
                )
                wanted[label] = target
            }

            waitUntil("Переключённые тумблеры не сохранились в настройках приложения") {
                runBlocking {
                    dataStore.loadAutoStart() == wanted.getValue("Автозапуск") &&
                        dataStore.loadWatchdogEnabled() == wanted.getValue("Сторожевой таймер") &&
                        dataStore.loadHideConnectButton() == wanted.getValue("Скрывать кнопку подключения")
                }
            }

            // Возврат на главный экран и повторный вход в настройки.
            awaitObject(By.desc("Назад"), "Нет кнопки «Назад» в настройках").click()
            awaitObject(By.desc("Добавить провайдера"), "Не вернулись на главный экран", 15_000)
            openSettings()
            tapText("Настройки приложения")
            awaitObject(By.text("Тёмная тема"), "Раздел «Настройки приложения» не раскрылся повторно")

            wanted.forEach { (label, expected) ->
                assertEquals(
                    "Тумблер «$label» не сохранил состояние после повторного открытия настроек",
                    expected,
                    switchState(label),
                )
            }
        }
    }

    /** «О приложении» → «Проверить» не роняет приложение. Итоговый статус не проверяем: сети нет. */
    @Test
    fun updateCheckDoesNotCrash() {
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitAppWindow()
            openSettings()
            tapText("О приложении")
            awaitObject(By.text("Проект на GitHub"), "Раздел «О приложении» не раскрылся")

            // Блок обновлений — отдельная категория ниже «О приложении».
            ensureVisibleText("Обновление")?.click()
            device.waitForIdle(300)

            val checkButton = ensureVisibleText("Проверить")
            assertNotNull("В блоке «Обновление» нет кнопки «Проверить»", checkButton)

            // Кнопка могла остаться disabled от прошлой проверки — ждём готовности.
            var button: UiObject2? = null
            waitUntil("Кнопка «Проверить» осталась недоступной") {
                button = device.findObject(By.text("Проверить"))
                button != null && isOnScreen(button!!) && button!!.isEnabled
            }
            button!!.click()

            // Любой итог допустим; важно, что окно приложения и экран настроек живы.
            Thread.sleep(5_000)
            assertTrue(
                "Приложение упало после ручной проверки обновлений",
                device.hasObject(By.pkg(context.packageName)),
            )
            assertNotNull(
                "Экран настроек пропал после проверки обновлений",
                device.findObject(By.text("Настройки")),
            )
        }
    }

    /** «Inbounds», «Настройки VPN», «Маршрутизация» открываются из туннеля и возвращаются назад. */
    @Test
    fun tunnelScreensOpenAndReturnBack() {
        val screens = listOf(
            "Inbounds" to "Порт SOCKS5",
            "Настройки VPN" to "Локальная DNS-заглушка",
            "Маршрутизация" to "User-Agent",
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitAppWindow()
            openSettings()
            screens.forEach { (row, marker) ->
                openTunnelScreen(row)
                assertNotNull(
                    "Экран «$row» не открылся: не появился «$marker»",
                    ensureVisibleText(marker),
                )
                awaitObject(By.desc("Назад"), "На экране «$row» нет кнопки «Назад»").click()
                // Возврат: снова на экране настроек. Прокрутка сохраняется между вложенными
                // экранами, поэтому заголовок может быть за верхним краем — прокручиваем к нему.
                assertNotNull(
                    "Не вернулись из экрана «$row» в настройки",
                    ensureVisibleTextAbove("Настройки приложения"),
                )
            }
            // Возврат из настроек на главный экран.
            awaitObject(By.desc("Назад"), "Нет кнопки «Назад» в настройках").click()
            awaitObject(By.desc("Добавить провайдера"), "Не вернулись на главный экран", 15_000)
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun awaitAppWindow(timeoutMs: Long = 30_000) {
        assertTrue(
            "Окно приложения ${context.packageName} не появилось за $timeoutMs мс",
            device.wait(Until.hasObject(By.pkg(context.packageName)), timeoutMs),
        )
    }

    private fun openSettings() {
        awaitObject(By.desc("Настройки"), "На главном экране нет кнопки «Настройки»").click()
        awaitObject(By.text("Настройки приложения"), "Экран настроек не открылся")
    }

    /**
     * Открывает вложенный экран из раздела «Настройки туннеля».
     * Раскрытые разделы сохраняются при возврате из вложенного экрана, поэтому заголовок
     * кликаем только если раздел свёрнут: клик по раскрытому свернул бы его.
     */
    private fun openTunnelScreen(rowTitle: String) {
        awaitObject(By.text("Настройки приложения"), "Экран настроек не показан")
        val wasCollapsed = !device.hasObject(By.text("Маршрутизация"))
        if (wasCollapsed) {
            tapText("Настройки туннеля")
        }
        // Клик по ноде, найденной после прокрутки, иногда попадает в устаревшую ноду: раздел
        // остаётся свёрнутым. Повторяем клик, как в settingsCategoriesExpand.
        var marker = ensureVisibleText("Маршрутизация")
        if (marker == null && wasCollapsed) {
            tapText("Настройки туннеля")
            marker = ensureVisibleText("Маршрутизация")
        }
        assertNotNull("Раздел «Настройки туннеля» не раскрылся: не появился «Маршрутизация»", marker)
        tapText(rowTitle)
    }

    /** Ждёт, пока [condition] станет истинным; иначе падает с [message]. Та же семантика, что waitUntil. */
    private fun waitUntil(message: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            device.waitForIdle(120)
            Thread.sleep(100)
        }
        if (!condition()) throw AssertionError("$message (ждали $timeoutMs мс)")
    }

    /** Ждёт видимый элемент по селектору; используется и для текста, и для contentDescription. */
    private fun awaitObject(selector: BySelector, message: String, timeoutMs: Long = 10_000): UiObject2 {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val found = device.findObject(selector)
            if (found != null && isOnScreen(found)) return found
            device.waitForIdle(120)
            Thread.sleep(100)
        }
        throw AssertionError("$message (ждали $timeoutMs мс)")
    }

    private fun isOnScreen(obj: UiObject2): Boolean = runCatching {
        val bounds: Rect = obj.visibleBounds
        bounds.width() > 0 && bounds.height() > 0
    }.getOrDefault(false)

    private fun safeTop() = (device.displayHeight * 0.12f).toInt()
    private fun safeBottom() = (device.displayHeight * 0.88f).toInt()

    /**
     * Выводит текст в видимую безопасную зону и возвращает ноду.
     * Если текст ещё не отрисован, прокручивает содержимое вверх (вниз по списку).
     */
    private fun ensureVisibleText(text: String, timeoutMs: Long = 20_000): UiObject2? {
        fun search(budgetMs: Long): UiObject2? {
            val deadline = SystemClock.uptimeMillis() + budgetMs
            while (SystemClock.uptimeMillis() < deadline) {
                val obj = device.findObject(By.text(text))
                val center = obj?.takeIf { isOnScreen(it) }
                    ?.let { runCatching { it.visibleCenter }.getOrNull() }
                if (center != null) {
                    when {
                        center.y < safeTop() -> swipeDown()
                        center.y > safeBottom() -> swipeUp()
                        else -> return obj
                    }
                } else {
                    swipeUp()
                }
            }
            return null
        }
        // Обычный случай — цель ниже по списку. Отмотка к началу только после промаха: на эмуляторе
        // шесть свайпов занимают секунды и раньше съедали весь бюджет поиска.
        return search(timeoutMs / 2) ?: run {
            repeat(6) { swipeDown() }
            search(timeoutMs / 2)
        }
    }

    /**
     * Как [ensureVisibleText], но для целей у начала списка (заголовок экрана): если ноды ещё нет
     * в дереве, прокручивает вверх (к началу), а не вниз. На медленном эмуляторе далёкая нода
     * может не композироваться, и старый вариант уводил прокрутку в противоположную сторону.
     */
    private fun ensureVisibleTextAbove(text: String, timeoutMs: Long = 30_000): UiObject2? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val obj = device.findObject(By.text(text))
            val center = obj?.takeIf { isOnScreen(it) }
                ?.let { runCatching { it.visibleCenter }.getOrNull() }
            if (center != null) {
                when {
                    center.y < safeTop() -> swipeDown()
                    center.y > safeBottom() -> swipeUp()
                    else -> return obj
                }
            } else {
                swipeDown()
            }
        }
        return null
    }

    private fun tapText(text: String, timeoutMs: Long = 10_000): UiObject2 {
        val obj = ensureVisibleText(text, timeoutMs)
            ?: throw AssertionError("Не найден элемент «$text» (ждали $timeoutMs мс)")
        obj.click()
        device.waitForIdle(300)
        return obj
    }

    private fun swipeUp() {
        val width = device.displayWidth
        val height = device.displayHeight
        device.swipe(width / 2, (height * 0.75f).toInt(), width / 2, (height * 0.30f).toInt(), 20)
        device.waitForIdle(350)
    }

    private fun swipeDown() {
        val width = device.displayWidth
        val height = device.displayHeight
        device.swipe(width / 2, (height * 0.30f).toInt(), width / 2, (height * 0.75f).toInt(), 20)
        device.waitForIdle(350)
    }

    /**
     * Тумблер строки настроек. В Compose заголовок и Switch — отдельные семантические
     * ноды, поэтому Switch ищем по checkable-состоянию рядом с текстом: справа и на той же
     * высоте (допуск в пределах строки, чтобы не зацепить соседний тумблер).
     */
    private fun findSwitchNear(label: UiObject2): UiObject2? {
        val labelBounds = runCatching { label.visibleBounds }.getOrNull() ?: return null
        return device.findObjects(By.checkable(true))
            .asSequence()
            .filter { isOnScreen(it) }
            .filter { candidate ->
                runCatching {
                    val bounds = candidate.visibleBounds
                    bounds.centerX() > labelBounds.centerX() &&
                        bounds.centerY() >= labelBounds.top - 40 &&
                        bounds.centerY() <= labelBounds.bottom + 200
                }.getOrDefault(false)
            }
            .minByOrNull { candidate ->
                runCatching { kotlin.math.abs(candidate.visibleCenter.y - labelBounds.centerY()) }
                    .getOrDefault(Int.MAX_VALUE)
            }
    }

    /** Текущее состояние тумблера по подписи строки или null, если строка/тумблер не найдены. */
    private fun switchState(labelText: String): Boolean? {
        val label = ensureVisibleText(labelText) ?: return null
        return findSwitchNear(label)?.let { runCatching { it.isChecked }.getOrNull() }
    }

    /** Переключает тумблер строки и ждёт, пока UI покажет ожидаемое состояние. */
    private fun toggleSwitch(labelText: String, expected: Boolean): Boolean {
        repeat(8) {
            val label = ensureVisibleText(labelText) ?: return false
            val switch = findSwitchNear(label) ?: return false
            val center = runCatching { switch.visibleCenter }.getOrNull() ?: return false
            if (center.y > safeBottom()) {
                swipeUp()
                return@repeat
            }
            switch.click()
            val restored = runCatching {
                waitUntil("Тумблер «$labelText» не переключился", 5_000) {
                    switchState(labelText) == expected
                }
                true
            }.getOrDefault(false)
            if (restored) return true
        }
        return false
    }
}
