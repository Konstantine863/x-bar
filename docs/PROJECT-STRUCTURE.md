# X-BAR — структура проекта

Карта репозитория: что где лежит, за что отвечает, как связано. Снято с текущего дерева
(C:\X-BAR), не из документации — фактам в коде верить больше.

## 1. Что это

Android VPN-клиент вокруг Xray-core: подписки панелей (Marzban / Remnawave-style) → провайдеры
и серверы → Xray-конфиг → `VpnService` + SOCKS-inbound. Kotlin + Jetpack Compose (Material 3),
без аккаунтов, телеметрии и аналитики.

## 2. Стек и параметры сборки

| Параметр | Значение |
|---|---|
| `rootProject.name` | `XRAY-client` |
| Модули | один: `:app` |
| Kotlin | 2.2.10 (jvmTarget 17) |
| compileSdk / targetSdk / minSdk | 35 / 35 / 24 (Android 8.0+) |
| versionCode / versionName | 8 / `1.0.7` |
| UI | Compose BOM `2024.09.00`, material3, navigation-compose 2.7.6 |
| Хранение настроек | `androidx.datastore` (preferences) |
| Сериализация | kotlinx-serialization-json 1.8.1 |
| Камера / QR | CameraX 1.3.1 + ML Kit barcode-scanning 17.2.0 |
| ABI | `arm64-v8a`, `x86_64` (`abiFilters`) |
| JDK в CI | 17 (temurin) |
| Ядро | `app/libs/libv2ray.aar` (60 МБ), `app/libs/hevtunnel-1.0.1.aar` (519 КБ) |
| Нативные .so | `app/src/main/jniLibs/arm64-v8a/` — llama/ggml (≈180 МБ суммарно) |

## 3. Дерево верхнего уровня

```text
C:\X-BAR
├─ app/                    единственный Gradle-модуль
│  ├─ build.gradle.kts     параметры сборки, зависимости, ABI, jniLibs
│  ├─ libs/                libv2ray.aar, hevtunnel-1.0.1.aar (+ распакованные classes.jar)
│  └─ src/
│     ├─ main/             kotlin-код, res/, AndroidManifest.xml, jniLibs/
│     ├─ test/             12 JVM-юнит-тестов
│     └─ androidTest/      2 инструментальных теста (SmokeTest, ExtendedUiTest)
├─ gradle/                 gradle-wrapper.jar + properties
├─ ci/                     upgrade.sh — сценарий обновления для CI-джобы #3
├─ tools/                  80 python/powershell скриптов (см. §8)
├─ design/                 HTML-рендеры экранов (main/qs/json/announce…) + make_ico.py
├─ docs/screenshots/       скриншоты
├─ dist/                   X-BAR-1.0.5.apk (+ .idsig)
├─ .github/workflows/ci.yml
├─ .dsh/skills/            9 навыков speckit (проектная копия)
├─ .specify/               spec-kit 1.4.5: скрипты, шаблоны, память, интеграции
├─ build-androidtest.log, BAR-COM-1.0.0.apk, 1.jpg/2.jpg, sinonim-bw.jpg
├─ _backup/  _icons/  _llama/  ← воркспейс-скретч
├─ _*.py  _*.xml  _*.txt  _*.pb  _*.json   ← 41 дамп/проба/лог в корне
└─ README.md  INSTALL.md  LICENSE  NOTICE  .gitignore  .gh_token
```

## 4. Пакеты кода (`app/src/main/java/com/xrayclient/app/`, 41 файл)

### Точка входа
- `XrayApplication.kt` — `Application`, инициализация.
- `MainActivity.kt` — `ComponentActivity`, хост Compose-навигации.

