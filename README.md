# X-BAR

[GitHub](https://github.com/Konstantine863/x-bar) · [Releases](https://github.com/Konstantine863/x-bar/releases)

An Android VPN client built around [Xray-core](https://github.com/XTLS/Xray-core): proxy outbounds for **VLESS**, **VMess**, **Trojan**, **Shadowsocks**, **SOCKS** and **Hysteria2**, driven by panel subscriptions instead of hand-written configs. It also runs an **offline local assistant** (llama.cpp) and has a dedicated **Android TV mode**.

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4)
![Version](https://img.shields.io/github/v/release/Konstantine863/x-bar?label=version&color=A78BFA)
[![CI](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml)
![License](https://img.shields.io/badge/license-GPL--3.0-blue)

X-BAR connects to a provider panel (Marzban / Remnawave-style subscription URLs), shows the node groups the panel exposes, and runs the selected outbound through Xray-core with `VpnService` + a SOCKS inbound. Traffic limits, provider ordering, group pinning and the JSON view of the generated config all live in one dark UI. No account database, no telemetry, no analytics SDKs.

## Screenshots

| Screen | Description |
|---|---|
| <img src="docs/screenshots/main.png" width="300" alt="Main screen"> | **Main screen** — connection, provider groups, ping |
| <img src="docs/screenshots/settings.png" width="300" alt="Settings"> | **Settings** — interface, tunnel, updates |
| <img src="docs/screenshots/tv-main.png" width="300" alt="TV mode main screen"> | **TV mode** — two-column main screen for remote control |
| <img src="docs/screenshots/tv-qr.png" width="300" alt="Subscription transfer to TV"> | **Subscription transfer to TV** — IP, port, token and QR |
| <img src="docs/screenshots/tv-settings.png" width="300" alt="TV mode settings"> | **TV mode settings** — reduced set of applicable options |

## Features

**Tunnelling**
- VLESS, VMess, Trojan, Shadowsocks (`ss://`), SOCKS and Hysteria2 (`hysteria2://` / `hy2://`) outbounds — parsed from subscription links and from panel-generated JSON.
- Routing policies from the panel config: `Proxy` / `Direct` / `Block` rules, geosite/geoip tags, custom User-Agent, excluded routes, packet analysis.
- Balancers and per-group load distribution exactly as the panel defines them; the app does not rewrite your routing.
- `VpnService` foreground service, boot reconnect, per-app proxy list, LAN access toggle, SOCKS/HTTP inbounds for other apps, AmneziaWG and tunnel fallback (HEV).
- Watchdog: reconnect after 30 s without traffic (optional).

**Subscriptions & providers**
- Multiple providers, each with its own subscription URL, traffic bar and expiry date; drag to reorder, pin the active one, refresh on demand.
- Auto-update timing (from the subscription / 15 min / hourly / every 4 h), backup subscription URLs.
- Group tree with one-tap node switching, per-group latency, node-level selection, green/red state indicator on the server row.
- JSON button per node: view, copy or share the generated Xray config.
- Import by URL, QR code, file or clipboard paste; hidden subscriptions (`hide-settings=1`) keep nodes but hide panel tuning.

**Interface**
- Light and dark themes, **24 colour palettes** (violet/purple, ocean, forest, sunset, midnight, cyber, desert, arctic, rose, ember, lavender, terracotta, emerald, sakura, graphite, copper, sea wave, mandarin, steel, cobalt, khaki, aurora, cherry, fog).
- Font size, text colour on the main screen and separately in the menu, animated starfield background.
- App background: theme gradient, accent colours or a custom image (dimming, blur on Android 12+).
- Dark splash window — no light flash on start.
- Option to hide the connect button (connect by tapping the connection row).
- Quick Settings tile for on/off.

**Android TV**
- TV mode setting in the app: **Auto / Always / Never**; TV devices are auto-detected.
- Separate two-column main screen adapted to the resolution, full remote-control navigation (OK — connect/disconnect, arrows/columns, Menu/⋮ — provider menu, Back — back), focus handling.
- Inapplicable settings are hidden in TV mode; subscription-update notice appears as a floating toast; a dedicated "Update available" modal (Later / Install / Download, progress, auto-focus).
- Subscription transfer from phone to TV over QR or JSON (TCP, same Wi-Fi) — see below.
- Android TV banner and icon, Leanback launcher entry.

**Subscription sharing & deep links**
- Deep link: `xbar://import?url=<subscription-url>` (also `xbar://import/<subscription-url>`) where the URL is raw http(s) or percent-encoded.
- On the phone: provider menu → **Share** → by QR or as a JSON file (via the system share sheet).
- On the TV: "Subscription transfer to TV" screen shows IP, port, token and a QR on a white backing; the phone scans it and sends the subscription over TCP.

**Local assistant**
- Fully offline on-device agent on llama.cpp: **Qwen2.5 0.5B, 1.5B, 3B and 7B plus their Coder variants — 8 models total**, downloaded in-app (GGUF from Hugging Face).
- "Downloaded models" tab; model download with progress.
- Background inference through a foreground service: notification "Assistant is thinking…" while running and a notification with the finished answer (tap opens the assistant).
- Analyses the last error, all errors or all logs; on very large input it truncates with an explicit marker and shows the fresh fragment.
- Rules assistant plus model Q&A; thread count capped at half the CPU cores.
- In developer mode you can view the raw llama.cpp output.
- Requires a 64-bit arm64-v8a device.

**Updates**
- Check on **every cold start** when auto-update is enabled (manual check in settings always available); with auto-update off there are no checks, notifications or TV modal.
- Download progress, preloading option, install through the system installer, old APK cleanup.
- TV modal "Update available": Later / Install / Download.

**Notifications**
- Configurable notification line: connection name, speed, transferred data, duration, exit IP.
- Action buttons: Disconnect / Reconnect / Ping.

**Backup, logs & diagnostics**
- Export/import of settings and subscriptions as JSON.
- Logs: verbose mode, live view, "Share log" (on TV sent as text via ACTION_SEND), "Clear log".
- Settings reset (subscriptions kept) and full reset; hidden "For developers" screen.
- About: app and Xray-core versions, HWID, device model, Android version, "Licenses" (scrollable dialog, works on TV too).

**Privacy**
- No account database, no telemetry, no analytics SDKs; all data stays on the device.

## Requirements

| | |
|---|---|
| Android | 8.0 (API 24) or newer |
| ABI | Debug: `arm64-v8a`, `x86_64`, `armeabi-v7a`. Release: `arm64-v8a`, `armeabi-v7a` (x86_64 excluded — emulator only) |
| ABI caveat | On armeabi-v7a the VPN, Xray, tunnels and QR scanning work, but **AmneziaWG** (libawg ships arm64-v8a/x86_64 only) and the **local assistant** (jniLibs ship arm64-v8a only) are available on 64-bit ABIs only |
| JDK | 17 (`compileOptions` targets Java 17; CI builds on JDK 17) |
| SDK | Android SDK Platform 35, Build-Tools 35 |
| Gradle | 9.6.0 via the bundled wrapper |

## Install & quick start

1. Download the latest `X-BAR-<version>.apk` from [Releases](https://github.com/Konstantine863/x-bar/releases).
2. Install it (allow "install unknown apps" for your browser/file manager if prompted).
3. Open X-BAR, add a subscription URL (paste, QR scan or file), wait for the provider list to load.
4. Pick a group/node and press **Connect**; grant the VPN permission when asked.

**Android TV (step by step)**
1. Install the APK on the TV (side-loaded or via "Unknown sources").
2. On the phone, open the provider menu → **Share** and choose QR or JSON.
3. On the TV open "Subscription transfer to TV" — it shows IP, port, token and a QR.
4. Scan the QR from the phone (both devices on the same Wi-Fi) or pick the JSON file from the share sheet; the subscription arrives on the TV.
5. Connect from the TV main screen with the remote.

Permissions: VPN service (`VpnService`), notifications (Android 13+), camera (QR import only), install-unknown-apps (in-app updates only).

## Subscription links

Deep link format:

```
xbar://import?url=https://panel.example.com/sub/TOKEN
```

The legacy `xbar://import/<subscription-url>` form is also accepted. The subscription URL may be raw or percent-encoded. Trigger it from a browser or via ADB:

```bash
adb shell am start -a android.intent.action.VIEW -d "xbar://import?url=https%3A%2F%2Fpanel.example.com%2Fsub%2FTOKEN"
```

Phone → TV transfer is described in the TV section above (QR or JSON over TCP on the same Wi-Fi).

## Local assistant

- 8 offline Qwen2.5 models (0.5B / 1.5B / 3B / 7B Instruct and Coder, GGUF Q4_K_M) downloaded in-app; larger models need more RAM (7B is not for 4 GB devices).
- Runs on-device via llama.cpp; nothing leaves the phone.
- Inference can run in the background (foreground service) so you can leave the screen.
- Limitations: the assistant is a small local model — treat its advice as a hint, not ground truth; it requires arm64-v8a.

## How it works

```
subscription URL ──► SubscriptionManager ──► providers / groups / nodes
                                    │
                                    ▼
                         XrayCore builds config JSON
                                    │
                                    ▼
                VpnService + tun2socks ──► Xray-core (libv2ray)

phone ──QR/JSON (TCP, Wi-Fi)──► TV mode main screen
device ──llama.cpp (GGUF)──► offline assistant
```

- The panel returns the subscription payload (`Subscription-Userinfo` plus node links or a generated Xray JSON).
- `SubscriptionManager` parses links into `Server`/`Provider` models and keeps the panel order.
- On connect, `XrayCore` assembles the outbound config for the selected node, starts the VPN interface and hands traffic to Xray-core through a local SOCKS inbound.
- `ProxyService` owns the foreground notification, counters and failover; the Quick Settings tile and boot receiver talk to the same service.

## Build & tests

```bash
git clone https://github.com/Konstantine863/x-bar.git
cd x-bar

# Linux / macOS
./gradlew :app:assembleDebug

# Windows
gradlew.bat :app:assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`. For a release build use `:app:assembleRelease` and supply your own signing config (`keystore.properties`). The repository ships the prebuilt native pieces (`app/libs/libv2ray.aar`, `hev_tunnel`, `awg.aar`, `app/src/main/jniLibs/arm64-v8a/*.so`), so no extra setup is needed.

Unit tests: `./gradlew :app:testDebugUnitTest`.

CI ([ci.yml](.github/workflows/ci.yml)) runs three checks on every push to `main` and every PR:
- **Build & unit tests** — JDK 17, `testDebugUnitTest` and `assembleDebug`; the APK is uploaded as an artifact.
- **Upgrade smoke (previous release → current build)** — installs the previous release APK, then the current build over it, and fails on crashes/ANR.
- **Instrumented smoke tests (API 33)** — emulator: app start, About → Update → Check, `versionName == BuildConfig`.

## Project structure

```
app/src/main/java/com/xrayclient/app/
├── core/        XrayCore, XrayEngine, ping, geo assets, offline assistant (LlamaRunner, OfflineAgent)
├── data/        DataStoreManager, SubscriptionManager, settings merge
├── model/       Server, Provider, Managed entities
├── receiver/    BootReceiver
├── service/     ProxyService (VpnService), AssistantInferenceService, TunnelTileService, HEV tunnel
├── tv/          TvSubscriptionShare (phone → TV transfer)
├── ui/          Compose screens, theme (24 palettes), TV focus/mode
├── update/      UpdateManager (GitHub Releases updater)
└── util/        logging, networking, deep links, permissions, backup
```

Screens: `ServerListScreen`, `ConnectionScreen`, `SettingsScreen`, `TunnelScreens`, `AddSubscriptionScreen`, `QRScannerScreen`, `PingScreen`, `LogsScreen`, `AssistantScreen`, `DevScreen`, `BackgroundScreen`, `TvQrDisplayScreen`.

## Releases

Signed APKs are attached to [GitHub Releases](https://github.com/Konstantine863/x-bar/releases); the repository itself does not track binaries. Tags follow `vMAJOR.MINOR.PATCH` and match `versionName` in `app/build.gradle.kts`; release notes live in `docs/releases/v<version>.md`.

Publishing is one command: push the tag. [`release.yml`](.github/workflows/release.yml) verifies that the tag equals `versionName`, builds the signed APK with the key from repository secrets, checks the signature and creates the GitHub Release. The signing key must stay the same as for already installed builds — otherwise the updater refuses to install the new APK over the old one.

## Update check

`UpdateManager` checks this repository's latest release:

- On **every cold start** of the app (once per session) if auto-update is enabled; manual check is always available in settings.
- The release tag is converted to a version code (`major * 10000 + minor * 100 + patch`) and compared with the installed `BuildConfig.VERSION_CODE`.
- If the release is newer: optional preloading downloads the APK to the app cache, a high-priority notification offers **Install** / **Later**; on TV a modal offers Later / Install / Download with progress.
- Installing requires the "install unknown apps" permission, and the downloaded APK must be signed with the same key as the installed build.
- With auto-update disabled there are no checks, notifications or TV modal. Forks with an unconfigured update endpoint send no update traffic.

## FAQ / Troubleshooting

- **VPN permission never appears** — deny other VPN apps first; Android allows only one active VPN.
- **No update notification** — check that auto-update is enabled in settings; the check runs on cold start.
- **Assistant does not start** — it needs a 64-bit arm64-v8a device and enough free RAM for the chosen model; 7B models do not fit 4 GB devices.
- **TV cannot receive the subscription** — both devices must be on the same Wi-Fi; check the IP/port/token on the TV screen and that the phone scanned the QR (or picked the JSON file).
- **AmneziaWG or assistant missing on a 32-bit device** — expected: those native libraries are 64-bit only.
- **Logs** — verbose mode plus live view on the Logs screen; "Share log" exports them (on TV as text).

## Support the project

X-BAR is developed and maintained on a non-commercial basis. If you find the project useful, you can support its development:

- Ethereum (ETH) receiving address: `0xF7740eed62dB7876fcBf7F82EbAD838bB51D91dA`
- BNB Smart Chain (BNB) receiving address: `0xF7740eed62dB7876fcBf7F82EbAD838bB51D91dA`

## Disclaimer

X-BAR is a client — it does not provide servers, subscriptions or access. Use it only with providers and networks you are allowed to use, and follow the laws of your jurisdiction.

## License & third-party notices

X-BAR is released under the **GNU General Public License v3.0** — full text in [LICENSE](LICENSE). Third-party components (Xray-core, libv2ray, hev-socks5-tunnel, AmneziaWG, AndroidX/Compose, ML Kit, llama.cpp) are listed in [NOTICE](NOTICE) with their full licenses (MIT, Apache-2.0, MPL-2.0, GPL-3.0 and ML Kit Terms of Service) in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). In the app: **About → Licenses** (scrollable dialog, works on TV too).

---

# X-BAR (Русский)

[GitHub](https://github.com/Konstantine863/x-bar) · [Релизы](https://github.com/Konstantine863/x-bar/releases)

Android VPN-клиент вокруг [Xray-core](https://github.com/XTLS/Xray-core): прокси-исходящие для **VLESS**, **VMess**, **Trojan**, **Shadowsocks**, **SOCKS** и **Hysteria2**, управляемые подписками панели, а не вручную написанными конфигами. Внутри — **офлайн-помощник** (llama.cpp) и отдельный **режим Android TV**.

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4)
![Версия](https://img.shields.io/github/v/release/Konstantine863/x-bar?label=version&color=A78BFA)
[![CI](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml)
![Лицензия](https://img.shields.io/badge/license-GPL--3.0-blue)

X-BAR подключается к панели провайдера (подписки в стиле Marzban / Remnawave), показывает группы узлов, которые отдаёт панель, и запускает выбранный узел через Xray-core с `VpnService` и SOCKS-входящим. Лимиты трафика, порядок провайдеров, закрепление групп и JSON-вид сгенерированного конфига — в одном тёмном интерфейсе. Без базы аккаунтов, телеметрии и аналитических SDK.

## Скриншоты

| Экран | Описание |
|---|---|
| <img src="docs/screenshots/main.png" width="300" alt="Главный экран"> | **Главный экран** — подключение, группы провайдера, пинг |
| <img src="docs/screenshots/settings.png" width="300" alt="Настройки"> | **Настройки** — интерфейс, туннель, обновления |
| <img src="docs/screenshots/tv-main.png" width="300" alt="ТВ-режим"> | **ТВ-режим** — двухколоночный главный экран для пульта |
| <img src="docs/screenshots/tv-qr.png" width="300" alt="Передача подписки на TV"> | **Передача подписки на TV** — IP, порт, токен и QR |
| <img src="docs/screenshots/tv-settings.png" width="300" alt="Настройки ТВ-режима"> | **Настройки в ТВ-режиме** — урезанный набор применимых опций |

## Возможности

**Туннелирование**
- VLESS, VMess, Trojan, Shadowsocks (`ss://`), SOCKS и Hysteria2 (`hysteria2://` / `hy2://`) — разбор ссылок из подписки и из JSON, сгенерированного панелью.
- Маршруты из конфига панели: правила `Proxy` / `Direct` / `Block`, теги geosite/geoip, свой User-Agent, исключаемые маршруты, анализ пакетов.
- Балансировщики и распределение нагрузки по группам ровно так, как задала панель; приложение не переписывает вашу маршрутизацию.
- Foreground-сервис `VpnService`, переподключение после загрузки, прокси для выбранных приложений, доступ к лока сети, SOCKS/HTTP-входящие для других приложений, AmneziaWG и резервный туннель (HEV).
- Сторожевой таймер: переподключение через 30 с без трафика (опционально).

**Подписки и провайдеры**
- Несколько провайдеров: у каждого свой URL подписки, полоска трафика и дата окончания; перетаскивание для сортировки, закрепление активного, обновление по запросу.
- Автообновление подписки (из подписки / 15 минут / раз в час / раз в 4 часа), резервные URL подписки.
- Дерево групп с переключением узла в один тап, задержка по группам, выбор узла внутри группы, зелёный/красный индикатор состояния в строке сервера.
- Кнопка `JSON` у узла: посмотреть, скопировать или отправить сгенерированный конфиг Xray.
- Импорт по URL, QR-коду, файлу или вставке из буфера; скрытые подписки (`hide-settings=1`) оставляют узлы, но скрывают настройки панели.

**Интерфейс**
- Светлая и тёмная темы, **24 цветовые палитры** (фиолетовая, океан, лес, закат, полночь, кибер, пустыня, арктика, роза, уголь, лаванда, терракота, изумруд, сакура, графит, медь, морская волна, мандарин, сталь, кобальт, хаки, аврора, вишня, туман).
- Размер шрифта, цвет текста на главной и отдельно в меню, анимированное звёздное поле.
- Фон приложения: градиент темы, акцентные цвета или своя картинка (затемнение, размытие на Android 12+).
- Тёмное стартовое окно — без светлой вспышки при запуске.
- Опция «Скрыть кнопку подключения» (подключение нажатием на строку подключения).
- Плитка быстрых настроек для вкл/выкл.

**Android TV**
- Режим ТВ в настройках приложения: **Авто / Всегда / Никогда**; ТВ-устройства определяются автоматически.
- Отдельный двухколоночный главный экран с адаптацией под разрешение, полное управление пультом (OK — подключить/отключить, стрелки/колонки, Menu/⋮ — меню провайдера, Back — назад), обработка фокуса.
- В ТВ-режиме скрыты неприменимые настройки; уведомление об обновлении подписки — всплывающая плашка; отдельная модалка «Доступно обновление» (Позже / Установить / Скачать, прогресс, автофокус).
- Передача подписки с телефона на ТВ по QR или JSON (TCP, один Wi-Fi) — см. ниже.
- Баннер и иконка для Android TV, точка входа Leanback.

**Передача подписки и deep-ссылки**
- Deep-ссылка: `xbar://import?url=<subscription-url>` (также `xbar://import/<subscription-url>`), где URL — обычный http(s) или percent-encoded.
- На телефоне: меню провайдера → **«Поделиться»** → по QR или JSON-файлом (через системное меню отправки).
- На ТВ: экран «Передача подписки на ТВ» показывает IP, порт, токен и QR на белой подложке; телефон сканирует QR и отправляет подписку по TCP.

**Локальный помощник**
- Полностью офлайн-агент на llama.cpp: **Qwen2.5 0.5B, 1.5B, 3B и 7B плюс их Coder-варианты — всего 8 моделей**, скачиваются в приложении (GGUF с Hugging Face).
- Вкладка «Загруженные модели»; скачивание моделей с прогрессом.
- Фоновый inference через foreground-сервис: уведомление «Помощник думает…» во время работы и уведомление о готовом ответе (нажатие открывает помощника).
- Анализирует последнюю ошибку, все ошибки или все логи; при огромном входе усекается с явным маркером усечения и показывает свежий фрагмент.
- Помощник по правилам плюс вопросы к модели; число потоков ограничено половиной ядер CPU.
- В dev-режиме доступен просмотр сырого вывода llama.cpp.
- Требует 64-битный arm64-v8a.

**Обновления**
- Проверка при **каждом холодном старте**, если автообновление включено (ручная проверка в настройках доступна всегда); при выключенном автообновлении проверок, уведомлений и ТВ-модалки нет.
- Прогресс загрузки, опция предзагрузки, установка через системный установщик, удаление старых APK.
- ТВ-модалка «Доступно обновление»: Позже / Установить / Скачать.

**Уведомления**
- Настраиваемая строка уведомления: имя подключения, скорость, переданный трафик, длительность, выходной IP.
- Кнопки действий: Отключить / Переподключить / Пинг.

**Резервные копии, логи и диагностика**
- Экспорт/импорт настроек и подписок в JSON.
- Логи: подробный режим, живое отображение, «Поделиться логом» (на ТВ отправляется текстом через ACTION_SEND), «Очистить».
- Сброс настроек (подписки сохраняются) и полный сброс; скрытый экран «Для разработчика».
- О программе: версии приложения и Xray-core, HWID, модель устройства, версия Android, «Лицензии» (прокручиваемый диалог, работает и на ТВ).

**Приватность**
- Без базы аккаунтов, телеметрии и аналитических SDK; все данные остаются на устройстве.

## Требования

| | |
|---|---|
| Android | 8.0 (API 24) и новее |
| ABI | Debug: `arm64-v8a`, `x86_64`, `armeabi-v7a`. Релиз: `arm64-v8a`, `armeabi-v7a` (x86_64 исключён — нужен только эмулятору) |
| Оговорка по ABI | На armeabi-v7a работают VPN, Xray, туннели и сканирование QR, но **AmneziaWG** (libawg собрана только для arm64-v8a/x86_64) и **локальный помощник** (jniLibs содержат только arm64-v8a) доступны лишь на 64-битных ABI |
| JDK | 17 (`compileOptions` — Java 17; CI собирает на JDK 17) |
| SDK | Android SDK Platform 35, Build-Tools 35 |
| Gradle | 9.6.0 из собранного wrapper |

## Установка и быстрый старт

1. Скачайте последний `X-BAR-<version>.apk` из [Релизов](https://github.com/Konstantine863/x-bar/releases).
2. Установите его (разрешите «Установка неизвестных приложений» для браузера/файлового менеджера, если спросят).
3. Откройте X-BAR, добавьте URL подписки (вставкой, сканированием QR или из файла), дождитесь загрузки списка провайдеров.
4. Выберите группу/узел и нажмите **Подключить**; разрешите VPN-запрос.

**Android TV (по шагам)**
1. Установите APK на ТВ (sideload или через «Неизвестные источники»).
2. На телефоне откройте меню провайдера → **«Поделиться»** и выберите QR или JSON.
3. На ТВ откройте «Передача подписки на ТВ» — там IP, порт, токен и QR.
4. Отсканируйте QR телефоном (оба устройства в одной Wi-Fi-сети) или выберите JSON-файл в меню отправки; подписка придёт на ТВ.
5. Подключитесь с главного экрана ТВ пультом.

Разрешения: VPN-сервис (`VpnService`), уведомления (Android 13+), камера (только для импорта QR), установка неизвестных приложений (только для обновлений в приложении).

## Ссылки на подписку

Формат deep-ссылки:

```
xbar://import?url=https://panel.example.com/sub/TOKEN
```

Старая форма `xbar://import/<subscription-url>` тоже поддерживается. URL подписки может быть обычным или percent-encoded. Вызывается из браузера или через ADB:

```bash
adb shell am start -a android.intent.action.VIEW -d "xbar://import?url=https%3A%2F%2Fpanel.example.com%2Fsub%2FTOKEN"
```

Передача с телефона на ТВ описана в разделе про ТВ выше (QR или JSON по TCP в одной Wi-Fi-сети).

## Локальный помощник

- 8 офлайн-моделей Qwen2.5 (0.5B / 1.5B / 3B / 7B Instruct и Coder, GGUF Q4_K_M), скачиваются в приложении; старшим моделям нужна память (7B не для устройств с 4 ГБ ОЗУ).
- Работает на устройстве через llama.cpp; ничего не уходит из телефона.
- Inference может идти в фоне (foreground-сервис), поэтому экран можно не держать открытым.
- Ограничения: помощник — маленькая локальная модель; его советы — подсказка, а не истина; нужен arm64-v8a.

## Как это работает

```
URL подписки ──► SubscriptionManager ──► провайдеры / группы / узлы
                                    │
                                    ▼
                         XrayCore собирает JSON конфига
                                    │
                                    ▼
                VpnService + tun2socks ──► Xray-core (libv2ray)

телефон ──QR/JSON (TCP, Wi-Fi)──► главный экран ТВ-режима
устройство ──llama.cpp (GGUF)──► офлайн-помощник
```

- Панель отдаёт содержимое подписки (`Subscription-Userinfo` плюс ссылки на узлы или готовый Xray JSON).
- `SubscriptionManager` разбирает ссылки в модели `Server`/`Provider` и сохраняет порядок панели.
- При подключении `XrayCore` собирает конфиг исходящего для выбранного узла, поднимает VPN-интерфейс и передаёт трафик Xray-core через локальный SOCKS-входящий.
- `ProxyService` владеет foreground-уведомлением, счётчиками и переключением при сбое; плитка быстрых настроек и boot-приёмник работают с тем же сервисом.

## Сборка и тесты

```bash
git clone https://github.com/Konstantine863/x-bar.git
cd x-bar

# Linux / macOS
./gradlew :app:assembleDebug

# Windows
gradlew.bat :app:assembleDebug
```

Debug-APK появляется в `app/build/outputs/apk/debug/app-debug.apk`. Для релизной сборки используйте `:app:assembleRelease` и свой конфиг подписи (`keystore.properties`). Репозиторий содержит готовые нативные части (`app/libs/libv2ray.aar`, `hev_tunnel`, `awg.aar`, `app/src/main/jniLibs/arm64-v8a/*.so`), поэтому дополнительная настройка не нужна.

Юнит-тесты: `./gradlew :app:testDebugUnitTest`.

CI ([ci.yml](.github/workflows/ci.yml)) запускает три проверки на каждый push в `main` и каждый PR:
- **Build & unit tests** — JDK 17, `testDebugUnitTest` и `assembleDebug`; APK выгружается артефактом сборки.
- **Upgrade smoke (предыдущий релиз → текущая сборка)** — ставит APK предыдущего релиза, затем текущую сборку поверх, и падает на крэшах/ANR.
- **Instrumented smoke tests (API 33)** — эмулятор: запуск приложения, О программе → Обновление → Проверить, `versionName == BuildConfig`.

## Структура проекта

```
app/src/main/java/com/xrayclient/app/
├── core/        XrayCore, XrayEngine, пинг, geo-ассеты, офлайн-помощник (LlamaRunner, OfflineAgent)
├── data/        DataStoreManager, SubscriptionManager, слияние настроек
├── model/       Server, Provider, управляемые сущности
├── receiver/    BootReceiver
├── service/     ProxyService (VpnService), AssistantInferenceService, TunnelTileService, HEV-туннель
├── tv/          TvSubscriptionShare (передача с телефона на ТВ)
├── ui/          Compose-экраны, тема (24 палитры), фокус/режим ТВ
├── update/      UpdateManager (обновлятор GitHub Releases)
└── util/        логирование, сеть, deep-ссылки, разрешения, бэкап
```

Экраны: `ServerListScreen`, `ConnectionScreen`, `SettingsScreen`, `TunnelScreens`, `AddSubscriptionScreen`, `QRScannerScreen`, `PingScreen`, `LogsScreen`, `AssistantScreen`, `DevScreen`, `BackgroundScreen`, `TvQrDisplayScreen`.

## Релизы

Подписанные APK прикреплены к [GitHub Releases](https://github.com/Konstantine863/x-bar/releases); сам репозиторий бинарники не хранит. Теги идут как `vMAJOR.MINOR.PATCH` и совпадают с `versionName` в `app/build.gradle.kts`; заметки к релизу лежат в `docs/releases/v<версия>.md`.

Публикация — одна команда: push тега. [`release.yml`](.github/workflows/release.yml) проверяет, что тег равен `versionName`, собирает подписанный APK ключом из секретов репозитория, проверяет подпись и создаёт GitHub Release. Ключ подписи должен оставаться тем же, что и у уже установленных сборок, иначе обновлятор откажется ставить новый APK поверх старого.

## Проверка обновлений

`UpdateManager` проверяет последний релиз этого репозитория:

- При **каждом холодном старте** приложения (один раз за сессию), если автообновление включено; ручная проверка доступна в настройках всегда.
- Тег релиза превращается в код версии (`major * 10000 + minor * 100 + patch`) и сравнивается с установленным `BuildConfig.VERSION_CODE`.
- Если релиз новее: опциональная предзагрузка скачивает APK в кэш приложения, уведомление высокого приоритета предлагает **Установить** / **Позже**; на ТВ модалка с Позже / Установить / Скачать и прогрессом.
- Установка требует разрешения «установка неизвестных приложений», а скачанный APK должен быть подписан тем же ключом, что и установленная сборка.
- При выключенном автообновлении проверок, уведомлений и ТВ-модалки нет. Форки с ненастроенным эндпоинтом обновлений не шлют обновленческий трафик.

## FAQ / Решение проблем

- **Не появляется запрос VPN** — сначала отключите другие VPN-приложения; Android разрешает только один активный VPN.
- **Нет уведомления об обновлении** — проверьте, что автообновление включено в настройках; проверка идёт при холодном старте.
- **Помощник не запускается** — нужно 64-битное устройство arm64-v8a и достаточно свободной памяти для выбранной модели; модели 7B не помещаются в 4 ГБ ОЗУ.
- **ТВ не получает подписку** — оба устройства должны быть в одной Wi-Fi-сети; проверьте IP/порт/токен на экране ТВ и что телефон отсканировал QR (или выбрал JSON-файл).
- **На 32-битном устройстве нет AmneziaWG или помощника** — так и задумано: эти нативные библиотеки только 64-битные.
- **Логи** — подробный режим и живое отображение на экране логов; «Поделиться логом» экспортирует их (на ТВ — текстом).

## Поддержка проекта

X-BAR развивается и поддерживается на некоммерческой основе. Если проект вам полезен, вы можете поддержать его развитие:

- Мой адрес в сети Ethereum для получения: `0xF7740eed62dB7876fcBf7F82EbAD838bB51D91dA`
- Мой адрес в сети BNB Smart Chain для получения: `0xF7740eed62dB7876fcBf7F82EbAD838bB51D91dA`

## Отказ от ответственности

X-BAR — это клиент: он не предоставляет серверы, подписки или доступ. Используйте его только с теми провайдерами и сетями, которые вам разрешены, и соблюдайте законы вашей юрисдикции.

## Лицензия и сторонние уведомления

X-BAR распространяется под **GNU General Public License v3.0** — полный текст в [LICENSE](LICENSE). Сторонние компоненты (Xray-core, libv2ray, hev-socks5-tunnel, AmneziaWG, AndroidX/Compose, ML Kit, llama.cpp) перечислены в [NOTICE](NOTICE), а их полные лицензии (MIT, Apache-2.0, MPL-2.0, GPL-3.0 и условия ML Kit) — в [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). В приложении: **О программе → Лицензии** (прокручиваемый диалог, работает и на ТВ).
