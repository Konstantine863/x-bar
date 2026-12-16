# Tasks: Режим Android TV

**Input**: Design documents from `/specs/001-android-tv-mode/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/tv-mode-api.md](./contracts/tv-mode-api.md)

**Tests**: включены — SC-004 спеки требует тесты на определение режима и его сохранение.

**Organization**: задачи сгруппированы по пользовательским историям; US1 и US2 — оба P1, US3 — P2, US4 — P3.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: можно делать параллельно (разные файлы, нет зависимостей)
- **[Story]**: US1, US2, US3, US4
- В описании — точные пути файлов

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: ветка и базовые снимки для доказательства «телефон не меняется».

- [ ] T001 Создать ветку `feat/tv-mode` от `main` и убедиться, что рабочее дерево чистое
- [ ] T002 [P] Снять базовые скриншоты телефона (главный экран, список серверов, настройки) в `build/phone-before-*.png` через `adb exec-out screencap` по сценарию [quickstart.md](./quickstart.md) п.2
- [ ] T003 [P] Зафиксировать базовый прогон: `gradlew.bat :app:testDebugUnitTest --console=plain "-Dorg.gradle.api.jvmargs=-Xmx3g"` с `-Dfile.encoding=Cp1251` — сохранить число тестов и результат

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: ядро режима — без него ни одна история не реализуется.

**⚠️ CRITICAL**: US1–US4 начинаются только после этой фазы.

- [ ] T004 [P] Написать падающий unit-тест `TvModeTest` в `app/src/test/java/com/xrayclient/app/ui/tv/TvModeTest.kt`: `parse(null)=AUTO`, `parse("on")=ON`, `parse("мусор")=AUTO`, `serialize` для трёх значений (контракт `TvMode.parse/serialize` из [contracts/tv-mode-api.md](./contracts/tv-mode-api.md) п.1)
- [ ] T005 Создать `app/src/main/java/com/xrayclient/app/ui/tv/TvMode.kt`: `enum TvModeSetting { AUTO, ON, OFF }`, `isTvDevice(context)` (LEANBACK или `uiMode.type == UI_MODE_TYPE_TELEVISION`), `effective(context, setting)`, `parse`, `serialize`, `val LocalTvMode = compositionLocalOf { false }` — по контракту [contracts/tv-mode-api.md](./contracts/tv-mode-api.md) п.1; тест T004 должен стать зелёным
- [ ] T006 [P] Добавить в `app/src/main/java/com/xrayclient/app/data/DataStoreManager.kt` ключ `tv_mode` (`stringPreferencesKey`), `val tvMode: Flow<TvModeSetting>` (по умолчанию `auto`) и `suspend fun saveTvMode(setting)`; значение и правила — `data-model.md` «Режим ТВ».`tv_mode` (`auto`/`on`/`off`, отсутствие ключа = `auto`, мусор = `auto`)
- [ ] T007 [P] Создать `app/src/main/java/com/xrayclient/app/ui/tv/TvFocus.kt`: `Modifier.tvFocus(enabled = LocalTvMode.current, shape, scale)` (рамка 2dp + scale по `onFocusChanged`, no-op при `false`), `Modifier.tvFocusGroup()`, `tvContentPadding(base)` с overscan 24dp — по контракту [contracts/tv-mode-api.md](./contracts/tv-mode-api.md) п.3

**Checkpoint**: `TvModeTest` зелёный, приложение собирается, режим можно включать программно.

---

## Phase 3: User Story 1 - Управление с пульта на телевизоре (Priority: P1) 🎯 MVP

**Goal**: на TV приложение полностью управляется пультом: видимый фокус, одиночные нажатия, overscan, запуск из TV-лаунчера.

**Independent Test**: на TV-эмуляторе пройти «запуск → выбор узла → подключение → отключение» только `KEYCODE_DPAD_*`/`ENTER`/`BACK` и увидеть фокус на каждом шаге.

### Implementation for User Story 1

- [ ] T008 [US1] В `app/src/main/AndroidManifest.xml` добавить `<uses-feature android:name="android.software.leanback" android:required="false"/>` и `<uses-feature android:name="android.hardware.touchscreen" android:required="false"/>`, категорию `LEANBACK_LAUNCHER` в MainActivity; обычная `LAUNCHER` остаётся (контракт [contracts/tv-mode-api.md](./contracts/tv-mode-api.md) п.5)
- [ ] T009 [US1] В `app/src/main/java/com/xrayclient/app/MainActivity.kt`: собрать `tvMode` из DataStore, вычислить `TvMode.effective`, обернуть контент в `CompositionLocalProvider(LocalTvMode provides tvActive)`; TV-масштаб в существующем блоке `LocalDensity` (строки ~107-111): `density * 0.75`, `fontScale * 1.15`; `requestListeningState`/`requestMaxRefreshRate` вызывать только при `!tvActive`
- [ ] T010 [P] [US1] В `app/src/main/java/com/xrayclient/app/ui/screens/ConnectionScreen.kt` задать начальный фокус на кнопку «Подключиться» (`FocusRequester` + `LaunchedEffect`) и навесить `Modifier.tvFocus()` на кнопку подключения и основные действия; при `LocalTvMode` — overscan-паддинги
- [ ] T011 [US1] В `app/src/main/java/com/xrayclient/app/ui/screens/ServerListScreen.kt`: `tvFocus` на карточках узлов, `tvFocusGroup` на строках; при `LocalTvMode` двойное нажатие заменяется одиночным OK (правка вокруг `isDoubleTap` на ~:1076 и `combinedClickable` на ~:1950); пять иконок шапки провайдера при TV убрать в меню ⋮
- [ ] T012 [P] [US1] В `app/src/main/java/com/xrayclient/app/ui/screens/AddSubscriptionScreen.kt`: `tvFocus` на поле ссылки и кнопках, начальный фокус на поле; кнопку QR-сканера при `LocalTvMode` не показывать (было ~:282)
- [ ] T013 [US1] В `app/src/main/java/com/xrayclient/app/ui/screens/SettingsScreen.kt` при `LocalTvMode` скрыть секцию «Помощник» (~:1186-1200), пункт «своя картинка фона» и настройки QS-плитки; значения соответствующих настроек не трогать (FR-009). Секция «Режим ТВ» на этом шаге ещё не добавляется — это US3
- [ ] T014 [US1] Проверка на TV: поднять AVD `android-tv` (x86_64), установить debug APK, пройти сценарий `adb shell input keyevent` из [quickstart.md](./quickstart.md) п.3 и сохранить `build/tv-focus.png` + лог нажатий; проверить SC-001 (≤8 нажатий) и SC-002 (фокус не застревает)

**Checkpoint**: US1 работает на TV независимо от US2–US4; телефон при этом ещё не проверялся.

---

## Phase 4: User Story 2 - Телефонная версия не меняется (Priority: P1)

**Goal**: при `tv_mode = auto` на телефоне поведение и внешний вид совпадают с базовой версией.

**Independent Test**: сравнить `build/phone-after-*.png` с `build/phone-before-*.png`; вручную проверить двойное нажатие по группе, ассистента, QR, шрифты.

### Implementation for User Story 2

- [ ] T015 [US2] Проверить по коду, что все TV-правки T008–T013 закрыты условием `LocalTvMode.current` или `isTv` (grep `LocalTvMode`, `tvFocus`, `isTvDevice` по `app/src/main/java`); найденные безусловные изменения масштаба/скрытий — обернуть флагом
- [ ] T016 [US2] Повторить сценарий [quickstart.md](./quickstart.md) п.2 на телефоне (192.168.1.129:42021): установить APK, снять `build/phone-after-*.png`, сравнить с ``phone-before``; вручную проверить двойное нажатие по группе, доступность ассистента, QR и своей картинки фона
- [ ] T017 [US2] Прогнать существующие unit/instrumented проверки: `gradlew.bat :app:testDebugUnitTest` (138+ тестов, включая новые `TvModeTest`) и записать результат в PR

**Checkpoint**: телефон без отличий; SC-003 подтверждён скриншотами.

---

## Phase 5: User Story 3 - Ручное включение для боксов без Android TV (Priority: P2)

**Goal**: переключатель «Режим ТВ: авто / включён / выключен» в настройках, применяется без перезапуска и сохраняется.

**Independent Test**: на телефоне включить режим вручную — интерфейс перестроился; выключить — вернулся; после перезапуска значение сохранилось.

### Implementation for User Story 3

- [ ] T018 [US3] В `app/src/main/java/com/xrayclient/app/ui/screens/SettingsScreen.kt` добавить секцию «Режим ТВ» с тремя вариантами (авто/включён/выключен), привязанную к `saveTvMode` (значения — `data-model.md` «Режим ТВ».`tv_mode`); выбранное значение показывать в подписи секции
- [ ] T019 [US3] Убедиться, что смена `tv_mode` доходит до `MainActivity` без перезапуска (сбор `tvMode` как state, `CompositionLocalProvider` пересоздаёт `LocalTvMode`) и не вызывает stop/start VPN-сервиса (FR-013)
- [ ] T020 [US3] Проверка: на телефоне включить/выключить режим при активном подключении, снять скриншоты «включён» и «после перезапуска»; зафиксировать, что статус туннеля не изменился (SC-005)

**Checkpoint**: US1–US3 работают; на TV можно принудительно выключить режим.

---

## Phase 6: User Story 4 - Установка на 64-битную приставку (Priority: P3)

**Goal**: релизный APK только arm64-v8a, приложение видно в TV-лаунчере с баннером.

**Independent Test**: `assembleRelease` → `aapt dump badging` показывает `native-code: 'arm64-v8a'`; установка на arm64-приставку и запуск из TV-лаунчера.

### Implementation for User Story 4

- [ ] T021 [P] [US4] Добавить баннер `app/src/main/res/drawable-nodpi/tv_banner.png` (320×180, тёмный фон приложения, логотип/название) и `android:banner="@drawable/tv_banner"` в `<application>` `app/src/main/AndroidManifest.xml`
- [ ] T022 [US4] В `app/build.gradle.kts` ограничить release архитектурой `arm64-v8a` через `androidComponents.onVariants` (фолбэк — `splits.abi`); debug оставить `arm64-v8a` + `x86_64` (нужно инструментальным тестам CI)
- [ ] T023 [US4] Собрать `gradlew.bat :app:assembleRelease` и проверить `aapt dump badging` (архитектуры, `leanback`, `touchscreen`, `banner`) по [quickstart.md](./quickstart.md) п.5; установить APK на arm64-приставку/эмулятор arm64 и запустить

**Checkpoint**: все истории закрыты; релизный APK ставится на TV-приставку.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [ ] T024 [P] Обновить `docs/PROJECT-STRUCTURE.md` (файлы `ui/tv/`, ключ `tv_mode`, TV-режим) и `README.md` в части запуска на TV — двуязычно, английский первым
- [ ] T025 Пройти [quickstart.md](./quickstart.md) целиком (сборка, телефон, TV, ручной режим, release) и приложить артефакты: скриншоты, вывод тестов, `aapt`
- [ ] T026 Открыть PR из `feat/tv-mode` в `main` по [docs/AGENT-WORKFLOW.md](C:/X-BAR/docs/AGENT-WORKFLOW.md): заголовок `EN title / RU title`, тело EN + `---` + RU, дождаться трёх зелёных чеков и смержить merge-коммитом (SC-003/SC-004 доказательства — в теле PR)

---

## Phase 8: User Story 5 - Передача подписки с телефона на TV (Priority: P2)

**Goal**: в шапке списка серверов телефона (рядом с меню «Обновить, открепить, Поместить вверх») появляется кнопка «Поделиться». При нажатии пользователь выбирает: QR-код (сканирование с TV + отправка по Wi-Fi) или JSON-файл (только ссылка подписки).

**Independent Test**: на TV-эмуляторе и телефоне в одной сети: TV показывает QR, телефон сканирует его, подписка появляется на TV. Также: телефон создаёт JSON с ссылкой подписки, пользователь передаёт его на TV, подписка появляется на TV.

### Implementation for User Story 5

- [ ] T027 [US5] Research: спроектировать протокол QR-передачи подписки — формат QR-кода (IP, порт, токен), TCP-сервер на TV, клиент на телефоне, таймауты, обработка ошибок
- [ ] T028 [US5] TV-сторона: создать `app/src/main/java/com/xrayclient/app/tv/TvSubscriptionShare.kt` с классом `TvSubscriptionServer` — запускает TCP-сервер на случайном порту, генерирует QR-код с IP-адресом TV, портом и одноразовым токеном (15 минут)
- [ ] T029 [US5] TV-сторона: в `MainActivity.kt` при активном TV-режиме показывать кнопку «Поделиться подпиской» в секции «Режим ТВ» настроек; при нажатии открывать экран с QR-кодом и таймером действия токена
- [ ] T030 [US5] TV-сторона: реализовать приём подписки — TCP-сервер слушает подключение, валидирует токен, принимает JSON с подпиской, сохраняет в DataStore через `SubscriptionManager.saveSubscription()`
- [ ] T031 [US5] Телефонная сторона: в `ServerListScreen.kt` в шапке списка серверов (рядом с меню «Обновить, открепить, Поместить вверх») добавить кнопку «Поделиться» при активном TV-режиме
- [ ] T032 [US5] Телефонная сторона: при нажатии «Поделиться» открывать BottomSheet с выбором способа: «По QR-коду» и «По JSON-файлу»
- [ ] T033 [US5] Телефонная сторона: при выборе «По QR-коду» открывать `QRScannerScreen.kt` (существующий экран) для сканирования QR-кода с TV
- [ ] T034 [US5] Телефонная сторона: после успешного сканирования QR извлечь IP, порт, токен; проверить достижимость TV (ping или TCP-соединение); если недостижим — показать ошибку «TV недоступен в этой сети»
- [ ] T035 [US5] Телефонная сторона: отправить подписку на TV по TCP (JSON с URL подписки и метаданными), показать подтверждение «Подписка отправлена на TV»
- [ ] T036 [US5] Телефонная сторона: при выборе «По JSON-файлу» создавать файл только со ссылкой подписки (URL) и предлагать его сохранить или отправить (через Share Intent)
- [ ] T037 [US5] TV-сторона: после приёма подписки показать уведомление «Подписка с телефона получена» и обновить список подписок
- [ ] T038 [US5] Написать unit-тест `TvSubscriptionShareTest.kt`: генерация QR-кода, валидация токена, таймаут сессии, обработка разных IP-адресов, генерация JSON со ссылкой подписки
- [ ] T039 [US5] End-to-end тест: на TV-эмуляторе и телефоне в одной сети (192.168.1.x): TV показывает QR → телефон сканирует → подписка появляется на TV (SC-007)
- [ ] T040 [US5] End-to-end тест: телефон создаёт JSON с ссылкой подписки → пользователь передаёт файл на TV → подписка появляется на TV
- [ ] T041 [US5] Edge case: телефон и TV в разных подсетях (192.168.1.x vs 192.168.2.x) — показать ошибку «TV недоступен» (SC-008)
- [ ] T042 [US5] Edge case: QR-код с истёкшим токеном (> 15 минут) — показать ошибку «Срок действия кода истёк»
- [ ] T043 [US5] Edge case: TV с несколькими IP-адресами (Wi-Fi + Ethernet) — QR содержит адрес, через который телефон может достучаться (выбрать первый активный)

**Checkpoint**: US5 работает на TV-эмуляторе + телефоне в одной сети; ошибки для разных сетей и истёкшего токена показываются корректно.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: без зависимостей.
- **Foundational (Phase 2)**: зависит от Setup; блокирует US1–US4.
- **US1 (Phase 3, P1)**: после Phase 2; даёт MVP.
- **US2 (Phase 4, P1)**: после US1 — проверяет, что правки US1 не задели телефон.
- **US3 (Phase 5, P2)**: после Phase 2, независимо от US1/US2 (но проверяется вместе с ними).
- **US4 (Phase 6, P3)**: после Phase 2; T021 можно делать параллельно с US1.
- **US5 (Phase 8, P2)**: после Phase 2; T027–T030 (TV-сторона) и T031–T036 (телефонная сторона) могут идти параллельно.
- **Polish (Phase 7)**: после всех выбранных историй, включая US5.

### Within Each User Story

1. Тесты (T004) — до реализации `TvMode`.
2. `TvMode` и DataStore (T005, T006) — до экранов.
3. `TvFocus` (T007) — до T010–T013.
4. Реализация → проверка на устройстве → следующий приоритет.
5. Для US5: research (T027) → TV-сторона (T028–T030, T037) и телефонная сторона (T031–T036) параллельно → интеграция (T037) → тесты (T038–T043).

### Parallel Opportunities

- T002 и T003 — разные артефакты.
- T004/T006/T007 — разные файлы (тест, DataStore, TvFocus).
- T010, T012 — разные экраны.
- T021 — ассет, не конфликтует с кодом.
- T028–T030, T037 (TV-сторона) и T031–T036 (телефонная сторона) — разные устройства и файлы.

## Implementation Strategy

**MVP**: Phase 1 → Phase 2 → Phase 3 (US1). После US1 приложение уже пригодно на TV.
**Далее**: US2 (доказательство отсутствия регрессии на телефоне) → US3 (боксы без Leanback) → US4 (упаковка релиза) → US5 (QR-передача подписки) → Polish.

## Notes

- Инвариант «телефон не меняется» (принцип II конституции) проверяется на каждом шаге, а не только в US2.
- Новые зависимости не добавляются; androidx.tv не используется.
- `tasks.md` не дублирует контракты: сигнатуры и раскладка фокуса — в [contracts/tv-mode-api.md](./contracts/tv-mode-api.md), поля — в [data-model.md](./data-model.md).
- QR-передача подписки использует CameraX (уже в зависимостях) для сканирования на телефоне и TCP-сервер на TV для приёма.