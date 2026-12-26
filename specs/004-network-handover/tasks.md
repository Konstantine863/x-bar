# Tasks: Network Handover

**Feature**: восстановление туннеля при переходе Wi‑Fi → SIM

**Input**: [spec.md](./spec.md), [plan.md](./plan.md), [research.md](./research.md), [quickstart.md](./quickstart.md)

**Tests**: JUnit4-тесты state machine предусмотрены требованиями (детерминированная проверка переходов, отмен и повторов); Android instrumentation suite не расширяется, платформенная интеграция проверяется на устройстве по quickstart. Новые тестовые зависимости не добавляются.

**Организация**: задачи по user stories P1 → P2 → P3. Ниже `[P]` означает независимый файл и отсутствие незавершённых зависимостей; в этой реализации все задачи идут последовательно, потому что production-интеграция сосредоточена в одном `ProxyService.kt`, а тесты историй дополняют один `NetworkHandoverCoordinatorTest.kt`. Это не уменьшает возможности независимой приёмки каждой истории.

## Phase 1: Setup (shared baseline)

**Purpose**: убедиться, что начинаем с чистой рабочей ветки и работоспособного окружения, не смешивая посторонние изменения.

- [ ] T001 Проверить окружение и исходное состояние: в `C:\X-BAR-net-handover` выполнить команды из `specs/004-network-handover/quickstart.md` (ASCII SDK/cache, исходный `:app:testDebugUnitTest`, `:app:compileDebugAndroidTestKotlin`, `git diff --check`), зафиксировать исходные результаты; не менять исходники и не трогать основной `C:\X-BAR` с чужими изменениями.

## Phase 2: Foundational (blocking prerequisites)

**Purpose**: общий чистый контракт и платформенный наблюдатель, без которых истории не начать.

- [ ] T002 Создать `app/src/main/java/com/xrayclient/app/service/NetworkHandoverCoordinator.kt` с чистыми Kotlin-типами из `specs/004-network-handover/plan.md` (`PhysicalTransport`, `PhysicalNetwork.token/transports/hasInternet/validated` и вычисляемым `usable`, `NetworkSnapshot.selected`, `AttemptOutcome`) и командами `HandoverCommand` (`StartAutomatic`, `CancelActive`, `Schedule`, `CancelTimer`, `FinalFailure`); объявить синхронизируемые методы координатора с пустыми заглушками, компилируемыми без Android imports, без логики переходов и без изменения других файлов.
- [ ] T003 Реализовать `app/src/main/java/com/xrayclient/app/service/NetworkHandoverMonitor.kt` по контракту плана: no-op до API31; на API31+ `registerBestMatchingNetworkCallback` с `INTERNET`+`NOT_VPN` на `Handler(mainLooper)`, фильтр VPN, нормализация транспортов и флагов; стабильные монотонные токены в памяти и `networkFor(token)` только для живой выбранной сети; `onLost` публикует отсутствие выбранной сети; `stop()` снимает callback и инвалидирует старые события. Не запускать сервис, не менять разрешения/manifest и не добавлять зависимостей.

**Checkpoint**: чистые типы и адаптер компилируются; любую историю можно тестировать через JVM state machine без Android.

---

## Phase 3: User Story 1 — Автоматическое восстановление Wi‑Fi → SIM (P1) 🎯 MVP

**Goal**: после выбора Android пригодной не‑VPN SIM один раз автоматически пересоздать уже включённый пользователем туннель, сохранив выбор сервера/группы/настроек и не требуя watchdog.

**Independent Test**: JVM: baseline Wi‑Fi, пропажа и появление пригодной SIM без VALIDATED → один Start на +300 мс, затем успех возвращает baseline на SIM. На телефоне: S1 quickstart при выключенном watchdog без ручных действий даёт CONNECTED.

### Tests for US1 — сначала написать и увидеть red

