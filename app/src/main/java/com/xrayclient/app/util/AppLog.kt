package com.xrayclient.app.util

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Подробный лог приложения: logcat + файл filesDir/logs/app.log (ротация на 2 МБ).
 * Вызов AppLog.init() выполняется в XrayApplication.onCreate().
 */
object AppLog {

    private const val TAG_MAIN = "XrayClient"
    private const val MAX_BYTES = 2L * 1024 * 1024

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var logsDir: File? = null

    @Volatile
    private var installed = false

    /**
     * Подробный режим: при false уровни D/I не пишутся в файл (logcat пишется всегда),
     * W/E пишутся в файл всегда.
     */
    @Volatile
    private var verbose = true

    fun setVerbose(enabled: Boolean) {
        verbose = enabled
    }

    fun init(context: Context) {
        val dir = File(context.applicationContext.filesDir, "logs")
        if (!dir.exists()) dir.mkdirs()
        logsDir = dir
        if (!installed) {
            installed = true
            installCrashHandler()
        }
        d(TAG_MAIN, "=== AppLog инициализирован, каталог логов: ${dir.absolutePath}")
        d(TAG_MAIN, "Приложение ${context.packageName}, SDK ${android.os.Build.VERSION.SDK_INT}, устройство ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
    }

    fun logFile(context: Context): File = File(File(context.filesDir, "logs"), "app.log")

    /**
     * Безопасная для лога форма URL: только схема, хост и порт.
     * Токен подписки (path/query) и uuid (userinfo) в лог не попадают.
     */
    fun maskUrl(raw: String): String = runCatching {
        val uri = Uri.parse(raw.trim())
        val scheme = uri.scheme ?: return@runCatching "***"
        val host = uri.host ?: uri.authority?.substringAfterLast('@') ?: return@runCatching "$scheme://…"
        val port = if (uri.port > 0) ":${uri.port}" else ""
        "$scheme://$host$port/…"
    }.getOrDefault("***")

    fun d(tag: String, message: String) = write("D", tag, message, null)

    fun i(tag: String, message: String) = write("I", tag, message, null)

    fun w(tag: String, message: String, tr: Throwable? = null) = write("W", tag, message, tr)

    fun e(tag: String, message: String, tr: Throwable? = null) = write("E", tag, message, tr)

    private fun write(level: String, tag: String, message: String, tr: Throwable?) {
        when (level) {
            "D" -> Log.d(tag, message)
            "I" -> Log.i(tag, message)
            "W" -> Log.w(tag, message, tr)
            else -> Log.e(tag, message, tr)
        }

        if (!verbose && (level == "D" || level == "I")) return

        val dir = logsDir ?: return
        synchronized(lock) {
            try {
                val file = File(dir, "app.log")
                rotateIfNeeded(file)
                val header = "${timeFormat.format(Date())} $level/$tag: "
                file.appendText(header + message + "\n")
                if (tr != null) {
                    file.appendText(Log.getStackTraceString(tr) + "\n")
                }
            } catch (t: Throwable) {
                Log.e(TAG_MAIN, "Не удалось записать в файл лога", t)
            }
        }
    }

    private fun rotateIfNeeded(file: File) {
        if (!file.exists() || file.length() < MAX_BYTES) return
        val old = File(file.parentFile, "app.log.1")
        if (old.exists()) old.delete()
        file.renameTo(old)
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            e(TAG_MAIN, "НЕОБРАБОТАННОЕ ИСКЛЮЧЕНИЕ в потоке ${thread.name}", throwable)
            previous?.uncaughtException(thread, throwable)
        }
    }
}
