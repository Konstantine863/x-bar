# X-BAR (English)

[GitHub](https://github.com/Konstantine863/x-bar) · [Releases](https://github.com/Konstantine863/x-bar/releases)

Android VPN client built around [Xray-core](https://github.com/XTLS/Xray-core) — proxy outbounds for **VLESS**, **VMess**, **Trojan** and **Shadowsocks**, driven by panel subscriptions instead of hand-written configs.

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4)
![Version](https://img.shields.io/badge/version-1.0.3-A78BFA)
[![CI](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml)

X-BAR connects to a provider panel (Marzban / Remnawave-style subscription URLs), shows the node groups the panel exposes, and runs the selected outbound through Xray-core with `VpnService` + a SOCKS inbound. Traffic limits, provider ordering, group pinning and the JSON view of the generated config all live in one dark-purple UI. No account database, no telemetry, no analytics SDKs.

## Features

**Tunnelling**
- VLESS, VMess, Trojan, Shadowsocks (`ss://`) and SOCKS outbounds — parsed from subscription links and from panel-generated JSON.
- Routing policies from the panel config: `Proxy` / `Direct` / `Block` rules, geosite/geoip tags, custom User-Agent, excluded routes and packet analysis.
- Balancers and per-group load distribution exactly as the panel defines them; the app does not rewrite your routing.
- `VpnService` foreground service, boot reconnect, per-app proxy list, LAN access toggle, SOCKS/HTTP inbounds for other apps.

**All settings, section by section**

*Interface*
- Dark theme; theme selection (14 colour presets: violet, ocean, forest, sunset, midnight, cyber, desert, arctic, rose, charcoal, lavender, terracotta, emerald, sakura, graphite, copper).
- Font size: small / normal / large / very large.
- Font colour: on the main screen and separately in the menu — "as in theme", white, black, grey, lilac, sky blue, green, amber, pink.
- App background: theme gradient, accent colours or a custom image (dimming, blur on Android 12+).

*Subscriptions*
- Subscription auto-update and timing (from the subscription / 15 minutes / every hour / 4 hours).
- Provider sorting (none / alphabetical / by ping), collapsing and pinning a provider.
- Parameters supplied by the provider (colour, name, interval, `hide-settings`, duplicate ban, OkHttp 4.x) — in a separate "App parameters from subscription" block.

*Ping check*
- Type: proxy `GET`, proxy `HEAD`, TCP, ICMP; mode `Double` / `KeepAlive`; timeout 5–15 s; URL for the test.
- Ping when the list opens, on app start, when the tunnel is enabled and after a subscription update.
- Result display: time in ms or an icon; ping in the active group row and a "Ping" button in the same row.

*Tunnel settings*
- Routing (Proxy / Direct / Block rules, User-Agent, adding your own rules).
- Proxy for selected apps (off / on / bypass), TLS fragmentation, Mux (TCP / XUDP / QUIC).
- Inbounds: SOCKS5 port, authentication, HTTP inbound for browsers.
- VPN settings: local DNS, DNS from the subscription config, packet analysis, mode, server resolving, DNS IP/domain, excluded routes.
- Allow LAN connections, Xray TUN, multiplexing and TUN mode in the "Connection" block.

*Notification*
- Connection name, speed, transferred data, connection duration, exit IP.
- Compact notification row (group + speed/traffic) and an expanded view with "Disconnect", "Reconnect", "Ping" buttons.

*Update*
- Manual check ("Check"), auto-update on start (at most once every 6 hours), update preloading.
- Download progress bar, "Download" and "Install" buttons, installation through the system installer, deletion of old APKs.

*Backup, assistant, reset, logs*
- Export and import of settings and subscriptions as JSON.
- Assistant: blocking analysis based on rules and logs; offline agent (Qwen2.5 0.5B / 1.5B / 3B), asking the model and "Analyse the last error".
- Settings reset (subscriptions are kept) and full reset (deletes subscriptions).
- Logs: verbose mode, live view, file path, "Share log", "Clear log".

*About*
- App and Xray-core version, HWID, device model and Android version; hidden "For developers" screen (show all subscription features, raw parameters, disabled providers, diagnostics, `hide-settings`).

**Subscriptions and providers**
- Multiple providers, each with its own subscription URL, traffic bar and expiry date; drag to reorder, pin the active one, refresh on demand.
- Group tree from the panel with one-tap node switching, per-group latency and node-level selection inside a group.
- Small `JSON` button per node: view, copy or share the generated Xray config.
- Hidden subscriptions (`hide-settings=1`) keep their nodes but hide panel tuning.
- QR-code import for subscription links and full backup/restore of settings.

**Everyday use**
- Quick Settings tile and a home-screen widget with on/off state, session timer, speed and latency.
- Logs screen, traffic counters from the panel's `Subscription-Userinfo`, connection timer.
- Themes, animated starfield background, offline assistant for routing rules.

## Requirements

| | |
|---|---|
| Android | 8.0 (API 24) or newer |
| ABI | `arm64-v8a`, `x86_64` |
| JDK | 24 (project sets `JavaVersion.VERSION_24`) |
| SDK | Android SDK Platform 35, Build-Tools 35 |
| Gradle | 9.6.0 via the bundled wrapper |

## Build

```bash
git clone https://github.com/Konstantine863/x-bar.git
cd x-bar

# Linux / macOS
./gradlew :app:assembleDebug

# Windows
gradlew.bat :app:assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`. For a release build use `:app:assembleRelease` and supply your own signing config.

The repository ships the prebuilt native pieces the app links against, so no extra setup is needed:

- `app/libs/libv2ray.aar` — Xray-core Android wrapper;
- `app/libs/hevtunnel-1.0.1.aar` — HEV tunnel helper;
- `app/src/main/jniLibs/arm64-v8a/*.so` — on-device assistant runtime.

## CI

Every push to `main` and every pull request runs the [`ci.yml`](.github/workflows/ci.yml) workflow ([Actions](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml)):

- **Build & unit tests** — JDK 17, `testDebugUnitTest` and `assembleDebug`; the APK is uploaded as a build artifact.
- **Instrumented smoke tests** — API 33 emulator: app start, "About → Update → Check", `versionName == BuildConfig`.
- **Upgrade check** — downloads the previous release APK, re-signs both APKs with a throwaway CI key, installs old → new with `adb install -r`, compares `versionName`, launches the app and fails on `FATAL EXCEPTION` / `ANR` in logcat.

How work lands in `main`: every shipped change gets its own branch named after the version it releases — `v1.0.12` for `versionName = "1.0.12"` — created from `main`, together with the `versionCode`/`versionName` bump in [`app/build.gradle.kts`](app/build.gradle.kts). CI fails the pull request when the branch name and `versionName` disagree, so the tag after merge cannot drift from the APK. Documentation and CI-only changes use `chore/…` or `ci/…` branches and do not bump the version. The branch is pushed and opened as a pull request; `main` receives it only when all three jobs are green, so a red build never merges. A release is then a `vX.Y.Z` tag on the resulting commit in `main` plus a GitHub Release with the APK asset.

Merged branches are kept, not deleted: they are the history of the task and the state the change started from. Rolling back a bad merge is a new branch with `git revert -m 1 <merge-sha>`, a pull request and the usual green CI — never a force-push, never a rewrite of `main`. Rolling back a bad release means shipping the next patch tag from the reverted state; older tags and their APKs stay published.

## Install

1. Download the latest APK: [X-BAR.apk](https://github.com/Konstantine863/x-bar/releases/latest/download/X-BAR.apk) — one permanent link that always serves the newest release.
2. Alternatively, open the [Releases](https://github.com/Konstantine863/x-bar/releases/latest) page.
3. Allow installation from unknown sources for your browser/file manager when prompted.
4. Launch the app and confirm the Android VPN permission request.

## Subscription links

X-BAR opens `xbar://import/<subscription-url>` links and immediately imports the subscription. The http(s) URL may be written as is or percent-encoded:

```
xbar://import/https://panel.example.com/sub/TOKEN
```

## Screenshots

Two screenshots: the main screen (menu) and settings. The files live in `docs/screenshots/` — replace them with your own, the names do not need to change.

| Menu | Settings |
|---|---|
| <img src="docs/screenshots/main.png" width="300" alt="Main screen: connection, groups, ping"> | <img src="docs/screenshots/settings.png" width="300" alt="Settings: interface, tunnel, update"> |
| *Connection, provider groups, ping and the "Ping" button in the active group row* | *Settings: "Interface", "Tunnel", "Update" sections* |

## How it works

```
subscription URL ──► SubscriptionManager ──► providers / groups / nodes
                                    │
                                    ▼
                         XrayCore builds config JSON
                                    │
                                    ▼
                VpnService + tun2socks ──► Xray-core (libv2ray)
```

- The panel returns the subscription payload (`Subscription-Userinfo` plus node links or a generated Xray JSON).
- `SubscriptionManager` parses links into `Server`/`Provider` models and keeps the panel order (balancers, group tags, hidden settings).
- On connect, `XrayCore` assembles the outbound config for the selected node, starts the VPN interface and hands traffic to Xray-core through a local SOCKS inbound.
- `ProxyService` owns the foreground notification, counters and failover; the Quick Settings tile and widget talk to the same service.

## Project structure

```
app/src/main/java/com/xrayclient/app/
├── core/        XrayCore, XrayEngine, ping, geo assets, on-device assistant
├── data/        DataStoreManager, SubscriptionManager
├── model/       Server, Provider, Managed entities
├── service/     ProxyService (VpnService), tile, boot receiver, tunnel helpers
├── ui/          Compose screens, theme, components
├── update/      GitHub Releases updater
└── util/        logging, networking, permissions, backup
```

## Releases

| Version | Asset | Notes |
|---|---|---|
| [v1.0.3](https://github.com/Konstantine863/x-bar/releases/tag/v1.0.3) | [`X-BAR-1.0.3.apk`](https://github.com/Konstantine863/x-bar/releases/download/v1.0.3/X-BAR-1.0.3.apk) | GitHub project and Releases links in the About block; README support section. |
| [v1.0.2](https://github.com/Konstantine863/x-bar/releases/tag/v1.0.2) | [`X-BAR-1.0.2.apk`](https://github.com/Konstantine863/x-bar/releases/download/v1.0.2/X-BAR-1.0.2.apk) | Launcher icon fills the whole canvas: alpha-bbox crop (threshold 16, 823×849) stretched to a square; adaptive foreground uses a 16.667% inset so launchers no longer zoom-crop the layer. |

Older releases and tags were removed after 1.0.3; the full history lives in git ([all releases](https://github.com/Konstantine863/x-bar/releases)). Release APKs are attached to GitHub releases; the repository itself does not track binaries. Tags follow `vMAJOR.MINOR.PATCH`; the in-app updater turns the tag into a version code (`major * 10000 + minor * 100 + patch`).

Publishing a release is one command: push the tag. [`release.yml`](.github/workflows/release.yml) then verifies that the tag equals `versionName` in `app/build.gradle.kts`, builds the signed release APK with the key from repository secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), checks the signature with `apksigner`, uploads `X-BAR-<version>.apk` and creates the GitHub Release with generated notes. The signing key must stay the same as for already installed builds — otherwise the updater refuses to install the new APK over the old one.

## Update check

`UpdateManager` (in `app/src/main/java/com/xrayclient/app/update/`) checks this repository's latest release:

- `GET https://api.github.com/repos/Konstantine863/x-bar/releases/latest` — at most once per 6 hours and on app start;
- the release tag is converted to a version code (`major * 10000 + minor * 100 + patch`) and compared with the installed `BuildConfig.VERSION_CODE`;
- if the release is newer, the first `.apk` asset is downloaded to the app cache and a high-priority notification offers **Install now** / **Later**;
- installing requires the "install unknown apps" permission for X-BAR, and the downloaded APK must be signed with the same key as the installed build.

No update traffic is sent when the app runs on a build whose update endpoint is not configured (forks).

## Disclaimer

X-BAR is a client — it does not provide servers, subscriptions or access. Use it only with providers and networks you are allowed to use, and follow the laws of your jurisdiction.

## License

X-BAR is distributed under the **GNU General Public License v3.0** — the full text is in [LICENSE](LICENSE). Third-party components (Xray-core, libv2ray, hev-socks5-tunnel, AndroidX/Compose, ML Kit) and their licences are listed in [NOTICE](NOTICE).

---

# X-BAR

[GitHub](https://github.com/Konstantine863/x-bar) · [Releases](https://github.com/Konstantine863/x-bar/releases)

Android VPN client built around [Xray-core](https://github.com/XTLS/Xray-core) — proxy outbounds for **VLESS**, **VMess**, **Trojan** and **Shadowsocks**, driven by panel subscriptions instead of hand-written configs.

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4)
![Version](https://img.shields.io/badge/version-1.0.3-A78BFA)
[![CI](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml)

X-BAR connects to a provider panel (Marzban / Remnawave-style subscription URLs), shows the node groups the panel exposes, and runs the selected outbound through Xray-core with `VpnService` + a SOCKS inbound. Traffic limits, provider ordering, group pinning and the JSON view of the generated config all live in one dark-purple UI. No account database, no telemetry, no analytics SDKs.

## Features

**Tunnelling**
- VLESS, VMess, Trojan, Shadowsocks (`ss://`) and SOCKS outbounds — parsed from subscription links and from panel-generated JSON.
- Routing policies from the panel config: `Proxy` / `Direct` / `Block` rules, geosite/geoip tags, custom User-Agent, excluded routes and packet analysis.
- Balancers and per-group load distribution exactly as the panel defines them; the app does not rewrite your routing.
- `VpnService` foreground service, boot reconnect, per-app proxy list, LAN access toggle, SOCKS/HTTP inbounds for other apps.

**All settings, section by section**

*Интерфейс*
- Тёмная тема; выбор темы (14 цветовых пресетов: фиолетовый, океан, лес, закат, полночь, кибер, пустыня, арктика, роза, уголь, лаванда, терракота, изумруд, сакура, графит, медь).
- Размер шрифта: мелкий / обычный / крупный / очень крупный.
- Цвет шрифта: на главной странице и отдельно в меню — «как в теме», белый, чёрный, серый, лиловый, голубой, зелёный, янтарный, розовый.
- Фон приложения: градиент темы, акцентные цвета или своя картинка (затемнение, размытие на Android 12+).

*Подписки*
- Автообновление подписки и тайминг (из подписки / 15 минут / каждый час / 4 часа).
- Сортировка провайдеров (без сортировки / по алфавиту / по пингу), сворачивание и закрепление провайдера.
- Параметры, переданные провайдером (цвет, название, интервал, `hide-settings`, запрет дублей, OkHttp 4.x) — в отдельном блоке «Параметры приложения из подписки».

*Проверка пинга*
- Тип: через прокси `GET`, через прокси `HEAD`, TCP, ICMP; режим `Double` / `KeepAlive`; таймаут 5–15 с; URL для теста.
- Пинг при открытии списка, при запуске приложения, при включении туннеля и после обновления подписки.
- Отображение результата: время в мс или иконка; пинг в строке активной группы и кнопка «Пинг» там же.

*Настройки туннеля*
- Маршрутизация (правила Proxy / Direct / Block, User-Agent, добавление своих правил).
- Прокси для выбранных приложений (выкл / вкл / обход), фрагментирование TLS, Mux (TCP / XUDP / QUIC).
- Inbounds: порт SOCKS5, авторизация, HTTP-inbound для браузеров.
- Настройки VPN: локальный DNS, DNS из конфига подписки, анализ пакетов, режим, резолвинг сервера, DNS IP/domain, исключённые маршруты.
- Разрешить подключения из LAN, Xray TUN, мультиплексирование и TUN-режим в блоке «Соединение».

*Уведомление*
- Название подключения, скорость, переданные данные, длительность подключения, выходной IP.
- Компактная строка уведомления (группа + скорость/трафик) и развёрнутый вид с кнопками «Отключить», «Переподключить», «Пинг».

*Обновление*
- Ручная проверка («Проверить»), автообновление при запуске (не чаще раза в 6 часов), предзагрузка обновлений.
- Прогресс-бар загрузки, кнопки «Скачать» и «Установить», установка через системный установщик, удаление старых APK.

*Резервная копия, помощник, сброс, логи*
- Экспорт и импорт настроек и подписок в JSON.
- Помощник: анализ блокировок по правилам и логам; офлайн-агент (Qwen2.5 0.5B / 1.5B / 3B), вопрос модели и «Разобрать последнюю ошибку».
- Сброс настроек (подписки остаются) и полный сброс (удаляет подписки).
- Логи: подробный режим, просмотр в реальном времени, путь к файлу, «Поделиться логом», «Очистить лог».

*О приложении*
- Версия приложения и Xray-core, HWID, модель устройства и версия Android; скрытый экран «Для разработчика» (показывать все функции подписки, сырые параметры, отключённых провайдеров, диагностика, `hide-settings`).

**Subscriptions and providers**
- Multiple providers, each with its own subscription URL, traffic bar and expiry date; drag to reorder, pin the active one, refresh on demand.
- Group tree from the panel with one-tap node switching, per-group latency and node-level selection inside a group.
- Small `JSON` button per node: view, copy or share the generated Xray config.
- Hidden subscriptions (`hide-settings=1`) keep their nodes but hide panel tuning.
- QR-code import for subscription links and full backup/restore of settings.

**Everyday use**
- Quick Settings tile and a home-screen widget with on/off state, session timer, speed and latency.
- Logs screen, traffic counters from the panel's `Subscription-Userinfo`, connection timer.
- Themes, animated starfield background, offline assistant for routing rules.

## Requirements

| | |
|---|---|
| Android | 8.0 (API 24) or newer |
| ABI | `arm64-v8a`, `x86_64` |
| JDK | 24 (project sets `JavaVersion.VERSION_24`) |
| SDK | Android SDK Platform 35, Build-Tools 35 |
| Gradle | 9.6.0 via the bundled wrapper |

## Build

```bash
git clone https://github.com/Konstantine863/x-bar.git
cd x-bar

# Linux / macOS
./gradlew :app:assembleDebug

# Windows
gradlew.bat :app:assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`. For a release build use `:app:assembleRelease` and supply your own signing config.

The repository ships the prebuilt native pieces the app links against, so no extra setup is needed:

- `app/libs/libv2ray.aar` — Xray-core Android wrapper;
- `app/libs/hevtunnel-1.0.1.aar` — HEV tunnel helper;
- `app/src/main/jniLibs/arm64-v8a/*.so` — on-device assistant runtime.

## CI

Every push to `main` and every pull request runs the [`ci.yml`](.github/workflows/ci.yml) workflow ([Actions](https://github.com/Konstantine863/x-bar/actions/workflows/ci.yml)):

- **Build & unit tests** — JDK 17, `testDebugUnitTest` and `assembleDebug`; the APK is uploaded as a build artifact.
- **Instrumented smoke tests** — API 33 emulator: app start, «О приложении → Обновление → Проверить», `versionName == BuildConfig`.
- **Upgrade check** — downloads the previous release APK, re-signs both APKs with a throwaway CI key, installs old → new with `adb install -r`, compares `versionName`, launches the app and fails on `FATAL EXCEPTION` / `ANR` in logcat.

How work lands in `main`: every shipped change gets its own branch named after the version it releases — `v1.0.12` for `versionName = "1.0.12"` — created from `main`, together with the `versionCode`/`versionName` bump in [`app/build.gradle.kts`](app/build.gradle.kts). CI fails the pull request when the branch name and `versionName` disagree, so the tag after merge cannot drift from the APK. Documentation and CI-only changes use `chore/…` or `ci/…` branches and do not bump the version. The branch is pushed and opened as a pull request; `main` receives it only when all three jobs are green, so a red build never merges. A release is then a `vX.Y.Z` tag on the resulting commit in `main` plus a GitHub Release with the APK asset.

Merged branches are kept, not deleted: they are the history of the task and the state the change started from. Rolling back a bad merge is a new branch with `git revert -m 1 <merge-sha>`, a pull request and the usual green CI — never a force-push, never a rewrite of `main`. Rolling back a bad release means shipping the next patch tag from the reverted state; older tags and their APKs stay published.

## Install

1. Скачайте последнюю версию: [X-BAR.apk](https://github.com/Konstantine863/x-bar/releases/latest/download/X-BAR.apk) — одна постоянная ссылка на самый свежий релиз.
2. Или откройте страницу [Releases](https://github.com/Konstantine863/x-bar/releases/latest).
3. Разрешите установку из неизвестных источников для браузера/файлового менеджера.
4. Запустите приложение и подтвердите запрос разрешения на VPN.

## Ссылки на подписку

X-BAR открывает ссылки `xbar://import/<subscription-url>` и сразу импортирует подписку. Ссылка http(s) может быть написана как есть или в percent-encoding:

```
xbar://import/https://panel.example.com/sub/TOKEN
```

## Screenshots

Два скриншота: главный экран (меню) и настройки. Файлы лежат в `docs/screenshots/` — замени их своими, имена менять не нужно.

| Меню | Настройки |
|---|---|
| <img src="docs/screenshots/main.png" width="300" alt="Главный экран: подключение, группы, пинг"> | <img src="docs/screenshots/settings.png" width="300" alt="Настройки: интерфейс, туннель, обновление"> |
| *Подключение, группы провайдера, пинг и кнопка «Пинг» в строке активной группы* | *Настройки: секции «Интерфейс», «Туннель», «Обновление»* |

## How it works

```
subscription URL ──► SubscriptionManager ──► providers / groups / nodes
                                    │
                                    ▼
                         XrayCore builds config JSON
                                    │
                                    ▼
                VpnService + tun2socks ──► Xray-core (libv2ray)
```

- The panel returns the subscription payload (`Subscription-Userinfo` plus node links or a generated Xray JSON).
- `SubscriptionManager` parses links into `Server`/`Provider` models and keeps the panel order (balancers, group tags, hidden settings).
- On connect, `XrayCore` assembles the outbound config for the selected node, starts the VPN interface and hands traffic to Xray-core through a local SOCKS inbound.
- `ProxyService` owns the foreground notification, counters and failover; the Quick Settings tile and widget talk to the same service.

## Project structure

```
app/src/main/java/com/xrayclient/app/
├── core/        XrayCore, XrayEngine, ping, geo assets, on-device assistant
├── data/        DataStoreManager, SubscriptionManager
├── model/       Server, Provider, Managed entities
├── service/     ProxyService (VpnService), tile, boot receiver, tunnel helpers
├── ui/          Compose screens, theme, components
├── update/      GitHub Releases updater
└── util/        logging, networking, permissions, backup
```

## Releases

| Version | Asset | Notes |
|---|---|---|
| [v1.0.3](https://github.com/Konstantine863/x-bar/releases/tag/v1.0.3) | [`X-BAR-1.0.3.apk`](https://github.com/Konstantine863/x-bar/releases/download/v1.0.3/X-BAR-1.0.3.apk) | GitHub project and Releases links in the About block; README support section. |
| [v1.0.2](https://github.com/Konstantine863/x-bar/releases/tag/v1.0.2) | [`X-BAR-1.0.2.apk`](https://github.com/Konstantine863/x-bar/releases/download/v1.0.2/X-BAR-1.0.2.apk) | Launcher icon fills the whole canvas: alpha-bbox crop (threshold 16, 823×849) stretched to a square; adaptive foreground uses a 16.667% inset so launchers no longer zoom-crop the layer. |

Older releases and tags were removed after 1.0.3; the full history lives in git ([all releases](https://github.com/Konstantine863/x-bar/releases)). Release APKs are attached to GitHub releases; the repository itself does not track binaries. Tags follow `vMAJOR.MINOR.PATCH`; the in-app updater turns the tag into a version code (`major * 10000 + minor * 100 + patch`).

Publishing a release is one command: push the tag. [`release.yml`](.github/workflows/release.yml) then verifies that the tag equals `versionName` in `app/build.gradle.kts`, builds the signed release APK with the key from repository secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), checks the signature with `apksigner`, uploads `X-BAR-<version>.apk` and creates the GitHub Release with generated notes. The signing key must stay the same as for already installed builds — otherwise the updater refuses to install the new APK over the old one.

## Update check

`UpdateManager` (in `app/src/main/java/com/xrayclient/app/update/`) checks this repository's latest release:

- `GET https://api.github.com/repos/Konstantine863/x-bar/releases/latest` — at most once per 6 hours and on app start;
- the release tag is converted to a version code (`major * 10000 + minor * 100 + patch`) and compared with the installed `BuildConfig.VERSION_CODE`;
- if the release is newer, the first `.apk` asset is downloaded to the app cache and a high-priority notification offers **Install now** / **Later**;
- installing requires the "install unknown apps" permission for X-BAR, and the downloaded APK must be signed with the same key as the installed build.

No update traffic is sent when the app runs on a build whose update endpoint is not configured (forks).

## Disclaimer

X-BAR is a client — it does not provide servers, subscriptions or access. Use it only with providers and networks you are allowed to use, and follow the laws of your jurisdiction.
## Лицензия

X-BAR распространяется под **GNU General Public License v3.0** — полный текст в [LICENSE](LICENSE). Сторонние компоненты (Xray-core, libv2ray, hev-socks5-tunnel, AndroidX/Compose, ML Kit) и их лицензии перечислены в [NOTICE](NOTICE).
