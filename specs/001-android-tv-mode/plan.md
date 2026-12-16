# Implementation Plan: Режим Android TV

**Branch**: `feat/tv-mode` | **Date**: 2026-12-12 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-android-tv-mode/spec.md`

## Summary

Добавляем в существующее приложение встроенный режим Android TV: тот же APK, тот же интерфейс, но при включённом режиме — D-pad-навигация с видимым фокусом, крупные размеры, overscan-отступы, одиночные нажатия вместо двойных, скрытые ассистент/QR/своя картинка фона и QS-плитка. Режим включается автоматически по признакам устройства (Leanback / uiMode=television) или вручную в настройках (авто / включён / выключен), значение сохраняется. Манифест получает TV-признаки и баннер, релиз собирается только под arm64-v8a. На телефоне при значении «авто» поведение и внешний вид остаются прежними: все TV-модификаторы включаются только через `LocalTvMode`.

Дополнительно: в TV-режиме TV-приставка отображает QR-код для приёма подписки с телефона. В шапке списка серверов телефона (рядом с меню «Обновить, открепить, Поместить вверх») появляется кнопка «Поделиться». При нажатии пользователь выбирает способ: QR-код (сканирование с TV + отправка по Wi-Fi) или JSON-файл (только ссылка подписки).

## Technical Context

**Language/Version**: Kotlin 2.x (Jetpack Compose, Material 3), Gradle 8 / AGP по проекту

**Primary Dependencies**: Compose BOM 2024.09.00, material3, material-icons-extended, navigation-compose, DataStore Preferences, CameraX + ML Kit (существующие), libv2ray.aar, hevtunnel.aar, awg.aar; новых зависимостей нет

**Storage**: DataStore Preferences (`C:/X-BAR/app/src/main/java/com/xrayclient/app/data/DataStoreManager.kt`), новый ключ `tv_mode`; сами подписки и настройки не меняются

**Testing**: JUnit (unit, `app/src/test/java/com/xrayclient/app/**`, 138 тестов), существующие instrumented smoke-тесты; новые unit-тесты на разбор/эффективный режим, проверка на устройстве и TV-эмуляторе

**Target Platform**: Android, minSdk 24, compile/targetSdk 35; релиз — arm64-v8a (Android TV 9+ и «телефонные» боксы с пультом); debug сохраняет x86_64 для инструментальных тестов

**Project Type**: mobile-app (single-module Android)

**Performance Goals**: переключение режима без перезапуска (рекомпозиция), первый кадр TV-экрана не дольше текущего; фокус перемещается без задержек; передача подписки по QR-коду завершается менее чем за 30 секунд

**Constraints**: телефон не меняется (критично); без новых разрешений и `required=true`-фич; без androidx.tv и новых библиотек; активный туннель не рвётся при переключении; передача подписки по QR-коду требует камеру на телефоне (CameraX уже есть) и TCP-сервер на TV

**Scale/Scope**: 4 экрана (список серверов, подключение, добавление подписки, настройки), 2 новых файла UI-хелперов, 1 новый файл для QR-передачи и JSON-экспорта, правки MainActivity/манифеста/build.gradle.kts/res

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Конституция `.specify/memory/constitution.md` (v2.0.0 от 2026-12-12 переписана под Android-клиент):

| Принцип | Применимость | Проверка |
|---|---|---|
| I. Пользовательский выбор неприкосновенен | применим | режим TV хранится отдельным ключом и не перезаписывается подпиской; скрытые разделы не теряют настройки (FR-009) |
| II. Один APK — все устройства | применим (центральный) | без flavor, без новых разрешений; телефон при `auto` не меняется (FR-011, SC-003) |
| III. Движки и криптография — готовые компоненты | применим | новых движков и зависимостей нет; awg/hevtunnel/xray остаются как есть |
| IV. Туннель без «тихих» изменений и без утечек | применим | переключение режима не трогает VPN-сервис (FR-013), новых логов с секретами нет |
| V. Проверено на живом устройстве | применим | `testDebugUnitTest`, `assembleDebug`, три чека CI, скриншоты телефона до/после, прогон на TV-эмуляторе/приставке (`adb shell input keyevent`), `aapt dump badging` для release |

**Gate**: PASS при условии, что телефонные скриншоты до/после совпадают (SC-003), проверка на живом устройстве приложена к PR, и передача подписки по QR-коду работает на TV-эмуляторе + телефоне в одной сети (SC-007).

## Project Structure

### Documentation (this feature)

```text
specs/001-android-tv-mode/
├── plan.md              # этот файл
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   └── tv-mode-api.md   # контракт API режима для обоих исполнителей
└── tasks.md             # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
app/src/main/
├── AndroidManifest.xml                         # TV-фичи, LEANBACK_LAUNCHER, banner
├── java/com/xrayclient/app/
│   ├── MainActivity.kt                         # LocalTvMode, TV-масштаб, скрытие QS/refresh
│   ├── data/DataStoreManager.kt                # ключ tv_mode + load/save
│   ├── ui/tv/TvMode.kt                         # NEW: детект, настройка, LocalTvMode
│   ├── ui/tv/TvFocus.kt                        # NEW: tvFocus/tvFocusGroup/overscan
│   └── ui/screens/
│       ├── ServerListScreen.kt                 # фокус, одиночное нажатие, меню ⋮
│       ├── ConnectionScreen.kt                 # фокус, начальный фокус
│       ├── AddSubscriptionScreen.kt            # скрыть QR, фокус полей
│       └── SettingsScreen.kt                   # секция «Режим ТВ», скрытие разделов
│   └── tv/TvSubscriptionShare.kt               # NEW: QR-передача подписки (TV-сервер + телефонный клиент)
├── res/drawable-nodpi/tv_banner.png            # NEW: баннер 320×180
app/build.gradle.kts                            # release: только arm64-v8a
app/src/test/java/com/xrayclient/app/ui/tv/     # NEW: тесты TvMode
app/src/test/java/com/xrayclient/app/tv/        # NEW: тесты TvSubscriptionShare
```

**Structure Decision**: single-module Android; новых модулей и flavor нет — режим живёт в общем APK и включается рантайм-флагом. QR-передача подписки реализована в отдельном файле `TvSubscriptionShare.kt` с двумя сущностями: `TvSubscriptionServer` (TV-сторона) и `TvSubscriptionClient` (телефонная сторона).

## Phase 0: Research

Результат: [research.md](./research.md). Все NEEDS CLARIFICATION сняты решениями: рантайм-режим вместо flavor, детект по Leanback/uiMode, Compose-фокус без androidx.tv, переиспользование LocalDensity для масштаба, скрытие вместо удаления, arm64-only в release.

## Phase 1: Design

- [data-model.md](./data-model.md) — сущность режима, ключ хранения, переходы; сессия передачи подписки.
- [contracts/tv-mode-api.md](./contracts/tv-mode-api.md) — сигнатуры `TvMode`, `LocalTvMode`, модификаторов фокуса, DataStore-методов; UI-контракт экранов; протокол QR-передачи подписки.
- [quickstart.md](./quickstart.md) — сборка, проверка телефона, TV-эмулятор, проверки для PR.

## Constitution Check (post-design)

Изменения дизайна не добавляют разрешений, не трогают VPN-сервис и логику подписок; настройка хранится в DataStore; проверка на живом приложении включена в quickstart; QR-передача подписки использует CameraX (уже в зависимостях) и TCP-сервер на TV. Gate остаётся PASS.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| Добавление TCP-сервера на TV для приёма подписки | QR-передача требует канала связи между телефоном и TV | Ручной ввод URL на TV неудобен (экранная клавиатура); передача через облако требует аккаунта и сервера |
