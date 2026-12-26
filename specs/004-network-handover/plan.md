# Implementation Plan: Network Handover

**Branch**: `004-network-handover` (worktree `C:\X-BAR-net-handover`, рабочая ветка `feat/network-handover`; базовая ревизия `d47d88a`).

**Spec**: [spec.md](./spec.md) · **Research**: [research.md](./research.md) · **Quickstart**: [quickstart.md](./quickstart.md)

## Summary

Добавить сервису Android-приложения X-BAR автоматическое поддержание уже включённого пользователем VPN-сеанса при смене выбранной системой физической сети (Wi‑Fi → SIM). Решение состоит из трёх небольших частей: чистая Kotlin state machine (`NetworkHandoverCoordinator`), тонкий адаптер `ConnectivityManager` (`NetworkHandoverMonitor`) и интеграция в существующий `ProxyService` через его штатный путь пересоздания ядра/TUN. Автоматика доступна только на API 31+, не меняет настройки, профили, UI, зависимости и разрешения и никогда сама не запускает сервис/VPN.

## Technical Context

- Язык/платформа: Kotlin, Android `minSdk 24`, `compileSdk 35`, `targetSdk 35`, один модуль `:app`; существующие `kotlinx-coroutines-android 1.7.3`, AndroidX/Compose, JUnit 4.13.2. Новых библиотек нет.
- Наблюдение: `ConnectivityManager.registerBestMatchingNetworkCallback(NetworkRequest, NetworkCallback, Handler)` (API 31+). `NetworkRequest`: `INTERNET` + `NOT_VPN`, исключение VPN‑транспорта. На API <31 наблюдение не регистрируется; старое поведение ядра/ручки/watchdog сохранено.
- Таймеры: `android.os.Handler(Looper.getMainLooper())` + монотонное `SystemClock.elapsedRealtime()`; идентификаторы сессии/запроса/таймера делают запоздавшие callback'и безвредными. Coordinator не зависит от Android и получает `nowMs` извне.
- Upstream: `VpnService.Builder.setUnderlyingNetworks`/`VpnService.setUnderlyingNetworks` с реальным `Network`, полученным от монитора; общий helper для Xray/tun2socks и AmneziaWG. `null` допустим, выдуманная или устаревшая сеть — нет.
- Логи: существующий `AppLog.i` с префиксом `[HANDOVER]`; только reason/event codes, числовые метки/длительности, transport, validated, attempt, generation. Без SSID/BSSID/IP/MAC/ключей/URI/payload ошибок.

## Constitution Check (до реализации)

- Пользователь управляет запуском/остановкой: автоматика только поддерживает уже запущенный видимый сервис; STOP/отзыв согласия отменяет всё. **PASS**.
- Один APK для телефона/TV: новых flavor/dependency/permission нет; на API24–30 новый код просто не активирует наблюдение. **PASS**.
- Протоколы/ядро не переписываются: переиспользуется существующее пересоздание сеанса; Xray Go, Rust, Hysteria2 и AWG идут через те же точки. **PASS**.
- Секреты и персональные данные: логи только с обезличенными кодами и метриками. **PASS**.
- Проверка: быстрые детерминированные JVM-тесты для логики + реальное устройство для платформенного callback, реального перехода и протоколов; отсутствие непроверенных заявлений фиксируется явно. **PASS**.
- После дизайна нарушений нет. Gate проходит, неизвестных NEEDS CLARIFICATION нет: параметры 300 мс / 1, 2, 4 с / 4 попытки всего / API31+ / отсутствие UI‑изменений зафиксированы в spec и research.

## Project Structure

### Новые файлы

`app/src/main/java/com/xrayclient/app/service/NetworkHandoverCoordinator.kt` — чистые типы и FSM, без импортов Android:

