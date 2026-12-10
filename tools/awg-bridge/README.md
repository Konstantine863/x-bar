# AmneziaWG bridge (libawg.so)

Go-обёртка над `github.com/amnezia-vpn/amneziawg-go/v3`: отдаёт в Android три функции —
`start(fd, mtu, uapi)`, `stats()`, `stop()` (класс `com.xrayclient.awg.Awg`).

Пересборка AAR (из этой папки; gomobile ставится `go install golang.org/x/mobile/cmd/{gomobile,gobind}@latest`):

    $env:GOROOT = "C:\X-BAR\build\toolchain\go"
    $env:ANDROID_NDK_HOME = "C:\X-BAR\build\toolchain\android-ndk-r27c"
    $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"   # gomobile зовёт javac
    gomobile bind -target android/arm64,android/amd64 -androidapi 24 -javapkg com.xrayclient -o C:\X-BAR\build\awg-full.aar ./awg

Затем собрать `app/libs/awg.aar` из awg-full.aar: выбросить `classes.jar` (иначе Duplicate class go.Seq
с libv2ray.aar, класс Awg написан руками), переименовать `jni/*/libgojni.so` в `libawg.so`, оставить
5 записей с прямыми слэшами (ZipFile.CreateFromDirectory пишет обратные — mergeDebugResources падает).
Скрипт: `build/pack_aar.py`.
