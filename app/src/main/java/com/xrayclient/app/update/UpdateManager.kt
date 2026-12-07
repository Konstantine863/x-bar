package com.xrayclient.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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
 * РћР±РЅРѕРІР»РµРЅРёСЏ РёР· GitHub Releases.
 *
 * Р Р°Р· РІ [CHECK_INTERVAL_MS] Р·Р°РїСЂР°С€РёРІР°РµС‚ РїРѕСЃР»РµРґРЅРёР№ СЂРµР»РёР·, СЃСЂР°РІРЅРёРІР°РµС‚ versionCode
 * СЃ С‚РµРєСѓС‰РµР№ СЃР±РѕСЂРєРѕР№, СЃРєР°С‡РёРІР°РµС‚ APK (РІ РєСЌС€Рµ РґРµСЂР¶РёРј С‚РѕР»СЊРєРѕ Р°РєС‚СѓР°Р»СЊРЅС‹Р№ С„Р°Р№Р»)
 * Рё РїРѕРєР°Р·С‹РІР°РµС‚ СѓРІРµРґРѕРјР»РµРЅРёРµ СЃ РєРЅРѕРїРєР°РјРё В«РЈСЃС‚Р°РЅРѕРІРёС‚СЊ СЃРµР№С‡Р°СЃВ» / В«РџРѕР·Р¶РµВ».
 */
object UpdateManager {

    private const val TAG = "Update"
    private const val OWNER = "Konstantine863"
    private const val REPO = "xray-client"
    private const val APP_VERSION = "1.0.3"
    private const val APP_VERSION_CODE = 10_003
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

    /** Р—Р°РїСѓСЃРєР°РµС‚СЃСЏ РїСЂРё СЃС‚Р°СЂС‚Рµ РїСЂРёР»РѕР¶РµРЅРёСЏ: РЅРµ С‡Р°С‰Рµ СЂР°Р·Р° РІ 6 С‡Р°СЃРѕРІ. */
    fun checkOnStart(context: Context) {
        if (OWNER.isBlank()) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: СЂРµРїРѕР·РёС‚РѕСЂРёР№ РЅРµ РЅР°СЃС‚СЂРѕРµРЅ, РїСЂРѕРІРµСЂРєР° РїСЂРѕРїСѓС‰РµРЅР°")
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РЅРµРґР°РІРЅРѕ РїСЂРѕРІРµСЂСЏР»Рё, РїСЂРѕРїСѓСЃРєР°РµРј")
            return
        }
        prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()

        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { checkAndNotify(context) }
                .onFailure { AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РѕС€РёР±РєР° РїСЂРѕРІРµСЂРєРё", it) }
        }
    }

    suspend fun checkAndNotify(context: Context) {
        val release = fetchLatest() ?: return
        AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РїРѕСЃР»РµРґРЅСЏСЏ РІРµСЂСЃРёСЏ ${release.tag} (РєРѕРґ ${release.versionCode})")
        if (release.versionCode <= APP_VERSION_CODE) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: СѓСЃС‚Р°РЅРѕРІР»РµРЅР° Р°РєС‚СѓР°Р»СЊРЅР°СЏ РІРµСЂСЃРёСЏ")
            clearDownloads(context)
            return
        }
        val file = download(context, release) ?: return
        notifyAvailable(context, release, file)
    }

    /** РЈСЃС‚Р°РЅРѕРІРєР° APK РїРѕ РїСѓС‚Рё РёР· СѓРІРµРґРѕРјР»РµРЅРёСЏ. */
    fun installFromPath(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        val apk = File(path)
        if (!apk.exists()) {
            AppLog.e(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: С„Р°Р№Р» РЅРµ РЅР°Р№РґРµРЅ $path")
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            AppLog.d(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: Р·Р°РїСѓСЃРєР°СЋ СѓСЃС‚Р°РЅРѕРІС‰РёРє РґР»СЏ $path")
            context.startActivity(intent)
        }.onFailure { AppLog.e(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: РЅРµ СѓРґР°Р»РѕСЃСЊ РѕС‚РєСЂС‹С‚СЊ APK", it) }
    }

    /** РЎС‚Р°СЂС‹Рµ СЃРєР°С‡Р°РЅРЅС‹Рµ РІРµСЂСЃРёРё РЅРµ С…СЂР°РЅРёРј: РєР°С‚Р°Р»РѕРі РѕР±РЅРѕРІР»РµРЅРёР№ РІСЃРµРіРґР° СЃРѕРґРµСЂР¶РёС‚ РѕРґРёРЅ С„Р°Р№Р». */
    fun clearDownloads(context: Context) {
        val dir = File(context.cacheDir, UPDATE_DIR)
        dir.listFiles()?.forEach { if (it.name != APK_NAME) it.deleteRecursively() }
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
            AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РІ СЂРµР»РёР·Рµ $tag РЅРµС‚ APK")
            return@withContext null
        }
        Release(tag = tag, versionCode = versionCodeOf(tag), apkUrl = apkUrl)
    }

    private suspend fun download(context: Context, release: Release): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        clearDownloads(context)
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
            if (!tmp.renameTo(target)) throw IOException("РЅРµ СѓРґР°Р»РѕСЃСЊ РїРµСЂРµРёРјРµРЅРѕРІР°С‚СЊ С„Р°Р№Р»")
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: СЃРєР°С‡Р°РЅ ${release.tag}, ${target.length()} Р±Р°Р№С‚")
            target
        }.onFailure {
            tmp.delete()
            AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РЅРµ СѓРґР°Р»РѕСЃСЊ СЃРєР°С‡Р°С‚СЊ APK", it)
        }.getOrNull()
    }

    private fun notifyAvailable(context: Context, release: Release, apk: File) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "РћР±РЅРѕРІР»РµРЅРёСЏ РїСЂРёР»РѕР¶РµРЅРёСЏ",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "РќРѕРІС‹Рµ РІРµСЂСЃРёРё XRAY client" }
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
                AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: GitHub РІРµСЂРЅСѓР» HTTP ${conn.responseCode}")
                null
            } else {
                conn.inputStream.bufferedReader().use { it.readText() }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: Р·Р°РїСЂРѕСЃ Рє GitHub РЅРµ СѓРґР°Р»СЃСЏ", e)
            null
        } finally {
            conn?.disconnect()
        }
    }
}