- `enum class PhysicalTransport { WIFI, CELLULAR, ETHERNET, OTHER_PHYSICAL }`;
- `data class PhysicalNetwork(val token: Long, val transports: Set<PhysicalTransport>, val hasInternet: Boolean, val validated: Boolean)`, `val usable get() = hasInternet && transports.isNotEmpty()`;
- `data class NetworkSnapshot(val selected: PhysicalNetwork?)`;
- `enum class AttemptOutcome { SUCCEEDED, FAILED, CANCELLED }`;
- `sealed interface HandoverCommand`: `StartAutomatic(sessionId, requestId, targetToken, attempt)`, `CancelActive(sessionId, requestId, reason)`, `Schedule(sessionId, timerId, dueAtMs)`, `CancelTimer(sessionId)`, `FinalFailure(sessionId)`; и `data class Applied(val commands: List<HandoverCommand>)` либо эквивалентный возврат списка команд;
- команды — данные, без Android side effects. `requestId`, `sessionId`, `timerId` монотонны и проверяются вызывающей стороной/координатором.

Методы координатора (реализуются по историям; имена можно уточнить при сохранении семантики и тестируемости):

- `beginUserSession(sessionId: Long, nowMs: Long, selected: PhysicalNetwork?, resetBudget: Boolean = true): List<HandoverCommand>` — новая явная сессия; baseline = текущая пригодная выбранная сеть; при `resetBudget=false` внутренний успех/повтор не являются пользовательским стартом;
- `onSnapshot(sessionId: Long, nowMs: Long, snapshot: NetworkSnapshot?): List<HandoverCommand>`;
- `onTimer(sessionId: Long, timerId: Long, nowMs: Long): List<HandoverCommand>`;
- `onAttemptFinished(sessionId: Long, requestId: Long, outcome: AttemptOutcome, nowMs: Long): List<HandoverCommand>`;
- `onTunnelEstablishedExternally(sessionId: Long, nowMs: Long, selected: PhysicalNetwork?): List<HandoverCommand>` — watchdog/manual path сообщает фактический baseline без запуска лишнего восстановления;
- `endSession(sessionId: Long): List<HandoverCommand>`;
- `val isRecoveryInProgress: Boolean` — истина в `Debouncing/InFlight/Backoff`, используется watchdog; `val failedAttempts: Int`, `val baselineToken: Long?`, `val targetToken: Long?` — только для тестов/логов.

`app/src/main/java/com/xrayclient/app/service/NetworkHandoverMonitor.kt` — Android‑адаптер:

- `start(listener: (NetworkSnapshot?) -> Unit): Boolean`, `stop()`, `networkFor(token: Long): Network?`, `isRunning: Boolean`;
- при `Build.VERSION.SDK_INT < 31` — no-op, не регистрирует callback;
- на API31+ регистрирует `registerBestMatchingNetworkCallback` с request `INTERNET` + `NOT_VPN` и `Handler(mainLooper)`; `onAvailable`/`onCapabilitiesChanged` публикуют выбранную сеть, `onLost` — `selected=null`;
- монитор сам присваивает стабильный монотонный `token: Long` для платформенного `Network` (в пределах `start..stop`) и хранит соответствие token ↔ Network только в памяти; после `stop` старые callback'и не публикуются;
- `mapCapabilities(NetworkCapabilities)` или эквивалентная чистая функция отбрасывает VPN: транспорт `VPN` и отсутствие `NOT_VPN` → не физическая сеть; преобразует WIFI/CELLULAR/ETHERNET, прочие не‑VPN транспорты в `OTHER_PHYSICAL`; переносит `hasCapability(INTERNET)` и `hasCapability(VALIDATED)`. Монитор не решает, когда перезапускать туннель.

`app/src/test/java/com/xrayclient/app/service/NetworkHandoverCoordinatorTest.kt` — JUnit4 без Android/Robolectric/coroutines-test; фиктивные часы, прямое управление snapshot/timer/outcome. Вспомогательные `physical(...)`, `snapshot(...)`, `commands(...)` локальны в тесте.

### Изменяемые файлы