### `core/` — движок, сеть, локальный ИИ (9 файлов)
| Файл | Роль |
|---|---|
| `XrayCore.kt` | `object XrayCore` + `data class XraySettings`: `buildConfig(server, socksPort)` / `buildGroupConfig(group, nodes, socksPort)` — сборка JSON-конфига Xray |
| `XrayEngine.kt` | `class XrayEngine(socksPort)`: запуск/останов ядра через libv2ray |
| `RuntimeStatus.kt` | `object RuntimeStatus` + `enum ConnState`: единое состояние соединения для UI |
| `FastPing.kt` / `GroupPinger.kt` | замер пинга: TCP/ICMP/через прокси, по группе |
| `GeoAssets.kt` | распаковка geoip/geosite из assets |
| `RulesAssistant.kt` | `object RulesAssistant` + `data class AssistantFinding` + `enum Severity`: проверка пользовательских правил маршрутизации |
| `OfflineAgent.kt` | `object OfflineAgent` + `data class AiModel`: офлайн-ассистент |
| `LlamaRunner.kt` | мост к нативным llama/ggml из `jniLibs` |

### `data/` — подписки и настройки (2)
- `SubscriptionManager.kt` — `class SubscriptionManager(context)` + `data class SubscriptionMetadata`: загрузка подписки, парсинг ссылок (`vless/vmess/trojan/ss`) и панельного JSON, метаданные провайдера.
- `DataStoreManager.kt` — `class DataStoreManager(...)`: типизированный доступ к DataStore (все настройки UI/туннеля/пинга).

### `model/` — доменные типы (3)
- `Provider.kt` — `data class Provider` + `object Features` (флаги из подписки: цвет, hide-settings, запрет дублей…).
- `Server.kt` — `data class Server`, `data class TrafficStats`, `enum Protocol`.
- `Managed.kt` — `object Managed`: счётчики/данные управляемого соединения.

### `service/` — Android-сервисы (4)
- `ProxyService.kt` — `class ProxyService : VpnService()`: туннель, foreground-уведомление, per-app прокси.
- `XrayServiceManager.kt` — `object`: жизненный цикл ядра/сервиса из UI.
- `TunnelTileService.kt` — `class TunnelTileService : TileService()`: плитка быстрых настроек.
- `HevTunnel.kt` — `object HevTunnel`: обёртка над hevtunnel AAR.

### `ui/` — Compose (15)
- `screens/`: `ServerListScreen`, `ConnectionScreen`, `SettingsScreen`, `TunnelScreens`, `AddSubscriptionScreen`, `PingScreen`, `LogsScreen`, `AssistantScreen`, `BackgroundScreen`, `DevScreen`, `QRScannerScreen`.
- `theme/`: `Theme.kt`, `ThemeManager.kt` (`object`), `Themes.kt` (`data class XrayTheme` — 14 пресетов).
- `components/`: `StarfieldBackground.kt`.

### `update/` — `UpdateManager.kt` (`object`): проверка релизов GitHub, скачивание, установка APK (`REQUEST_INSTALL_PACKAGES`).

### `util/` — `AppLog.kt`, `BackupManager.kt` (экспорт/импорт настроек), `NetUtils.kt` (`object NetPing`), `PermissionHandler.kt` (`class PermissionState`).

### `receiver/` — `BootReceiver.kt`: автоподключение после загрузки.

## 5. Поток данных

```text
URL подписки ──SubscriptionManager──▶ SubscriptionMetadata ──▶ Provider ──▶ Server[]
                                                    │
DataStoreManager (настройки) ───────────────────────┼──▶ XrayCore.buildConfig(server, socksPort)
                                                    │    / buildGroupConfig(group, nodes, socksPort) ──▶ JSON
                                                    ▼
                                            RuntimeStatus ──▶ Compose UI
                                                    │
                                    XrayServiceManager ──▶ ProxyService : VpnService ──▶ XrayEngine ──▶ libv2ray
```

Сеть наружу: только за подпиской, релизами GitHub и пингом. БД нет — состояние в DataStore,
логи в `AppLog`.

## 6. Ресурсы

`app/src/main/res/`: `drawable/`, `drawable-nodpi/`, `mipmap-anydpi-v26` + `mipmap-{h,m,xh,xxh,xxxh}dpi`,
`values/{colors,strings,themes}.xml`, `xml/` (fileprovider paths и пр.).

## 7. Тесты и CI

