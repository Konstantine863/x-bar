# AmneziaWG bridge (libawg.so)

Go-обёртка над `github.com/amnezia-vpn/amneziawg-go/v3`: отдаёт в Android три функции —
`start(fd, mtu, uapi)`, `stats()`, `stop()` (класс `com.xrayclient.awg.Awg`).

Пересборка AAR (из этой папки; gomobile ставится `go install golang.org/x/mobile/cmd/{gomobile,gobind}@latest`):

Для сборки закреплён Go 1.27.5 — тот же тулчейн, которым собрана прежняя версия AAR.
`libawg.so` и `libgojni.so` из `libv2ray.aar` экспортируют одинаковые символы Go/gobind
(`go_seq_*`, `Java_go_Seq_*`), поэтому их нельзя загружать в один процесс: нативный мост
работает только в отдельном процессе `:awg` (`AwgEngineService`). Инструментальные тесты
тоже обязаны обращаться к нему через сервис, а не вызывать `Awg` в процессе instrumentation.

    $env:GOROOT = "C:\X-BAR\build\toolchain\go1.27.5\go"
    $env:ANDROID_NDK_HOME = "C:\X-BAR\build\toolchain\android-ndk-r27c"
    $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"   # gomobile зовёт javac
    gomobile bind -target android/arm,android/arm64,android/amd64 -androidapi 24 -javapkg com.xrayclient -o C:\X-BAR\build\awg-full.aar ./awg

`android/arm` собирает `armeabi-v7a/libawg.so` для 32-битных приставок и телефонов,
`android/arm64` — `arm64-v8a`, `android/amd64` — `x86_64` для эмулятора.

Затем собрать `app/libs/awg.aar` из awg-full.aar скриптом из корня проекта:

    python ci/pack_awg_aar.py build/awg-full.aar app/libs/awg.aar

Скрипт выбрасывает `classes.jar` (иначе Duplicate class go.Seq с libv2ray.aar, класс Awg написан
руками), переименовывает `jni/*/libgojni.so` в `libawg.so` и сохраняет записи с прямыми слэшами.