`app/src/main/java/com/xrayclient/app/service/ProxyService.kt` — единственная точка интеграции сервиса. Переиспользовать `generation`, `session` mutex, `connectJob/statsJob`, `startSession`, `restartLastSession`, `releaseTunnel`, `onStartCommand`, `onRevoke`, `onDestroy`, `stopTunnel`, `statsLoop`, Xray и AWG connect/catch. Не переносить бизнес-логику в UI, не создавать новый сервис/менеджер/провайдер и не дублировать очистку ресурсов.

## State Model and Commands

Состояния только в памяти: `Idle(baseline?)`, `Debouncing(target, deadline, timerId)`, `InFlight(target, requestId, attempt)`, `Backoff(target, deadline, timerId)`, `WaitingForReplacement` (baseline известен, пригодной отличной сети нет), `Exhausted`. Поля минимума: baseline токен, target, текущий requestId, счётчик неудачных авто-попыток 0..4, признак активной пользовательской сессии.

- **Baseline**: при явном старте — текущая `selected`‑сеть, если она usable, иначе первый впоследствии увиденный usable‑кандидат принимается как baseline без перезапуска. При успешном обычном/ручном/watchdog‑сеансе baseline обновляется на фактическую текущую сеть. Внутренний авто‑запуск baseline не меняет до успеха.
- **Кандидат**: `selected?.usable == true`, target token ≠ baseline token. `validated=false` допустим. Новая сеть с другим token устанавливает target и deadline `nowMs+300`; повтор событий того же target с любыми изменениями capabilities (включая validated) сбрасывают debounce только если target изменился/изменился usability, а не каждое обновление сигнала. Для debounce значимы только token цели и её пригодность (`usable`); изменение validated/сигнала/DNS у той же уже пригодной цели не перезапускает туннель и не продлевает окно. Пропажа/непригодность target → `CancelTimer`, `WaitingForReplacement`, baseline и счётчик сохранить. Возврат исходного baseline → timer отменить, `Idle`. Пропажа Wi‑Fi сама по себе не старт.
- **Debounce**: только актуальный `timerId` и `nowMs >= deadline` переводят в `InFlight` и выдают один `StartAutomatic(sessionId, requestId, targetToken, attempt=failedAttempts)`. Повторный/ранний/старый timer — no-op. Перед стартом перепроверить target на актуальность.
- **Исполнение**: `StartAutomatic` означает «новая попытка по существующему контролируемому пути»: сервис увеличивает `generation`, отменяет старые jobs и пересоздаёт ядро/TUN. Координатор различает requestId попытки и логический sessionId пользователя. Пока попытка в полёте, второго StartAutomatic нет. Если выбран другой usable target, выдать `CancelActive` для старого requestId, инвалидировать его результат и после нового debounce 300 мс стартовать новую попытку без инкремента неудач за отменённый запрос; это не новый пользовательский сеанс. Отмена должна прервать ожидание старого connect, а не дать ему установить CONNECTED для устаревшего target.
- **Успех**: принимается только `SUCCEEDED` актуального requestId в `InFlight` для актуального target. Обновить baseline=target, failedAttempts=0, target=null, состояние Idle. `SUCCEEDED`/`FAILED`/`CANCELLED` старого или неизвестного requestId — no-op.
- **Ошибка**: `FAILED` актуального requestId увеличивает failedAttempts. При значении <4 и всё ещё usable target — Backoff с deadline `nowMs + (1000L shl (failedAttempts-1))`: после первой ошибки 1 с, после второй 2 с, после третьей 4 с. Число StartAutomatic: первая (attempt=0), затем не более трёх retry (attempt=1,2,3). При failedAttempts=4 — Exhausted и `FinalFailure`; больше таймеров и попыток нет. Промежуточная ошибка не приводит к окончательному ERROR/stopSelf сервиса.
- **Backoff**: только актуальный timer запускает следующую попытку при usable target. Пропажа/непригодность кандидата отменяет таймер, не тратит и не сбрасывает бюджет; после возвращения той же сети нужен новый handover и debounce 300 мс, счётчик сохраняется. Смена target на другой usable во время Backoff/InFlight также требует 300 мс; счётчик не сбрасывается, кроме успеха/явного нового пользовательского старта. При достигнутом Exhausted автоматики нет.
- **Остановка/ручной старт**: `endSession` отменяет таймер и активный request, инвалидирует их, новых команд StartAutomatic не создаёт. Новый `beginUserSession` заменяет sessionId, сбрасывает бюджет и baseline по актуальной сети и делает старые результаты/таймеры недействительными. Watchdog‑старт не сбрасывает автоматику как пользовательский, но после его CONNECTED внешний baseline обновляется.