- `app/src/test/` (12): подписки (ссылки, JSON, метаданные, fallback-заголовки), DataStore-дефолты,
  `XrayCore` конфиг, `ProxyService` чистые функции, `UpdateManager` (×2), `AppLog`, `BackupManager`, `NetUtils`.
- `app/src/androidTest/` (2): `SmokeTest`, `ExtendedUiTest` (UIAutomator + Compose test — источник flaky-коммитов).
- `.github/workflows/ci.yml`, три джобы:
  1. `build` — `./gradlew testDebugUnitTest assembleDebug`, артефакт APK.
  2. `instrumented` — эмулятор API 33 x86_64 Pixel 5, `connectedDebugAndroidTest`.
  3. `upgrade` — предыдущий релиз → текущая сборка, переподпись одноразовым CI-ключом, `ci/upgrade.sh`.
- Чек-аут в CI особый: `git init --object-format=sha256` (репозиторий на SHA-256).

## 8. Скретч и мусор

- `tools/` (80 файлов) — разовые python-скрипты: патчи `SettingsScreen.kt` по тексту, рендеры
  `design/*.html` в PNG, проверки строк/dex/prefs, генерация иконок и плиток. Не часть сборки.
- Корень: 41 файл `_*.py|xml|txt|pb|json` — дампы UI-иерархий, истории, пробы; `_backup/`, `_icons/`, `_llama/`.
- `build/`, `.gradle/`, `.idea/`, `.kotlin/` — генерируемое; артефакты релизов в `dist/` и корне
  (`BAR-COM-1.0.0.apk`) отстают от `versionName = 1.0.7`.

## 9. Где что менять

| Задача | Файлы |
|---|---|
| Новый экран | `ui/screens/*.kt` + навигация в `MainActivity.kt` |
| Новая настройка | `data/DataStoreManager.kt` + `ui/screens/SettingsScreen.kt` + `core/XrayCore.kt` (если влияет на конфиг) |
| Формат подписки | `data/SubscriptionManager.kt` + `model/*.kt` |
| Пинг | `core/FastPing.kt`, `core/GroupPinger.kt` |
| Конфиг Xray | `core/XrayCore.kt` |
| Туннель | `service/ProxyService.kt`, `core/XrayEngine.kt` |
| Обновления | `update/UpdateManager.kt` |

---

# X-BAR — Project Structure (English)

Repository map: what lives where, what it is responsible for, how it connects. Taken from the current tree
(C:\X-BAR), not from documentation — trust the facts in the code more.

## 1. What it is

Android VPN client around Xray-core: panel subscriptions (Marzban / Remnawave-style) → providers
and servers → Xray config → `VpnService` + SOCKS inbound. Kotlin + Jetpack Compose (Material 3),
no accounts, telemetry or analytics.

## 2. Stack and build parameters

| Parameter | Value |
|---|---|
| `rootProject.name` | `XRAY-client` |
| Modules | one: `:app` |
| Kotlin | 2.2.10 (jvmTarget 17) |
| compileSdk / targetSdk / minSdk | 35 / 35 / 24 (Android 8.0+) |
| versionCode / versionName | 8 / `1.0.7` |
| UI | Compose BOM `2024.09.00`, material3, navigation-compose 2.7.6 |
| Settings storage | `androidx.datastore` (preferences) |
| Serialization | kotlinx-serialization-json 1.8.1 |
| Camera / QR | CameraX 1.3.1 + ML Kit barcode-scanning 17.2.0 |
| ABI | `arm64-v8a`, `x86_64` (`abiFilters`) |
| JDK in CI | 17 (temurin) |
| Core | `app/libs/libv2ray.aar` (60 MB), `app/libs/hevtunnel-1.0.1.aar` (519 KB) |
| Native .so | `app/src/main/jniLibs/arm64-v8a/` — llama/ggml (≈180 MB in total) |

## 3. Top-level tree

