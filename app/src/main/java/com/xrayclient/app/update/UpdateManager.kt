package com.xrayclient.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.xrayclient.app.MainActivity
import com.xrayclient.app.R
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Обновления из GitHub Releases.
 *
 * Раз в [CHECK_INTERVAL_MS] запрашивает последний релиз, сравнивает versionCode
 * с текущей сборкой, скачивает APK (в кэше держим только актуальный файл)
 * и показывает уведомление с кнопками «Установить сейчас» / «Позже».
 */
object UpdateManager {

    private const val TAG = "Update"
    private const val OWNER = "Konstantine863"
    private const val REPO = "xray-client"
    private const val APP_VERSION = "1.0.4"
    private const val APP_VERSION_CODE = 10_004
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val PREFS = "update_prefs"
    private const val KEY_LAST_CHECK = "last_check"
    private const val CHANNEL_ID = "updates_channel"
    private const val NOTIFICATION_ID = 4101
    private const val UPDATE_DIR = "updates"
    private const val APK_NAME = "xray-client-latest.apk"

    const val EXTRA_INSTALL_PATH = "extra_install_path"

    private data class Release(
        val tag: String,
        val versionCode: Int,
        val apkUrl: String,
    )

    /** Запускается при старте приложения: не чаще раза в 6 часов. */
    fun checkOnStart(context: Context) {
        val dir = File(context.cacheDir, UPDATE_DIR)
        cleanup(context, File(dir, APK_NAME).takeIf { it.exists() })
        if (OWNER.isBlank()) {
            AppLog.d(TAG, "обновления: репозиторий не настроен, проверка пропущена")
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) {
            AppLog.d(TAG, "обновления: недавно проверяли, пропускаем")
            return
        }
        prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        checkNow(context)
    }

    /** Проверить обновления немедленно, без проверки интервала. */
    fun checkNow(context: Context) {
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { checkAndNotify(context) }
                .onFailure { AppLog.e(TAG, "обновления: ошибка проверки", it) }
        }
    }

    suspend fun checkAndNotify(context: Context) {
        val release = fetchLatest() ?: return
        AppLog.d(TAG, "обновления: последняя версия ${release.tag} (код ${release.versionCode})")
        if (release.versionCode <= APP_VERSION_CODE) {
            AppLog.d(TAG, "обновления: установлена актуальная версия")
            cleanup(context, null)
            return
        }
        val file = download(context, release) ?: return
        cleanup(context, file)
        notifyAvailable(context, release, file)
    }

    /** Установка APK по пути из уведомления. */
    fun installFromPath(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        installDownloaded(context, File(path))
    }

    /** Открывает системный установщик для скачанного APK. */
    fun installDownloaded(context: Context, file: File) {
        if (!file.exists()) {
            AppLog.e(TAG, "установка: файл не найден ${file.absolutePath}")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            AppLog.w(TAG, "установка: нет разрешения на установку из этого источника, открываю настройки")
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { AppLog.e(TAG, "установка: не удалось открыть настройки неизвестных источников", it) }
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            AppLog.d(TAG, "установка: запускаю установщик для ${file.absolutePath}")
            context.startActivity(intent)
        }.onFailure { AppLog.e(TAG, "установка: не удалось открыть APK", it) }
    }

    /** В кэше обновлений держим только [keep] (актуальный APK); прочие APK и .part удаляем. */
    fun cleanup(context: Context, keep: File?) {
        val dir = File(context.cacheDir, UPDATE_DIR)
        val keepName = keep?.name
        dir.listFiles()?.forEach { file ->
            val removable = file.name.endsWith(".apk", true) || file.name.endsWith(".part", true)
            if (removable && file.name != keepName) {
                if (file.deleteRecursively()) AppLog.d(TAG, "обновления: удалён старый файл ${file.name}")
            }
        }
    }

    private suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
        val body = httpGet(url) ?: return@withContext null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext null
        val tag = json.optString("tag_name").removePrefix("v")
        if (tag.isBlank()) return@withContext null
        val assets = json.optJSONArray("assets") ?: return@withContext null
        var apkUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                break
            }
        }
        if (apkUrl == null) {
            AppLog.e(TAG, "обновления: в релизе $tag нет APK")
            return@withContext null
        }
        Release(tag = tag, versionCode = versionCodeOf(tag), apkUrl = apkUrl)
    }

    private suspend fun download(context: Context, release: Release): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        val target = File(dir, APK_NAME)
        val tmp = File(dir, "$APK_NAME.part")
        runCatching {
            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "XRAY-client/$APP_VERSION")
            }
            try {
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                }
            } finally {
                conn.disconnect()
            }
            if (!tmp.renameTo(target)) throw IOException("не удалось переименовать файл")
            AppLog.d(TAG, "обновления: скачан ${release.tag}, ${target.length()} байт")
            target
        }.onFailure {
            tmp.delete()
            AppLog.e(TAG, "обновления: не удалось скачать APK", it)
        }.getOrNull()
    }

    private fun notifyAvailable(context: Context, release: Release, apk: File) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Обновления приложения",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "Новые версии XRAY client" }
            )
        }
        val installIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_INSTALL_PATH, apk.absolutePath)
        }
        val installPending = PendingIntent.getActivity(
            context,
            1,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val later = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.update_title))
            .setContentText(context.getString(R.string.update_text, release.tag))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.update_text, release.tag)))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.update_install_now), installPending)
            .addAction(0, context.getString(R.string.update_later), later)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun versionCodeOf(tag: String): Int {
        val parts = tag.trim().removePrefix("v").split('.', '-', '+')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return major * 10_000 + minor * 100 + patch
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "XRAY-client/$APP_VERSION")
            }
            if (conn.responseCode !in 200..299) {
                AppLog.e(TAG, "обновления: GitHub вернул HTTP ${conn.responseCode}")
                null
            } else {
                conn.inputStream.bufferedReader().use { it.readText() }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "обновления: запрос к GitHub не удался", e)
            null
        } finally {
            conn?.disconnect()
        }
    }
}