## Android Integration — ProxyService

1. `onCreate`: создать монитор/координатор и `Handler(mainLooper)`; никакой регистрации сети, пока нет явного пользовательского сеанса. `onDestroy`: снять callback, `removeCallbacksAndMessages(handoverToken)` токеном Handler, отменить/завершить координатор, затем существующая очистка.
2. `onStartCommand`: для `ACTION_START` и `ACTION_RECONNECT` начать новую пользовательскую session (новый sessionId, явный сброс бюджета), запустить монитор API31+. `ACTION_PING`/неизвестные без изменений. Ни `onCreate`, ни сетевой callback не вызывают startService/startForeground.
3. `startSession`: помнить последнюю запрошенную тройку `(serverId, providerId, group)` для авто‑восстановления. Причина запуска различает пользовательский старт/reconnect, watchdog и автоматическую попытку. Авто‑путь передаёт сохранённую тройку без выбора другого сервера/группы и без `saveLastServerId`/иных пользовательских записей. Существующие настройки ядра/порта/протокола, `ensureForeground`, очистка/создание TUN переиспользуются без изменений семантики.
4. Все входы сети приходят основным Looper через монитор. Изменения из корутин/других потоков передавать в координатор с его внутренней синхронизацией, команды с Android эффектами применять на main Looper. Координатор выдаёт Scheduled deadline; рантайм хранит активный Runnable с sessionId/timerId, при CancelTimer/Timer замены/endSession удаляет его; устаревший Runnable безвреден. `nowMs=SystemClock.elapsedRealtime()`.
5. При выполнении StartAutomatic: проверить generation/request/session/пользовательскую активность; отменить предыдущий connectJob, освободить старый TUN/движок и запустить новое поколение тем же путём. НЕ вызывать ручной `ACTION_RECONNECT` broadcast, не сбрасывать выбранные preference/UI, не менять счётчики watchdog.
6. Результат попытки сообщать в координатор и после `connectJob`-и scope потока проверять актуальность generation/request. Применить итоговый runtime status только если поколение актуально. При `CancelActive`/новом сетевом target инвалидировать старый request и отменить его connectJob; даже если старый establish успел вернуться, он не может перевести UI в CONNECTED поверх нового поколения и должен освободить свои ресурсы. Для ошибок auto‑попытки: промежуточные FAILED → координатор планирует Backoff, сервис остаётся foreground/CONNECTING, старый TUN освобождён; только `FinalFailure` → RuntimeStatus ERROR, понятный error, уведомление и stopSelf. Обычный ручной/watchdog catch сохраняет прежнее поведение. Catch должен охватывать оба пути, Xray (Go/Rust/Hysteria2) и AWG, сохраняя CancellationException без ошибочного FAILED.
7. Watchdog в `statsLoop`: условие запуска `enabled && CONNECTED && !coordinator.isRecoveryInProgress`. Во время Debouncing/InFlight/Backoff watchdog не начинает конкурирующий restart. Автоматические попытки не увеличивают watchdog counters. После принятого успеха handover сбросить существующие watchdog counters/exhausted как для новой сети; обычный внешний watchdog‑CONNECTED сообщает baseline. Ручные действия по-прежнему сбрасывают watchdog counters существующим кодом.
8. `stopTunnel` (STOP/onRevoke), окончательная ошибка и `onDestroy` → `endSession` + снятие callback + удаление Runnable. Само `releaseTunnel` не должно принимать исключение за сетевую ошибку и планировать повтор. Порядок с существующим `generation++` и `session.withLock` должен гарантировать отсутствие StartAutomatic после STOP/onRevoke/onDestroy.