- [ ] T004 [US1] Добавить в `app/src/test/java/com/xrayclient/app/service/NetworkHandoverCoordinatorTest.kt` первые JUnit4-тесты US1 с фиктивными часами и fixture-хелперами для normalized networks/snapshots: при отсутствии baseline первый usable становится baseline без команды Start; Wi‑Fi baseline без отличной пригодной цели не перезапускается; выбранная отличная SIM с `hasInternet=true` и непустым физическим транспортом даёт ровно один `StartAutomatic(sessionId, requestId, targetToken, attempt=0)` на границе 300 мс и ничего раньше; `validated=false` не блокирует; `hasInternet=false`/пустой транспорт не кандидат. Запустить target-тест и зафиксировать ожидаемый red до реализации T005.

### Implementation for US1

- [ ] T005 [US1] В `app/src/main/java/com/xrayclient/app/service/NetworkHandoverCoordinator.kt` реализовать baseline и первый переход по `plan.md` «State Model»: `beginUserSession` принимает текущую usable‑сеть как baseline иначе первый usable; `onSnapshot` отслеживает только выбранную систему сеть и отличный token от baseline; значимый кандидат запускает/продлевает debounce 300 мс, а обновление validated/метаданных уже пригодной цели того же token срок не продлевает; переход в `InFlight` выдаёт один StartAutomatic с монотонным requestId и attempt=0, повторный/ранний/старый timer безвреден; кандидат обязан быть usable, VALIDATED не обязателен. Довести T004 до green.
- [ ] T006 [US1] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` добавить только необходимую обвязку: `Handler(mainLooper)` с токеном, `NetworkHandoverMonitor`, координатор и монотонный id логической сессии; начать наблюдение и `beginUserSession` для явных `ACTION_START` и `ACTION_RECONNECT`, не активировать его в `onCreate`; прокинуть нормализованные snapshot с main Looper в `onSnapshot`, выполнить команды `Schedule`/`CancelTimer` через один актуальный Runnable с проверкой sessionId/timerId и `SystemClock.elapsedRealtime()`; на `onDestroy` снять callback, удалить Runnable и завершить координатор. Сохранить существующие foreground/очистку и не запускать сервис из callback. Зависит от T003, T005.
- [ ] T007 [US1] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` реализовать исполнение `StartAutomatic` для US1: запоминать последнюю запрошенную пользователем тройку `(serverId, providerId, group)` и причину запуска; автоматически пересоздать ядро/TUN через контролируемый путь `startSession`/`releaseTunnel`/`session` без пользовательского broadcast, не менять выбор и не вызывать `saveLastServerId`/запись пользовательских настроек; передать ту же тройку и настройки ядра. Сообщать `onAttemptFinished(..., SUCCEEDED)` только реально установившемуся актуальному requestId, проверяя его generation/активность после establish; оба успешных пути инициализации Xray и AWG должны получать одинаковый результат. Доставить `RuntimeStatus` CONNECTED только для актуального поколения. Зависит от T006.
- [ ] T008 [US1] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` добавить единый helper выбора физического upstream по текущему токену монитора и применить в обеих ветках установления VPN — Xray/tun2socks и AmneziaWG — через Builder/`VpnService.setUnderlyingNetworks` с реальным живым `Network`; при отсутствии/потере сети передавать null и не использовать отозванный handle или выдуманную сеть. Не менять реализацию самих протоколов/ядра; не добавлять UI или настройку. Зависит от T003, T007.
- [ ] T009 [US1] Проверить MVP US1 изолированно: target JUnit‑тест из T004 зелёный; пройти `quickstart.md` S1 на реальном телефоне Android16 при выключенном watchdog (Wi‑Fi → SIM без ручных действий), записать фактические монотонные метки `[HANDOVER]`/существующих lifecycle logs, подтвердить CONNECTED и сохранение выбора; проверить, что без пользовательского запуска VPN сетевые события не создают туннель. Зафиксировать результат и не заявлять непроверенные задержки. Зависит от T005–T008.

**Checkpoint MVP**: один стабильный переход Wi‑Fi → пригодная SIM автоматически восстанавливает уже включённый туннель; STOP/сетевые гонки и повторы ещё дорабатываются в US2/US3 и не считаются принятыми.

---

## Phase 4: User Story 2 — Не переподключать лишний раз и уважать управление пользователем (P2)

**Goal**: не рвать туннель на шум тех же сетевых возможностей, исключить собственный VPN, отменять устаревшие таймеры/запросы при STOP/ручном действии/новой цели.

**Independent Test**: JVM: шум baseline/метаданных без Start, пропажа кандидата отменяет таймер, `endSession` и новый пользовательский старт инвалидируют старые request/timer, stale outcomes не меняют состояние, CancelActive при новом target. Телефон: S3 quickstart — STOP не воскрешает VPN, ручной reconnect сильнее авто, старый результат не меняет сервер.

### Tests for US2 — сначала red

- [ ] T010 [US2] Дополнить `app/src/test/java/com/xrayclient/app/service/NetworkHandoverCoordinatorTest.kt` сценариями US2: обновление capabilities/metadata или validated той же уже пригодной baseline/цели не создаёт переход и не продлевает окно; серия реальных изменений target/пригодности копит одно окно 300 мс и один Start; исчезновение/непригодность/равенство baseline отменяют timer; `endSession` и новый `beginUserSession` отменяют timer/запрос, увеличивают идентичности и не дают Start после STOP; старый/неизвестный requestId для SUCCEEDED/FAILED/CANCELLED — no-op, включая stale успех после нового ручного старта; новая пригодная цель во время InFlight возвращает `CancelActive` для старого request, не считается ошибкой/не увеличивает счётчик, затем стартует после нового debounce; повторный старый timer безвреден. Убедиться в red на непокрытых переходах до T011.

### Implementation for US2

- [ ] T011 [US2] В `app/src/main/java/com/xrayclient/app/service/NetworkHandoverCoordinator.kt` реализовать переходы T010: сравнивать идентичность цели и пригодность, а не шум метаданных; корректно отменять timer/переходить в ожидание; поддерживать `InFlight` при смене цели с инвалидацией старого request/`CancelActive`, затем новым debounce без ошибки для отменённого; проверять sessionId/requestId/timerId, `endSession`/новый пользовательский старт полностью очищают/заменяют состояние и бюджет; stale outcome никогда не обновляет baseline/счётчик/state. Зависит от T005, T010.
- [ ] T012 [US2] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` применить `CancelActive` и проверку requestId/generation: отменить/инвалидировать старый connectJob, при необходимости освободить его ресурсы идемпотентно, не принять его поздний успех/ошибку за актуальный CONNECTED/FAILED и не запустить для него retry; новая выбранная цель становится единственной актуальной после debounce. Ручной reconnect/выбор сервера всегда создаёт новую пользовательскую сессию и не позволяет старой автопопытке изменить выбор. Зависит от T007, T011.
- [ ] T013 [US2] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` связать прекращение наблюдения с STOP, `onRevoke`, окончательной остановкой/ошибкой и `onDestroy`: централизованно вызывать `endSession`, удалять timer Runnable, снимать NetworkCallback; при явном STOP/отзыве согласия и ручном новом старте предусмотреть повторную корректную регистрацию только на явный старт; игнорировать snapshot без активной пользовательской сессии. Существующая очистка `generation`/`session`/`releaseTunnel` сохраняется, late callback или CancellationException не считаются сетевой ошибкой и не планируют запуск. Не ломать ручной reconnect, watchdog и сценарий повторного включения пользователем. Зависит от T006, T012.
- [ ] T014 [US2] Проверить US2: JVM‑тесты T010 зелёные; повторно прогнать US1; на устройстве пройти `quickstart.md` S3 — явный STOP/отзыв при активном ожидании и после смены сети не запускает VPN, ручной reconnect/сервер сохраняет приоритет, поздний результат не перетирает состояние. Зависит от T011–T013.

**Checkpoint US2**: шум сети не создаёт лишних переподключений; пользовательские STOP/reconnect всегда побеждают, старые операции не оставляют callback/Runnable или поздних side effects.

---

## Phase 5: User Story 3 — Повторы и повторные переходы во время восстановления (P3)

**Goal**: ограниченно повторить неудачные автопопытки 1/2/4 с, не бесконечить, корректно обработать пропажу/новую цель и сосуществование watchdog.

**Independent Test**: JVM: четыре ошибки дают Start attempt=0..3 с паузами 1/2/4 с и FinalFailure на четвёртой; пропажа не тратит/сбрасывает бюджет, успех/ручной старт сбрасывает; watchdog predicate истинен в активных фазах; телефон S4 — ограниченные повторы/финальный ERROR на контролируемом сбое и S1 для каждого доступного протокола.

### Tests for US3 — сначала red

- [ ] T015 [US3] Дополнить `app/src/test/java/com/xrayclient/app/service/NetworkHandoverCoordinatorTest.kt` сценариями US3: FAILED актуального requestId увеличивает счётчик и при usable target планирует Backoff; точные границы 1000, 2000, 4000 мс и ровно 3 retry attempt=1/2/3 после initial attempt=0; четвёртая неудачная попытка → `FinalFailure`, Exhausted и никаких будущих Start/timer; пропажа/непригодность во время Backoff/InFlight не тратит/не сбрасывает бюджет и отменяет timer, возврат требует нового 300-мс перехода с сохранённым счётчиком; другая usable цель во время Backoff/InFlight побеждает после debounce, не сбрасывает счётчик; SUCCEEDED актуального сбрасывает счётчик и ставит baseline=target, внешний watchdog CONNECTED обновляет baseline без сброса бюджета автоматики; `isRecoveryInProgress` истинен для Debouncing/InFlight/Backoff и ложен в ожидании/Idle/Exhausted/после endSession; CANCELLED/устаревшая ошибка счётчик не меняют. До T016 зафиксировать red.

### Implementation for US3

- [ ] T016 [US3] В `app/src/main/java/com/xrayclient/app/service/NetworkHandoverCoordinator.kt` реализовать конечный бюджет и повторы T015: счётчик только актуальных FAILED 0..4; Backoff deadline `nowMs + (1000L shl (failedAttempts-1))`, StartAutomatic attempt=failedAttempts; на попытке попытка исчерпания (failedAttempts=4) выдавать FinalFailure один раз и не планировать больше ничего; отмена из-за новой цели ошибку не засчитывает; пропажа/возврат и внешний успех/ручной сброс — точно по плану; предоставить watchdog predicate и обновление baseline без побочных Android действий. Довести T015 до green и сохранить US1/US2 зелёными. Зависит от T011, T015.
- [ ] T017 [US3] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` интегрировать ошибки авто‑восстановления для обоих путей Xray (Go/Rust/Hysteria2) и AWG с сохранением существующего ручного поведения: промежуточный FAILED актуального auto request освобождает ресурсы попытки, переводит/удерживает сервис в foreground/CONNECTING без окончательного уведомления ERROR и без stopSelf, передаёт FAILED координатору для Backoff; `FinalFailure` → RuntimeStatus ERROR с понятной ошибкой, уведомление и существующая штатная остановка; stale ошибка/отмена игнорируется и не планирует retry; CancellationException не является FAILED. После освобождения старого TUN новая попытка обязана снова пройти полный establish, не переиспользовать ошибку прошлого generation. Зависит от T012, T016.
- [ ] T018 [US3] В `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` согласовать watchdog с handover: в `statsLoop` разрешать существующий watchdog‑restart только при `enabled && CONNECTED && !coordinator.isRecoveryInProgress`, чтобы Debouncing/InFlight/Backoff не давали два конкурирующих restart; автоматические попытки не увеличивают/не сбрасывают его counters; после принятого успеха автоматики сбросить watchdog counters/exhausted как для новой сети и сообщить фактический baseline. Watchdog остаётся включённым независимо от handover и может быть отдельным fallback в ожидании отсутствующей замены; не менять его обычную семантику/порог 30 с вне описанного. Зависит от T016, T017.
- [ ] T019 [US3] Проверить US3: JVM target suite зелёный с точными задержками/лимитом/сбросом; на телефоне пройти `quickstart.md` S4 в контролируемом тестовом профиле (если реальный сбой управляем) — не более 4 START, интервалы≈1/2/4 с, промежуточно CONNECTING, после последней ошибки ERROR и сервис остановлен, новых запусков нет; при недоступности реального retry‑воспроизведения явно пометить его только unit‑проверенным. Восстановить профиль/сеть. Зависит от T016–T018.

