# Quickstart: проверка режима Android TV

## Что должно быть на машине

- JDK 17, Android SDK (путь из `local.properties`: `C:/Users/Шконда Константин/AppData/Local/Android/Sdk`)
- adb: `C:/Users/Шконда Константин/AppData/Local/Android/Sdk/platform-tools/adb.exe`
- Телефон с включённой беспроводной отладкой, подключён как `192.168.1.129:42021` (порт может смениться — смотреть в «Беспроводная отладка»)
- Для TV: AVD с образом `android-tv` (x86_64)

## 1. Сборка и тесты

```powershell
cd C:/X-BAR
./gradlew.bat :app:testDebugUnitTest
./gradlew.bat :app:assembleDebug
```

Ожидание: BUILD SUCCESSFUL, прежние тесты зелёные, новые тесты `TvModeTest` проходят (разбор `auto`/`on`/`off`, мусор → `auto`).

## 2. Телефон: ничего не изменилось (SC-003)

```powershell
$adb = 'C:/Users/Шконда Константин/AppData/Local/Android/Sdk/platform-tools/adb.exe'
& $adb connect 192.168.1.129:42021
& $adb install -r app/build/outputs/apk/debug/app-debug.apk
& $adb shell am start -n com.xrayclient.app/.MainActivity
& $adb exec-out screencap -p > build/phone-after-main.png
```

Повторить для настроек и списка серверов, сравнить с `build/phone-before-*.png` (снятыми до правок). Режим — «авто», телефон без TV-признаков.

Проверить вручную: двойное нажатие по группе работает как раньше, ассистент и QR доступны, шрифт и отступы прежние.

## 3. TV-эмулятор: пульт

```powershell
& $env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat "system-images;android-33;android-tv;x86_64"
& $env:ANDROID_HOME\cmdline-tools\latest\bin\avdmanager.bat create avd -n xbar-tv -k "system-images;android-33;android-tv;x86_64" -d tv_1080p
& $env:ANDROID_HOME\emulator\emulator.exe -avd xbar-tv
& $adb install -r app/build/outputs/apk/debug/app-debug.apk
& $adb shell am start -n com.xrayclient.app/.MainActivity
```

Навигация эмулируется пультом:

```powershell
& $adb shell input keyevent KEYCODE_DPAD_DOWN
& $adb shell input keyevent KEYCODE_DPAD_RIGHT
& $adb shell input keyevent KEYCODE_DPAD_CENTER   # OK
& $adb shell input keyevent KEYCODE_BACK
& $adb exec-out screencap -p > build/tv-focus.png
```

Проверки (SC-001, SC-002):
1. После запуска фокус на «Подключиться».
2. Обход стрелками всех элементов списка не застревает; у каждого видна рамка/подсветка.
3. OK на группе открывает её с первого нажатия.
4. Путь «запуск → узел → подключение» ≤ 8 нажатий.
5. Настройки: секция «Режим ТВ» доступна; ассистента, QR и своей картинки фона нет.

## 4. Ручной режим на телефоне (US3)

Настройки → «Режим ТВ» → «Включён»: интерфейс крупнеет, фокус появляется, скрытые разделы исчезают. Перезапуск приложения — значение сохранилось. Переключение при активном VPN — статус подключения не изменился (SC-005). Вернуть «авто» — телефонный вид.

## 5. Релизная сборка (SC-006)

```powershell
./gradlew.bat :app:assembleRelease
& $env:ANDROID_HOME\build-tools\35.0.0\aapt.exe dump badging app/build/outputs/apk/release/app-release.apk | Select-String 'native-code|leanback|touchscreen|banner'
```

Ожидание: `native-code: 'arm64-v8a'`; объявлены `android.software.leanback (not required)` и `android.hardware.touchscreen (not required)`; `application-label` и `banner` присутствуют. Установка на arm64-приставку из TV-лаунчера (US4).

## 6. Что приложить к PR

- вывод `testDebugUnitTest` и `assembleDebug`;
- скриншоты телефона до/после (пары файлов);
- скриншот TV-экрана с видимым фокусом и лог пройденного keyevent-сценария;
- вывод `aapt dump badging` по release APK.