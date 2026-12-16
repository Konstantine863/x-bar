# Research: Режим Android TV

Дата: 2026-12-12. Контекст: существующее Android-приложение X-BAR (Compose M3, minSdk 24, targetSdk 35), общий APK, релиз 64-bit.

## R1. Рантайм-режим или отдельная сборка (flavor)

**Decision**: рантайм-режим в общем APK; отдельного flavor и второй сборки нет.

**Rationale**: TV-признаки и ручной переключатель закрывают и Android TV, и китайские боксы на «телефонном» Android с пультом (Leanback у них нет). Один APK — одна матрица тестов, нет второй конфигурации CI, телефон не получает изменений при `auto`.

**Alternatives considered**: flavor `tv` (минус ИИ/QR, −51 МБ) — отклонён сейчас: не покрывает боксы без Leanback, удваивает сборки; уменьшение размера и R8 остаются отдельным PR.

## R2. Определение TV-устройства

**Decision**: `isTvDevice(context)` = `packageManager.hasSystemFeature(FEATURE_LEANBACK)` **или** `(resources.configuration.uiMode and UI_MODE_TYPE_MASK) == UI_MODE_TYPE_TELEVISION`.

**Rationale**: Leanback ловит настоящие TV/Google TV; uiMode ловит боксы, которые сами объявляют телевизионный режим. Обе проверки — стандартный API, без разрешений.

**Alternatives considered**: только Leanback — пропускает часть боксов; список моделей/вендоров — хрупко; dumpsys — только для тестов.

## R3. Фокус и навигация без androidx.tv

**Decision**: Compose foundation: `Modifier.focusable()`, `FocusRequester`, `focusProperties { next/previous }`, `Modifier.onFocusChanged`; собственный `Modifier.tvFocus()` для подсветки и `Modifier.tvFocusGroup()` для строк.

**Rationale**: androidx.tv-material и tv-foundation тянут новые зависимости и собственный набор компонентов — переписывать экраны не нужно; текущие кнопки/карточки уже focusable-совместимы.

**Alternatives considered**: androidx.tv.material3 (переписывание UI, лишний размер), ручной key-event-роутинг (хрупко).

## R4. Визуализация фокуса

**Decision**: при включённом TV-режиме — рамка 2dp основного цвета + лёгкое увеличение (scale 1.03) и подсветка фона; на телефоне модификатор — no-op.

**Rationale**: стандартный ripple на TV почти не виден с дистанции; рамка читается на любом фоне и не конфликтует с темами.

**Alternatives considered**: только ripple — не видно; тень — плохо на тёмной теме.

## R5. Масштаб интерфейса на TV

**Decision**: переиспользовать существующий блок `LocalDensity` в `MainActivity.kt:107-111`: при TV — `density * 0.75`, `fontScale * 1.15` (подобрать на эмуляторе), плюс overscan-паддинги 24dp на корневых экранах.

**Rationale**: одна точка уже управляет плотностью и шрифтом; отдельные dimens для TV размножат размеры.

**Alternatives considered**: Configuration override в Activity (сложнее и конфликтует с темой), отдельные TV-стили (много правок).

## R6. Двойное нажатие по группе

**Decision**: в TV-режиме одиночное OK открывает группу (и выбирает её); на телефоне остаётся прежняя семантика двойного нажатия (`ServerListScreen.kt:1076`).

**Rationale**: FR-007; двойное нажатие на пульте — источник ошибок.

**Alternatives considered**: long-press — на пульте неочевиден.

## R7. Скрытие разделов вместо удаления

**Decision**: ассистент, QR-сканер, своя картинка фона, QS-плитка скрываются флагом `LocalTvMode`; их настройки и код остаются.

**Rationale**: FR-008/FR-009; телефон сохраняет функции, TV не показывает недоступное (нет камеры, нет уведомлений, 93 МБ модели).

**Alternatives considered**: удалять по flavor — отказ от flavor (R1).

## R8. Манифест

**Decision**: добавить `uses-feature android:name=android.software.leanback required=false`, `uses-feature android:name=android.hardware.touchscreen required=false`, категорию `LEANBACK_LAUNCHER` в MainActivity, `android:banner=@drawable/tv_banner`; обычная `LAUNCHER` остаётся.

**Rationale**: приложение появляется в TV-лаунчере и остаётся устанавливаемым на телефоны (required=false).

**Alternatives considered**: отдельная TV-activity — дублирование навигации.

## R9. Архитектуры

**Decision**: release — только `arm64-v8a`; debug сохраняет `arm64-v8a` + `x86_64` (инструментальные тесты на эмуляторе). Реализация: `androidComponents.onVariants` (release) с фолбэком на `splits.abi`.

**Rationale**: awg.aar содержит только arm64-v8a и x86_64, 32-битные устройства отпадают (решение пользователя — 64 бита); урезание x86_64 из релиза экономит ~12 МБ.

**Alternatives considered**: оставить x86_64 в релизе — лишний размер; universal — тот же размер.

## R10. QS-плитка и уведомления на TV

**Decision**: сервисы не удаляем, плитка остаётся объявленной (на TV QS нет), настройки плитки в UI не показываем при TV.

**Rationale**: минимальные правки, нет риска сломать телефон.

## R11. Ввод текста на TV

**Decision**: поля ввода остаются, экранная клавиатура работает; фокус на поле — по OK. Передача подписки с телефона — вне объёма.

## R12. Проверка

**Decision**: unit-тесты (разбор/эффективный режим), сборка debug/release, скриншоты телефона до/после, прогон на TV-эмуляторе (`android-tv` x86_64) и на arm64-приставке через `adb shell input keyevent KEYCODE_DPAD_*`, logcat при подключении.

**Rationale**: FR-011/SC-003 требуют сравнения; пульт эмулируется keyevent-ами.

**Alternatives considered**: только unit-тесты — не доказывают D-pad-навигацию.