**Checkpoint US3**: восстановление конечно, предсказуемо и не спорит с watchdog; неудачи не создают бесконечный цикл.

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: наблюдаемость без утечки данных, полная регрессия, аудит границ и честная матрица устройства.

- [ ] T020 Добавить в `app/src/main/java/com/xrayclient/app/service/ProxyService.kt` (при необходимости reason codes возвращать из `app/src/main/java/com/xrayclient/app/service/NetworkHandoverCoordinator.kt`) структурированные обезличенные `AppLog.i` события `[HANDOVER]` на всех ключевых точках: baseline/потеря/выбранный target, debounce schedule/cancel, START (attempt, reason, transport, validated, generation), фактический CONNECTED/FAILED, retry/exhausted, STOP/revoke/destroy; использовать монотонные числовые `elapsedRealtime`/длительности и opaque token, не логировать SSID/BSSID/IP/MAC/ключи/URI/сырой текст исключений. Не дублировать логи в каждом протоколе — точки общие для Xray/AWG. Зависит от T018.
- [ ] T021 Выполнить полную машинную проверку из `specs/004-network-handover/quickstart.md`: `:app:testDebugUnitTest` (весь набор, не только новые тесты), `:app:compileDebugAndroidTestKotlin`, `git diff --check`; разобрать причины любых падений, не ослабляя тесты. Зафиксировать числа пройденных/упавших/пропущенных тестов и факт сборки. Зависит от T020.
- [ ] T022 Провести итоговый аудит diff X-BAR в `C:\X-BAR-net-handover` по `specs/004-network-handover/plan.md` и конституции: изменены только разрешённые файлы coordinator/monitor/tests/минимальные участки `ProxyService.kt` плюс документы спецификации; нет новых permissions/dependencies/UI/настроек/DataStore keys/сетевых экранов, нет bump версии, коммита/push/релизных действий; секреты не попадают в `[HANDOVER]`; ручной reconnect/watchdog/Go/Rust/Hysteria2/AWG не сломаны статически; основной `C:\X-BAR` и другие worktree не изменены. Зависит от T021.
- [ ] T023 Провести приёмочную матрицу на реальном телефоне по `specs/004-network-handover/quickstart.md`: выполнить S2 (потеря без замены/возврат baseline), повторить S1 и проверить ручные STOP/отзыв/приоритет из S3 уже после окончательной сборки; исправить обнаруженные регрессии в соответствующих файлах и повторить затронутые машинные и телефонные проверки. Зависит от T022.
- [ ] T024 Проверить автоматическое восстановление Wi‑Fi → SIM на реальном телефоне для каждого доступного сочетания Xray Go, Xray Rust, Hysteria2 и AmneziaWG по `specs/004-network-handover/quickstart.md`: фиксировать backend/протокол, фактический START/CONNECTED, прохождение реального трафика и сохранение выбранного сервера; при невозможности проверить сочетание явно пометить NOT TESTED (не PASS). При найденном дефекте — исправить в соответствующем production‑файле и повторить регрессию; не ослаблять критерии и не заявлять универсальную задержку по одному замеру. Зависит от T022.
- [ ] T025 Подготовить итоговый отчёт реализации по `specs/004-network-handover/quickstart.md`: отдельно перечислить машинные результаты, реальные пройденные сценарии с фактическими метками/длительностями, PASS/FAIL/NOT TESTED по протоколам и непроверенные условия; проверить, что рабочее дерево содержит только планируемые изменения, исходники/настройки пользователя не загрязнены тестовыми профилями. Ничего не коммитить/публиковать/релизить без отдельного запроса. Зависит от T021–T024.

