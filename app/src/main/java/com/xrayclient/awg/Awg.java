package com.xrayclient.awg;

/**
 * Ручной двойник класса, который генерирует gomobile bind.
 *
 * Причина: и libv2ray.aar, и awg.aar собираются x/mobile и оба кладут go/Seq,
 * go/Universe и jni/<abi>/libgojni.so, из-за чего Gradle падает на duplicate class
 * и duplicate native lib. Поэтому библиотека AmneziaWG упакована как libawg.so,
 * а класс объявлен руками с теми же именами/сигнатурами, что и у gomobile,
 * чтобы JNI-символы Java_com_xrayclient_awg_Awg_* из libawg.so нашлись.
 */
public final class Awg {

    static {
        System.loadLibrary("awg");
        _init();
    }

    private Awg() {
    }

    /** Совместимость с сгенерированным gomobile классом. */
    public static void touch() {
    }

    private static native void _init();

    /** Аргументы — Go int, поэтому long. "" — успех, иначе текст ошибки. */
    public static native String start(long fd, long mtu, String ipc);

    /** "rx\ttx" из uapi-статистики; "" — устройство не поднято. */
    public static native String stats();

    public static native void stop();
}
