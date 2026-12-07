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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * РџСЂРѕРІРµСЂРєР°: РїСЂРё СЃС‚Р°СЂС‚Рµ (РµСЃР»Рё РІРєР»СЋС‡РµРЅРѕ Р°РІС‚РѕРѕР±РЅРѕРІР»РµРЅРёРµ) Рё РІСЂСѓС‡РЅСѓСЋ РёР· РЅР°СЃС‚СЂРѕРµРє.
 * РџРѕ СѓРјРѕР»С‡Р°РЅРёСЋ APK СЃСЂР°Р·Сѓ СЃРєР°С‡РёРІР°РµС‚СЃСЏ (РїСЂРµРґР·Р°РіСЂСѓР·РєР°), РїСЂРѕРіСЂРµСЃСЃ РІРёРґРµРЅ РІ РЅР°СЃС‚СЂРѕР№РєР°С…,
 * РІ РєСЌС€Рµ РґРµСЂР¶РёРј С‚РѕР»СЊРєРѕ Р°РєС‚СѓР°Р»СЊРЅС‹Р№ С„Р°Р№Р», РїРѕ РіРѕС‚РѕРІРЅРѕСЃС‚Рё вЂ” СѓРІРµРґРѕРјР»РµРЅРёРµ СЃ РєРЅРѕРїРєР°РјРё.
 */
object UpdateManager {

    private const val TAG = "Update"
    private const val OWNER = "Konstantine863"
    private const val REPO = "x-bar"
    private const val APP_VERSION = "1.0.4"
    private const val APP_VERSION_CODE = 10_004
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val PREFS = "update_prefs"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_AUTO_CHECK = "auto_check"
    private const val KEY_PREFETCH = "prefetch"
    private const val CHANNEL_ID = "updates_channel"
    private const val NOTIFICATION_ID = 4101
    private const val UPDATE_DIR = "updates"
    private const val APK_NAME = "x-bar-latest.apk"

    const val EXTRA_INSTALL_PATH = "extra_install_path"

    /** Р¤Р°Р·Р° РѕР±РЅРѕРІР»РµРЅРёСЏ РґР»СЏ UI РЅР°СЃС‚СЂРѕРµРє. */
    enum class Phase { IDLE, CHECKING, DOWNLOADING, READY, UP_TO_DATE, ERROR }

    /**
     * @param progress 0..1 РїСЂРё [Phase.DOWNLOADING]; РїСЂРё РЅРµРёР·РІРµСЃС‚РЅРѕРј СЂР°Р·РјРµСЂРµ вЂ” 0 РґРѕ РєРѕРЅС†Р°.
     * @param readyPath СЃРєР°С‡Р°РЅРЅС‹Р№ APK; null вЂ” РІРµСЂСЃРёСЏ РЅР°Р№РґРµРЅР°, РЅРѕ РїСЂРµРґР·Р°РіСЂСѓР·РєР° РІС‹РєР»СЋС‡РµРЅР°.
     */
    data class State(
        val phase: Phase = Phase.IDLE,
        val version: String? = null,
        val progress: Float = 0f,
        val readyPath: String? = null,
        val error: String? = null,
    ) {
        val busy: Boolean get() = phase == Phase.CHECKING || phase == Phase.DOWNLOADING
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var lastRelease: Release? = null

    private data class Release(
        val tag: String,
        val versionCode: Int,
        val apkUrl: String,
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAutoCheckEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CHECK, true)

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    fun isPrefetchEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PREFETCH, true)