## Upstream Network Binding

`NetworkHandoverMonitor.networkFor(token)` возвращает живой платформенный `Network` только для текущего выбранного токена; после onLost/stop — null. Для каждого успешного установления TUN (обе ветки Xray и AWG) применять выбранную фактическую сеть к Builder до establish и/или единым helper после establish для `VpnService.setUnderlyingNetworks`; обязательный результат — getter/логи и фактическая привязка новой сессии, а не только лог. Не хардкодить Wi‑Fi/SIM и не синтезировать Network. Во время active VPN callback'и собственного VPN отфильтрованы и сеть не считается кандидатом. При потере выбранной сети очистить underlying (`setUnderlyingNetworks(null)`), не сохранять отозванный handle; новую привязку строить только с новым поколением. Не менять транспортную реализацию Xray/AWG.

## Concurrency and Failure Invariants

- Не более одного активного connectJob/автопопытки; ручной старт/STOP всегда сильнее; новый сетевой target отменяет старые таймеры/запрос. Ресурсы старой попытки освобождаются идемпотентным `releaseTunnel`. Не вызывать `startSession` под удерживаемым `session` mutex вне существующего контракта.
- `SUCCEEDED` для уже отменённого/заменённого requestId не обновляет baseline, не сбрасывает бюджет и не меняет UI. Его catch/cleanup не планирует retry для нового поколения.
- Budget считает только ошибки актуальных попыток. Отмена из-за новой сети сама по себе бюджет не меняет; пропажа сети не превращается в FAILED/retry. Поэтому три повтора после первой ошибки действительно максимум, а цикл ошибок конечен и заканчивается ERROR.
- Автоматика не включает VPN при исходно выключенном сервисе: до `beginUserSession` все сетевые события игнорируются/монитор не зарегистрирован. После STOP тихий callback или pending timer не воскрешает сервис.

## Verification Strategy

- JVM unit tests для state machine покрывают все acceptance/edge сценарии и границы времени; Android API mock/Robolectric не добавлять. Монитор проверяется компиляцией API31+ и ручным сценарием на устройстве; чистая часть фильтрации VPN может быть вынесена в небольшой internal mapper и проверена JUnit без framework.
- Полная регрессия `:app:testDebugUnitTest` и компиляция `:app:compileDebugAndroidTestKotlin`; новые instrumentation-тесты не требуются. Инструкции команд и ручной матрицы — quickstart.md.
- Реальное устройство: Android16 из проекта, adb по актуальному LAN‑адресу; измерить переход с выключенным watchdog, проверить STOP/ручной контроль, повторы/ошибку в контролируемом профиле, доступные Xray Go/Rust/Hysteria2/AWG. Сохранить измеренные монотонные метки/наблюдения, не обещать универсальную задержку и перечислить непроверенные сочетания.

## Delivery Order (MVP → полный объём)

1. P1 US1: после базовых типов и монитора автоматическое восстановление на один стабильный переход, даже при выключенном watchdog; сначала JVM tests red→green, затем телефонный сценарий.
2. P2 US2: отмена/дедупликация/иерархия ручного управления и изоляция от собственного VPN; тесты дополняются до интеграции side effects, затем реальный STOP.
3. P3 US3: повторы 1/2/4 с и исчерпание, новые цели в процессе, watchdog coexistence; только после стабильности P1/P2.
4. Polish: обезличенные `[HANDOVER]` логи, статическая проверка diff, полная регрессия и фактическая device‑матрица. Никаких коммитов, push или версии релиза в рамках реализации без отдельного запроса.
