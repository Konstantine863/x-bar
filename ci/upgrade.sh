#!/usr/bin/env bash
# Upgrade smoke: install previous release APK, upgrade with the current build,
# launch the app and fail on crash/ANR. Runs inside android-emulator-runner.
set -euo pipefail

PKG=com.xrayclient.app
: "${prev_tag:?prev_tag is not set}"
: "${expected_version:?expected_version is not set}"
: "${GITHUB_SHA:?GITHUB_SHA is not set}"
echo "Upgrade smoke: $prev_tag -> $GITHUB_SHA, expected versionName=$expected_version"

adb uninstall "$PKG" || true

echo "== Установка предыдущей версии ($prev_tag) =="
adb install -r ci-artifacts/previous-signed.apk
prev_version=$(adb shell dumpsys package "$PKG" | tr -d '\r' | sed -n 's/.*versionName=\([^ ]*\).*/\1/p' | head -n1)
echo "Установлена предыдущая versionName=$prev_version"
test -n "$prev_version"

echo "== Установка текущей сборки поверх (upgrade) =="
adb install -r -d ci-artifacts/current-signed.apk
installed_version=$(adb shell dumpsys package "$PKG" | tr -d '\r' | sed -n 's/.*versionName=\([^ ]*\).*/\1/p' | head -n1)
echo "После обновления versionName=$installed_version (ожидалось $expected_version)"
test "$installed_version" = "$expected_version"
test "$installed_version" != "$prev_version"

echo "== Запуск приложения =="
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" | tee start.txt
grep -q "Status: ok" start.txt
adb shell pidof "$PKG"

# Give the app time to crash (if it is going to) before reading the crash buffer.
sleep 5
echo "== Проверка крашей/ANR =="
adb logcat -d -b crash | tee crash.txt
if grep -qE "FATAL EXCEPTION|ANR in $PKG|Process: $PKG" crash.txt; then
  echo "::error::Найдены краш/ANR после обновления"
  exit 1
fi
if adb logcat -d | grep -q "ANR in $PKG"; then
  echo "::error::ANR в логах после обновления"
  exit 1
fi
echo "Upgrade smoke OK"