---

## Dependencies & Execution Order

```text
T001 → T002 → T003                         (общее основание)
T002 → T004 → T005 → T006 → T007 → T008 → T009 (US1 / MVP)
T005, T006, T007 → T010 → T011 → T012 → T013 → T014 (US2)
T011, T012 → T015 → T016 → T017 → T018 → T019 (US3)
T018 → T020 → T021 → T022 → T023 → T024 → T025 (Polish)
```

- **Setup/Foundational**: T001 обязателен до любых изменений; T002 и T003 блокируют все истории. T003 зависит от типов T002; параллельно T002/T003 не идут из‑за общего контракта. После T002 можно параллельно готовить T003 (monitor) и T004 (red tests), но T004 остаётся в фазе US1 и интеграция ждёт T003.
- **US1 (MVP)**: T004 (red) → T005 (green) → T006 → T007 → T008 → T009. US1 самодостаточен для положительного перехода; не выдавать MVP за защиту от гонок/повторов до следующих фаз.
- **US2**: T010 (red) → T011 → T012 → T013 → T014. T011 зависит от T005/T010; T012 от T007/T011; T013 от T006/T012. US1 должен быть завершён до расширения тех же файлов.
- **US3**: T015 (red) → T016 → T017 → T018 → T019. T016 зависит от T011/T015; T017 от T012/T016; T018 от T016/T017. US2‑инварианты обязательны до подключения повторов.
- **Polish**: T020 → T021 → T022 → T023 → T024 → T025; device‑проверки T023/T024 после финального кода и машинных ворот T021. Если T023/T024 выявили дефект — исправить и вернуть затронутые проверки, затем T025.

