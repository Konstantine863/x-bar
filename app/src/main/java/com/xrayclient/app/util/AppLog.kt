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
 *
 * Период хранения задаётся настройкой (setRetentionDays): при старте и не чаще
 * раза в сутки во время записи старые строки вычищаются из app.log/app.log.1.
 */
object AppLog {

    private const val TAG_MAIN = "XrayClient"
    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val LOG_NAME = "app.log"
    private const val ROTATED_NAME = "app.log.1"
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val MIN_RETENTION_DAYS = 1
    private const val MAX_RETENTION_DAYS = 90

    /** Значение по умолчанию совпадает с DataStoreManager.LOG_RETENTION_DAYS_DEFAULT. */
    const val DEFAULT_RETENTION_DAYS = 7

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

    @Volatile
    private var retentionDays = DEFAULT_RETENTION_DAYS

    /** Время последней чистки: чаще раза в сутки файл не переписываем. */
    @Volatile
    private var lastCleanupAt = 0L

    fun setVerbose(enabled: Boolean) {
        verbose = enabled
    }

    /** Период хранения лога в днях; старые записи вычищаются сразу в фоновом потоке. */
    fun setRetentionDays(days: Int) {
        retentionDays = days.coerceIn(MIN_RETENTION_DAYS, MAX_RETENTION_DAYS)
        lastCleanupAt = System.currentTimeMillis()
        Thread({ cleanupFile(System.currentTimeMillis()) }, "applog-cleanup").apply {
            isDaemon = true
        }.start()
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

    fun logFile(context: Context): File = File(File(context.filesDir, "logs"), LOG_NAME)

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
                val file = File(dir, LOG_NAME)
                rotateIfNeeded(file)
                maybeCleanupLocked()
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
        val old = File(file.parentFile, ROTATED_NAME)
        if (old.exists()) old.delete()
        file.renameTo(old)
    }

    /** Чистка не чаще раза в сутки, чтобы не переписывать файл на каждой строке. */
    private fun maybeCleanupLocked() {
        val now = System.currentTimeMillis()
        if (now - lastCleanupAt < DAY_MS) return
        lastCleanupAt = now
        cleanupLocked(now)
    }

    private fun cleanupFile(now: Long) {
        synchronized(lock) { cleanupLocked(now) }
    }

    private fun cleanupLocked(now: Long) {
        val dir = logsDir ?: return
        val cutoff = now - retentionDays * DAY_MS
        try {
            val old = File(dir, ROTATED_NAME)
            if (old.isFile && old.lastModified() < cutoff) {
                val deleted = old.delete()
                Log.i(TAG_MAIN, "старый лог $ROTATED_NAME удалён: $deleted")
            }
            val file = File(dir, LOG_NAME)
            if (!file.isFile || file.length() == 0L) return
            val text = file.readText()
            val kept = filterByRetention(text, cutoff)
            if (kept.length == text.length) return
            file.writeText(kept)
            Log.i(TAG_MAIN, "лог очищен по периоду $retentionDays дн.: удалено " + (text.length - kept.length) + " симв.")
        } catch (t: Throwable) {
            Log.e(TAG_MAIN, "Не удалось очистить старые логи", t)
        }
    }

    /**
     * Убирает строки старше cutoff. Строки-продолжения (стектрейсы) наследуют решение
     * предыдущей строки; строки без отметки времени в начале файла сохраняются.
     */
    internal fun filterByRetention(text: String, cutoff: Long): String {
        if (text.isEmpty()) return text
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        var keep = true
        var first = true
        val out = StringBuilder(text.length)
        for (line in text.split('\n')) {
            val time = parseTimestamp(line, format)
            if (time != null) keep = time >= cutoff
            if (!keep) continue
            if (!first) out.append('\n')
            out.append(line)
            first = false
        }
        return out.toString()
    }

    private fun parseTimestamp(line: String, format: SimpleDateFormat): Long? {
        if (line.length < 23) return null
        return runCatching { format.parse(line.substring(0, 23))?.time }.getOrNull()
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            e(TAG_MAIN, "НЕОБРАБОТАННОЕ ИСКЛЮЧЕНИЕ в потоке ${thread.name}", throwable)
            previous?.uncaughtException(thread, throwable)
        }
    }
}