    fun setPrefetchEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PREFETCH, enabled).apply()
    }

    /** Р—Р°РїСѓСЃРєР°РµС‚СЃСЏ РїСЂРё СЃС‚Р°СЂС‚Рµ РїСЂРёР»РѕР¶РµРЅРёСЏ: РЅРµ С‡Р°С‰Рµ СЂР°Р·Р° РІ 6 С‡Р°СЃРѕРІ, РµСЃР»Рё Р°РІС‚РѕРѕР±РЅРѕРІР»РµРЅРёРµ РІРєР»СЋС‡РµРЅРѕ. */
    fun checkOnStart(context: Context) {
        val dir = File(context.cacheDir, UPDATE_DIR)
        cleanup(context, File(dir, APK_NAME).takeIf { it.exists() })
        if (OWNER.isBlank()) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: СЂРµРїРѕР·РёС‚РѕСЂРёР№ РЅРµ РЅР°СЃС‚СЂРѕРµРЅ, РїСЂРѕРІРµСЂРєР° РїСЂРѕРїСѓС‰РµРЅР°")
            return
        }
        if (!isAutoCheckEnabled(context)) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: Р°РІС‚РѕРѕР±РЅРѕРІР»РµРЅРёРµ РІС‹РєР»СЋС‡РµРЅРѕ")
            return
        }
        val p = prefs(context)
        val last = p.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РЅРµРґР°РІРЅРѕ РїСЂРѕРІРµСЂСЏР»Рё, РїСЂРѕРїСѓСЃРєР°РµРј")
            return
        }
        p.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        check(context)
    }

    /** Р СѓС‡РЅР°СЏ РїСЂРѕРІРµСЂРєР°: Р±РµР· РёРЅС‚РµСЂРІР°Р»Р°, СЃ РїСЂРµРґР·Р°РіСЂСѓР·РєРѕР№ РїРѕ РЅР°СЃС‚СЂРѕР№РєРµ. */
    fun check(context: Context) {
        if (_state.value.busy) return
        _state.value = State(phase = Phase.CHECKING)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { checkAndNotify(context) }
                .onFailure {
                    AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РѕС€РёР±РєР° РїСЂРѕРІРµСЂРєРё", it)
                    _state.value = State(phase = Phase.ERROR, error = it.message)
                }
        }
    }

    suspend fun checkAndNotify(context: Context) {
        val release = fetchLatest()
        if (release == null) {
            _state.value = State(phase = Phase.ERROR, error = "РЅРµС‚ СЃРІСЏР·Рё СЃ GitHub")
            return
        }
        lastRelease = release
        AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РїРѕСЃР»РµРґРЅСЏСЏ РІРµСЂСЃРёСЏ ${release.tag} (РєРѕРґ ${release.versionCode})")
        if (release.versionCode <= APP_VERSION_CODE) {
            AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: СѓСЃС‚Р°РЅРѕРІР»РµРЅР° Р°РєС‚СѓР°Р»СЊРЅР°СЏ РІРµСЂСЃРёСЏ")
            cleanup(context, null)
            _state.value = State(phase = Phase.UP_TO_DATE, version = APP_VERSION)
            return
        }
        if (!isPrefetchEnabled(context)) {
            _state.value = State(phase = Phase.READY, version = release.tag)
            notifyAvailable(context, release, null)
            return
        }
        downloadRelease(context, release)
    }

    /** РЎРєР°С‡Р°С‚СЊ СѓР¶Рµ РЅР°Р№РґРµРЅРЅРѕРµ РѕР±РЅРѕРІР»РµРЅРёРµ (РµСЃР»Рё РїСЂРµРґР·Р°РіСЂСѓР·РєР° РІС‹РєР»СЋС‡РµРЅР°). */
    fun downloadNow(context: Context) {
        val release = lastRelease ?: run {
            check(context)
            return
        }
        if (_state.value.busy) return
        _state.value = State(phase = Phase.DOWNLOADING, version = release.tag, progress = 0f)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { downloadRelease(context, release) }
                .onFailure {
                    AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РѕС€РёР±РєР° Р·Р°РіСЂСѓР·РєРё", it)
                    _state.value = State(phase = Phase.ERROR, version = release.tag, error = it.message)
                }
        }
    }

    private suspend fun downloadRelease(context: Context, release: Release) {
        _state.value = State(phase = Phase.DOWNLOADING, version = release.tag, progress = 0f)
        val file = download(context, release) { percent ->
            _state.value = State(phase = Phase.DOWNLOADING, version = release.tag, progress = percent)
        } ?: run {
            _state.value = State(phase = Phase.ERROR, version = release.tag, error = "Р·Р°РіСЂСѓР·РєР° РЅРµ СѓРґР°Р»Р°СЃСЊ")
            return
        }
        cleanup(context, file)
        _state.value = State(phase = Phase.READY, version = release.tag, progress = 1f, readyPath = file.absolutePath)
        notifyAvailable(context, release, file)
    }

    /** РЈСЃС‚Р°РЅРѕРІРєР° APK РїРѕ РїСѓС‚Рё РёР· СѓРІРµРґРѕРјР»РµРЅРёСЏ. */
    fun installFromPath(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        installDownloaded(context, File(path))
    }

    /** РћС‚РєСЂС‹РІР°РµС‚ СЃРёСЃС‚РµРјРЅС‹Р№ СѓСЃС‚Р°РЅРѕРІС‰РёРє РґР»СЏ СЃРєР°С‡Р°РЅРЅРѕРіРѕ APK. */
    fun installDownloaded(context: Context, file: File) {
        if (!file.exists()) {
            AppLog.e(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: С„Р°Р№Р» РЅРµ РЅР°Р№РґРµРЅ ${file.absolutePath}")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            AppLog.w(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: РЅРµС‚ СЂР°Р·СЂРµС€РµРЅРёСЏ РЅР° СѓСЃС‚Р°РЅРѕРІРєСѓ РёР· СЌС‚РѕРіРѕ РёСЃС‚РѕС‡РЅРёРєР°, РѕС‚РєСЂС‹РІР°СЋ РЅР°СЃС‚СЂРѕР№РєРё")
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { AppLog.e(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: РЅРµ СѓРґР°Р»РѕСЃСЊ РѕС‚РєСЂС‹С‚СЊ РЅР°СЃС‚СЂРѕР№РєРё РЅРµРёР·РІРµСЃС‚РЅС‹С… РёСЃС‚РѕС‡РЅРёРєРѕРІ", it) }
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            AppLog.d(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: Р·Р°РїСѓСЃРєР°СЋ СѓСЃС‚Р°РЅРѕРІС‰РёРє РґР»СЏ ${file.absolutePath}")
            context.startActivity(intent)
        }.onFailure { AppLog.e(TAG, "СѓСЃС‚Р°РЅРѕРІРєР°: РЅРµ СѓРґР°Р»РѕСЃСЊ РѕС‚РєСЂС‹С‚СЊ APK", it) }
    }

    /** Р’ РєСЌС€Рµ РѕР±РЅРѕРІР»РµРЅРёР№ РґРµСЂР¶РёРј С‚РѕР»СЊРєРѕ [keep] (Р°РєС‚СѓР°Р»СЊРЅС‹Р№ APK); РїСЂРѕС‡РёРµ APK Рё .part СѓРґР°Р»СЏРµРј. */
    fun cleanup(context: Context, keep: File?) {
        val dir = File(context.cacheDir, UPDATE_DIR)
        val keepName = keep?.name
        dir.listFiles()?.forEach { file ->
            val removable = file.name.endsWith(".apk", true) || file.name.endsWith(".part", true)
            if (removable && file.name != keepName) {
                if (file.deleteRecursively()) AppLog.d(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: СѓРґР°Р»С‘РЅ СЃС‚Р°СЂС‹Р№ С„Р°Р№Р» ${file.name}")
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
            AppLog.e(TAG, "РѕР±РЅРѕРІР»РµРЅРёСЏ: РІ СЂРµР»РёР·Рµ $tag РЅРµС‚ APK")
            return@withContext null
        }
        Release(tag = tag, versionCode = versionCodeOf(tag), apkUrl = apkUrl)
    }

    private suspend fun download(
        context: Context,
        release: Release,
        onProgress: (Float) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        val target = File(dir, APK_NAME)
        val tmp = File(dir, "$APK_NAME.part")
        runCatching {
            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "X-BAR/$APP_VERSION")
            }
            try {
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong.takeIf { it > 0 }
                var read = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                            read += n
                            if (total != null) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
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

    private fun notifyAvailable(context: Context, release: Release, apk: File?) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "РћР±РЅРѕРІР»РµРЅРёСЏ РїСЂРёР»РѕР¶РµРЅРёСЏ",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "РќРѕРІС‹Рµ РІРµСЂСЃРёРё X-BAR" }
            )
        }
        val later = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.update_title))
            .setContentText(context.getString(R.string.update_text, release.tag))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.update_text, release.tag)))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.update_later), later)
        if (apk != null) {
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
            builder.addAction(0, context.getString(R.string.update_install_now), installPending)
        }
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }

    internal fun versionCodeOf(tag: String): Int {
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
                setRequestProperty("User-Agent", "X-BAR/$APP_VERSION")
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