### Within Each Story

Тест истории пишется и краснеет до реализации. Production‑поведение реализуется в чистом координаторе с быстрым JUnit фидбеком, затем подключается в Android service. Все изменения `ProxyService.kt` последовательны (один файл), даже если задачи относятся к разным инвариантам. Никаких `[P]` в списке нет: независимых пар с полностью готовыми предпосылками и разными write‑файлами не осталось; теоретически T003 и авторство red‑тестов T004 можно совмещать до интеграции.

## Independent Test Criteria by Story

| Story | Изолированная приёмка | Что не доказывается этой историей |
|---|---|---|
| US1 P1 🎯 MVP | T004: baseline/цель/debounce 300 мс/один Start/validated не блокирует. T009: реальный телефон, watchdog off, Wi‑Fi→SIM→CONNECTED, сервер сохранён. | Отмена поздних callback/STOP, повторы при ошибках. |
| US2 P2 | T010: шум не создаёт Start, пропажа отменяет, stale результаты/новая цель/ручной приоритет и endSession очищают. T014: реальный STOP не воскрешает VPN, ручной reconnect сильнее. | Число/тайминги повторов после FAILED. |
| US3 P3 | T015: 1/2/4 с, максимум 3 retry после initial, FinalFailure, сохранение бюджета/сброс, watchdog predicate. T019: контролируемый реальный сбой либо явная пометка непроверенного. | Площадь покрытия всех протоколов — отдельно T024. |

