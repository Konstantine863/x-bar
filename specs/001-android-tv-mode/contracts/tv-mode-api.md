# Contract: режим TV (API для исполнителей)

Файлы-владельцы: `app/src/main/java/com/xrayclient/app/ui/tv/TvMode.kt` и `app/src/main/java/com/xrayclient/app/ui/tv/TvFocus.kt` (исполнитель A). Потребители: MainActivity, SettingsScreen, ServerListScreen, ConnectionScreen, AddSubscriptionScreen (A и B).

## 1. Настройка и детект

```kotlin
package com.xrayclient.app.ui.tv

enum class TvModeSetting { AUTO, ON, OFF }

object TvMode {
    /** Признаки устройства: FEATURE_LEANBACK или uiMode.type == UI_MODE_TYPE_TELEVISION. */
    fun isTvDevice(context: Context): Boolean

    /** Эффективный режим: AUTO -> isTvDevice, ON -> true, OFF -> false. */
    fun effective(context: Context, setting: TvModeSetting): Boolean

    /** Парсинг значения из DataStore; null/мусор -> AUTO. */
    fun parse(raw: String?): TvModeSetting

    fun serialize(setting: TvModeSetting): String
}

/** true внутри TV-режима; на телефоне всегда false при AUTO. */
val LocalTvMode: ProvidableCompositionLocal<Boolean>
```

Инвариант: при `AUTO` на устройстве без TV-признаков `LocalTvMode` обязан быть `false`; все TV-модификаторы проверяют только его.

## 2. Хранение (`DataStoreManager`)

```kotlin
val tvMode: Flow<TvModeSetting>          // key "tv_mode", default AUTO
suspend fun saveTvMode(setting: TvModeSetting)
```

- Ключ `tv_mode` не переиспользует другие ключи; обновление подписки и сброс подписок его не трогают.
- Смена значения публикуется в UI без перезапуска приложения.

## 3. Модификаторы фокуса (`TvFocus.kt`)

```kotlin
@Composable
fun Modifier.tvFocus(
    enabled: Boolean = LocalTvMode.current,
    shape: Shape = RoundedCornerShape(12.dp),
    scale: Float = 1.03f,
): Modifier                    // рамка 2dp основного цвета + scale по onFocusChanged; enabled=false -> this

@Composable
fun Modifier.tvFocusGroup(): Modifier   // Modifier.focusGroup() при LocalTvMode.current, иначе this

@Composable
fun tvContentPadding(base: PaddingValues = PaddingValues(16.dp)): PaddingValues
// TV: base + 24.dp по краям (overscan); телефон: base
```

Правила использования:
- `tvFocus` вешается на кликабельные элементы (кнопки, карточки, строки), не на контейнеры.
- `tvFocusGroup` — на строку/секцию, чтобы стрелки не проваливались в мелкие иконки.
- Фокус нельзя делать «невидимым»: любой focusable-элемент в TV обязан иметь `tvFocus` или стандартную подсветку.

## 4. Раскладка по экранам (обязательный минимум)

| Экран | Начальный фокус (TV) | Скрыть в TV | Поведение нажатий в TV |
|---|---|---|---|
| ConnectionScreen / список | кнопка «Подключиться» | — | OK = подключить/отключить |
| ServerListScreen | выбранный узел или заголовок провайдера | — | OK по группе = открыть (без двойного нажатия); 5 иконок шапки → меню ⋮ |
| AddSubscriptionScreen | поле «Ссылка подписки» | кнопка QR-сканера | OK на поле = ввод; никаких свайпов |
| SettingsScreen | первая секция | «Помощник» (ассистент), «Своя картинка фона», QS-плитка | OK = переключить; секция «Режим ТВ» видна всегда |

## 5. Манифест и сборка

```xml
<uses-feature android:name="android.software.leanback" android:required="false" />
<uses-feature android:name="android.hardware.touchscreen" android:required="false" />
<!-- MainActivity -->
<category android:name="android.intent.category.LEANBACK_LAUNCHER" />
<application android:banner="@drawable/tv_banner">
```

- Обычная категория `LAUNCHER` остаётся.
- release: `abiFilters = ["arm64-v8a"]`; debug: `["arm64-v8a", "x86_64"]`.

## 6. Контракт «телефон не меняется»

При `LocalTvMode == false` все перечисленные модификаторы и скрытия — no-op; тесты и скриншоты телефона должны совпасть с базовой версией.