```text
C:\X-BAR
├─ app/                    единственный Gradle-модуль
│  ├─ build.gradle.kts     параметры сборки, зависимости, ABI, jniLibs
│  ├─ libs/                libv2ray.aar, hevtunnel-1.0.1.aar (+ распакованные classes.jar)
│  └─ src/
│     ├─ main/             kotlin-код, res/, AndroidManifest.xml, jniLibs/
│     ├─ test/             12 JVM-юнит-тестов
│     └─ androidTest/      2 инструментальных теста (SmokeTest, ExtendedUiTest)
├─ gradle/                 gradle-wrapper.jar + properties
├─ ci/                     upgrade.sh — сценарий обновления для CI-джобы #3
├─ tools/                  80 python/powershell скриптов (см. §8)
├─ design/                 HTML-рендеры экранов (main/qs/json/announce…) + make_ico.py
├─ docs/screenshots/       скриншоты
├─ dist/                   X-BAR-1.0.5.apk (+ .idsig)
├─ .github/workflows/ci.yml
├─ .dsh/skills/            9 навыков speckit (проектная копия)
├─ .specify/               spec-kit 1.4.5: скрипты, шаблоны, память, интеграции
├─ build-androidtest.log, BAR-COM-1.0.0.apk, 1.jpg/2.jpg, sinonim-bw.jpg
├─ _backup/  _icons/  _llama/  ← воркспейс-скретч
├─ _*.py  _*.xml  _*.txt  _*.pb  _*.json   ← 41 дамп/проба/лог в корне
└─ README.md  INSTALL.md  LICENSE  NOTICE  .gitignore  .gh_token
```

## 4. Code packages (`app/src/main/java/com/xrayclient/app/`, 41 files)

### Entry point
- `XrayApplication.kt` — `Application`, initialization.
- `MainActivity.kt` — `ComponentActivity`, Compose navigation host.

### `core/` — engine, network, local AI (9 files)
| File | Role |
|---|---|
| `XrayCore.kt` | `object XrayCore` + `data class XraySettings`: `buildConfig(server, socksPort)` / `buildGroupConfig(group, nodes, socksPort)` — assembles the Xray JSON config |
| `XrayEngine.kt` | `class XrayEngine(socksPort)`: starting/stopping the core through libv2ray |
| `RuntimeStatus.kt` | `object RuntimeStatus` + `enum ConnState`: the single connection state for the UI |
| `FastPing.kt` / `GroupPinger.kt` | ping measurement: TCP/ICMP/through a proxy, per group |
| `GeoAssets.kt` | unpacking geoip/geosite from assets |
| `RulesAssistant.kt` | `object RulesAssistant` + `data class AssistantFinding` + `enum Severity`: validation of user routing rules |
| `OfflineAgent.kt` | `object OfflineAgent` + `data class AiModel`: offline assistant |
| `LlamaRunner.kt` | bridge to the native llama/ggml from `jniLibs` |

### `data/` — subscriptions and settings (2)
- `SubscriptionManager.kt` — `class SubscriptionManager(context)` + `data class SubscriptionMetadata`: subscription download, link parsing (`vless/vmess/trojan/ss`) and panel JSON, provider metadata.
- `DataStoreManager.kt` — `class DataStoreManager(...)`: typed access to DataStore (all UI/tunnel/ping settings).

### `model/` — domain types (3)
- `Provider.kt` — `data class Provider` + `object Features` (flags from the subscription: colour, hide-settings, duplicate ban…).
- `Server.kt` — `data class Server`, `data class TrafficStats`, `enum Protocol`.
- `Managed.kt` — `object Managed`: counters/data of the managed connection.

### `service/` — Android services (4)
- `ProxyService.kt` — `class ProxyService : VpnService()`: tunnel, foreground notification, per-app proxy.
- `XrayServiceManager.kt` — `object`: lifecycle of the core/service from the UI.
- `TunnelTileService.kt` — `class TunnelTileService : TileService()`: Quick Settings tile.
- `HevTunnel.kt` — `object HevTunnel`: wrapper over the hevtunnel AAR.