## Parallel Opportunities

- Mechanical `[P]` отсутствуют намеренно: чистый контракт T002 предшествует monitor и tests; обе платформенные интеграции в единственном `ProxyService.kt`; тесты историй дополняют один файл.
- Один разработчик идёт строго T001→T025. При наличии второго исполнителя после T002 он может параллельно делать T003 (отдельный monitor) и готовить T004 (отдельный test‑файл); объединять результаты нужно до T005/T006. Позже независимо писать device‑сценарии нельзя, пока нет сборки; один телефон не даёт параллельных live‑прогонов.
- Параллелизм внутри JVM подтверждается независимостью самих тестовых сценариев, а не параллельностью записи в общий файл: все histories выполняются одним Gradle test task.

## Implementation Strategy

1. **MVP first**: T001–T009 — только US1. Прогнать его JVM и реальный S1, зафиксировать доказательство восстановления без watchdog. Без устранения гонок и реализации US2/US3 это ещё не полный релиз функции.
2. **Hardening**: T010–T014 US2 — пользовательский контроль и устранение лишних перезапусков/поздних side effects; прогнать регрессию US1 и S3.
3. **Resilience**: T015–T019 US3 — ограниченные повторы, финальная ошибка, watchdog coexist; проверить unit/телефон.
4. **Polish и приёмка**: T020–T025 — логи, полный JUnit/build, аудит, реальная матрица протоколов и честный отчёт. Только затем отдельно обсуждать commit/push/релиз; выпуск версии не входит в эти задачи.