### `ui/` — Compose (15)
- `screens/`: `ServerListScreen`, `ConnectionScreen`, `SettingsScreen`, `TunnelScreens`, `AddSubscriptionScreen`, `PingScreen`, `LogsScreen`, `AssistantScreen`, `BackgroundScreen`, `DevScreen`, `QRScannerScreen`.
- `theme/`: `Theme.kt`, `ThemeManager.kt` (`object`), `Themes.kt` (`data class XrayTheme` — 14 presets).
- `components/`: `StarfieldBackground.kt`.

### `update/` — `UpdateManager.kt` (`object`): checking GitHub releases, downloading, installing the APK (`REQUEST_INSTALL_PACKAGES`).

### `util/` — `AppLog.kt`, `BackupManager.kt` (settings export/import), `NetUtils.kt` (`object NetPing`), `PermissionHandler.kt` (`class PermissionState`).

### `receiver/` — `BootReceiver.kt`: auto-connect after boot.

## 5. Data flow

```text
URL подписки ──SubscriptionManager──▶ SubscriptionMetadata ──▶ Provider ──▶ Server[]
                                                    │
DataStoreManager (настройки) ───────────────────────┼──▶ XrayCore.buildConfig(server, socksPort)
                                                    │    / buildGroupConfig(group, nodes, socksPort) ──▶ JSON
                                                    ▼
                                            RuntimeStatus ──▶ Compose UI
                                                    │
                                    XrayServiceManager ──▶ ProxyService : VpnService ──▶ XrayEngine ──▶ libv2ray
```

Outbound network: only for the subscription, GitHub releases and ping. There is no DB — state lives in DataStore,
logs in `AppLog`.

## 6. Resources

`app/src/main/res/`: `drawable/`, `drawable-nodpi/`, `mipmap-anydpi-v26` + `mipmap-{h,m,xh,xxh,xxxh}dpi`,
`values/{colors,strings,themes}.xml`, `xml/` (fileprovider paths and so on).

## 7. Tests and CI

- `app/src/test/` (12): subscriptions (links, JSON, metadata, fallback headers), DataStore defaults,
  `XrayCore` config, `ProxyService` pure functions, `UpdateManager` (×2), `AppLog`, `BackupManager`, `NetUtils`.
- `app/src/androidTest/` (2): `SmokeTest`, `ExtendedUiTest` (UIAutomator + Compose test — the source of flaky commits).
- `.github/workflows/ci.yml`, three jobs:
  1. `build` — `./gradlew testDebugUnitTest assembleDebug`, APK artifact.
  2. `instrumented` — API 33 x86_64 Pixel 5 emulator, `connectedDebugAndroidTest`.
  3. `upgrade` — previous release → current build, re-signing with a one-off CI key, `ci/upgrade.sh`.
- Checkout in CI is special: `git init --object-format=sha256` (a SHA-256 repository).

## 8. Scratch and junk

- `tools/` (80 files) — one-off python scripts: patching `SettingsScreen.kt` by text, rendering
  `design/*.html` to PNG, string/dex/prefs checks, icon and tile generation. Not part of the build.
- Root: 41 files `_*.py|xml|txt|pb|json` — UI hierarchy dumps, histories, probes; `_backup/`, `_icons/`, `_llama/`.
- `build/`, `.gradle/`, `.idea/`, `.kotlin/` — generated; release artifacts in `dist/` and the root
  (`BAR-COM-1.0.0.apk`) lag behind `versionName = 1.0.7`.

## 9. What to change where

| Task | Files |
|---|---|
| New screen | `ui/screens/*.kt` + navigation in `MainActivity.kt` |
| New setting | `data/DataStoreManager.kt` + `ui/screens/SettingsScreen.kt` + `core/XrayCore.kt` (if it affects the config) |
| Subscription format | `data/SubscriptionManager.kt` + `model/*.kt` |
| Ping | `core/FastPing.kt`, `core/GroupPinger.kt` |
| Xray config | `core/XrayCore.kt` |
| Tunnel | `service/ProxyService.kt`, `core/XrayEngine.kt` |
| Updates | `update/UpdateManager.kt` |

