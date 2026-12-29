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
import com.xrayclient.app.BuildConfig
import com.xrayclient.app.MainActivity
import com.xrayclient.app.R
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Обновления из GitHub Releases.
 *
 * Проверка: при старте (если включено автообновление) и вручную из настроек.
 * По умолчанию APK сразу скачивается (предзагрузка), прогресс виден в настройках,
 * в кэше держим только актуальный файл, по готовности — уведомление с кнопками.
 */
object UpdateManager {

    private const val TAG = "Update"
    private const val OWNER = "Konstantine863"
    private const val REPO = "x-bar"
    // Версия берётся из сборки — единственный источник правды, чтобы сравнение
    // с тегом релиза не расходилось с тем, что показано в «О приложении».
    private val APP_VERSION: String = BuildConfig.VERSION_NAME
    private val APP_VERSION_CODE: Int = BuildConfig.VERSION_CODE
    // internal: общий доступ к файлу для UpdateNotice (ключ «просмотренной версии»).
    internal const val PREFS = "update_prefs"
    private const val KEY_AUTO_CHECK = "auto_check"
    private const val KEY_PREFETCH = "prefetch"
    private const val CHANNEL_ID = "updates_channel"
    private const val NOTIFICATION_ID = 4101
    private const val UPDATE_DIR = "updates"
    private const val APK_NAME = "x-bar-latest.apk"

    const val EXTRA_INSTALL_PATH = "extra_install_path"

    /** Фаза обновления для UI настроек. */
    enum class Phase { IDLE, CHECKING, DOWNLOADING, READY, UP_TO_DATE, ERROR }

    /**
     * @param progress 0..1 при [Phase.DOWNLOADING]; при неизвестном размере — 0 до конца.
     * @param readyPath скачанный APK; null — версия найдена, но предзагрузка выключена.
     */
    data class State(
        val phase: Phase = Phase.IDLE,
        val version: String? = null,
        val progress: Float = 0f,
        val readyPath: String? = null,
        /** Фактический versionCode APK, прочитанный и проверенный после загрузки. */
        val archiveVersionCode: Int? = null,
        val error: String? = null,
    ) {
        val busy: Boolean get() = phase == Phase.CHECKING || phase == Phase.DOWNLOADING
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var lastRelease: Release? = null

    internal data class Release(
        val tag: String,
        val versionCode: Int,
        val apkUrl: String,
        val assetSize: Long? = null,
        val sha256: String? = null,
    )

    internal data class ArchiveIdentity(val versionCode: Int, val versionName: String)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAutoCheckEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CHECK, true)

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        if (!enabled) {
            cancelNotification(context)
            val current = _state.value
            if (current.phase == Phase.READY || current.phase == Phase.DOWNLOADING) {
                _state.value = State()
            }
        }
    }

    fun isPrefetchEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PREFETCH, true)

    fun setPrefetchEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PREFETCH, enabled).apply()
    }

    /**
     * Запускается при холодном старте приложения (один раз на сессию — см. MainActivity):
     * если автообновление включено, проверка идёт сразу, без интервального пропуска (FR-021).
     * Повторные вызовы внутри сессии гасит флаг busy в check().
     */
    fun checkOnStart(context: Context) {
        if (_state.value.busy) return
        val dir = File(context.cacheDir, UPDATE_DIR)
        cleanup(context, File(dir, APK_NAME).takeIf { it.exists() })
        if (OWNER.isBlank()) {
            AppLog.d(TAG, "обновления: репозиторий не настроен, проверка пропущена")
            return
        }
        if (!isAutoCheckEnabled(context)) {
            AppLog.d(TAG, "обновления: автообновление выключено")
            cancelNotification(context)
            return
        }
        check(context)
    }

    /** Ручная проверка: без интервала, с предзагрузкой по настройке. */
    fun check(context: Context) {
        if (_state.value.busy) return
        _state.value = State(phase = Phase.CHECKING)
        // Старое действие установки не должно пережить начало проверки нового релиза.
        cancelNotification(context)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { checkAndNotify(context) }
                .onFailure {
                    AppLog.e(TAG, "обновления: ошибка проверки", it)
                    _state.value = State(phase = Phase.ERROR, error = it.message)
                }
        }
    }

    suspend fun checkAndNotify(context: Context) {
        val (tag, release) = fetchLatest()
        if (release == null) {
            _state.value = State(
                phase = Phase.ERROR,
                error = if (tag != null) {
                    "в релизе v$tag ещё нет файла APK"
                } else {
                    "нет связи с GitHub"
                }
            )
            return
        }
        lastRelease = release
        AppLog.d(TAG, "обновления: последняя версия ${release.tag} (код ${release.versionCode})")
        if (!isNewer(release.tag)) {
            AppLog.d(TAG, "обновления: установлена актуальная версия")
            cancelNotification(context)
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

    /** Скачать уже найденное обновление (если предзагрузка выключена). */
    fun downloadNow(context: Context) {
        val release = lastRelease ?: run {
            check(context)
            return
        }
        if (_state.value.busy) return
        _state.value = State(phase = Phase.DOWNLOADING, version = release.tag, progress = 0f)
        cancelNotification(context)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { downloadRelease(context, release) }
                .onFailure {
                    AppLog.e(TAG, "обновления: ошибка загрузки", it)
                    _state.value = State(phase = Phase.ERROR, version = release.tag, error = it.message)
                }
        }
    }

    private suspend fun downloadRelease(context: Context, release: Release) {
        _state.value = State(phase = Phase.DOWNLOADING, version = release.tag, progress = 0f)
        cancelNotification(context)
        val file = download(context, release) { percent ->
            _state.value = State(phase = Phase.DOWNLOADING, version = release.tag, progress = percent)
        } ?: run {
            _state.value = State(phase = Phase.ERROR, version = release.tag, error = "загрузка не удалась")
            return
        }
        val archive = readArchiveIdentity(context, file)
        val verifiedArchive = archive?.takeIf { isDownloadedArchiveValid(it, release.tag, APP_VERSION_CODE) }
        if (verifiedArchive == null) {
            val code = archive?.versionCode ?: 0
            AppLog.e(
                TAG,
                "обновления: скачанный APK не прошёл проверку (версия ${archive?.versionName ?: "?"}, " +
                    "код $code; ожидались ${release.tag} новее установленного кода $APP_VERSION_CODE) — файл удалён",
            )
            file.delete()
            _state.value = State(phase = Phase.ERROR, version = release.tag, error = "скачанный APK не соответствует релизу")
            return
        }
        cleanup(context, file)
        _state.value = State(
            phase = Phase.READY,
            version = release.tag,
            progress = 1f,
            readyPath = file.absolutePath,
            archiveVersionCode = verifiedArchive.versionCode,
        )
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
        val current = _state.value
        val archive = readArchiveIdentity(context, file)
        if (current.readyPath != file.absolutePath || !canInstallArchive(current, archive, APP_VERSION_CODE)) {
            if (current.busy) {
                AppLog.w(TAG, "установка: старая команда отклонена — идёт обновление")
                return
            }
            val code = archive?.versionCode ?: 0
            val reason = if (archive == null || code <= 0) {
                "скачанный APK не читается (код $code)"
            } else {
                "APK ${archive.versionName} (код $code) не соответствует ожидаемому релизу " +
                    "${current.version.orEmpty()} (код ${current.archiveVersionCode ?: 0})"
            }
            AppLog.w(TAG, "установка: $reason, файл удалён — проверяю обновления заново")
            file.delete()
            _state.value = State()
            check(context)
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

    /** Версия и versionName из APK-файла; null — файл не читается как пакет. */
    private fun readArchiveIdentity(context: Context, file: File): ArchiveIdentity? {
        val info = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull() ?: return null
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
        return ArchiveIdentity(versionCode = code, versionName = info.versionName.orEmpty())
    }

    private fun normalizedVersion(name: String): String = name.trim().removePrefix("v")

    /** После загрузки APK должен быть читаемым, новее установленного и иметь versionName релиза. */
    internal fun isDownloadedArchiveValid(
        archive: ArchiveIdentity?,
        expectedVersion: String,
        installedCode: Int,
    ): Boolean {
        if (archive == null || archive.versionCode <= 0 || archive.versionCode <= installedCode) return false
        val expected = normalizedVersion(expectedVersion)
        return expected.isNotBlank() && normalizedVersion(archive.versionName) == expected
    }

    /** Установщик получает только тот APK, который был проверен для текущего READY-релиза. */
    internal fun canInstallArchive(state: State, archive: ArchiveIdentity?, installedCode: Int): Boolean =
        state.phase == Phase.READY &&
            state.readyPath != null &&
            state.version != null &&
            state.archiveVersionCode != null &&
            archive != null &&
            archive.versionCode == state.archiveVersionCode &&
            isDownloadedArchiveValid(archive, state.version, installedCode)

    /** В кэше обновлений держим только [keep] (актуальный APK); прочие APK и .part удаляем. */
    fun cleanup(context: Context, keep: File?) {
        val dir = File(context.cacheDir, UPDATE_DIR)
        val keepName = keep?.name
        dir.listFiles()?.forEach { file ->
            if (shouldDelete(file.name, keepName)) {
                if (file.deleteRecursively()) AppLog.d(TAG, "обновления: удалён старый файл ${file.name}")
            }
        }
    }

    /** Чистое правило очистки: удаляем только .apk/.part и никогда — актуальный файл. */
    internal fun shouldDelete(name: String, keepName: String?): Boolean {
        val removable = name.endsWith(".apk", true) || name.endsWith(".part", true)
        return removable && name != keepName
    }

    /** Тег из ответа GitHub, даже если APK в релизе ещё не загружен. */
    private fun parseTag(json: String): String? {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        return root["tag_name"].contentOrNull()?.removePrefix("v")?.takeIf { it.isNotBlank() }
    }

    private suspend fun fetchLatest(): Pair<String?, Release?> = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
        val body = httpGet(url) ?: return@withContext (null to null)
        parseTag(body) to parseRelease(body)
    }

    /**
     * Разбор ответа GitHub Releases. Чистая функция (без сети/Android).
     * @return null — нет tag_name, нет assets или в релизе нет APK с непустым URL.
     */
    internal fun parseRelease(json: String): Release? {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        val tag = root["tag_name"].contentOrNull().orEmpty().removePrefix("v")
        if (tag.isBlank()) return null
        val assets = root["assets"] as? JsonArray ?: return null
        var apkUrl: String? = null
        var assetSize: Long? = null
        var sha256: String? = null
        for (element in assets) {
            val asset = element as? JsonObject ?: continue
            if (asset["name"].contentOrNull().orEmpty().endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset["browser_download_url"].contentOrNull()?.takeIf { it.isNotBlank() }
                val rawSize = asset["size"].contentOrNull()
                assetSize = if (rawSize == null) null else rawSize.toLongOrNull()?.takeIf { it > 0 } ?: return null
                val rawDigest = asset["digest"].contentOrNull()
                sha256 = if (rawDigest == null) {
                    null
                } else {
                    if (!rawDigest.startsWith("sha256:", ignoreCase = true)) return null
                    val hex = rawDigest.substringAfter(':')
                    if (!SHA256_HEX.matches(hex)) return null
                    hex.lowercase()
                }
                break
            }
        }
        if (apkUrl == null) {
            AppLog.e(TAG, "обновления: в релизе $tag нет APK")
            return null
        }
        return Release(tag = tag, versionCode = versionCodeOf(tag), apkUrl = apkUrl, assetSize = assetSize, sha256 = sha256)
    }

    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    /** Размер и SHA-256 сверяются с метаданными GitHub, если релиз их предоставил. */
    internal fun matchesDownloadedAsset(
        expectedSize: Long?,
        expectedSha256: String?,
        actualSize: Long,
        actualSha256: String,
    ): Boolean = (expectedSize == null || expectedSize == actualSize) &&
        (expectedSha256 == null || expectedSha256.equals(actualSha256, ignoreCase = true))

    /** Строковое значение JSON-примитива; null для отсутствующего ключа/объекта/JSON null. */
    private fun JsonElement?.contentOrNull(): String? =
        (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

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
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            try {
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong.takeIf { it > 0 }
                if (release.assetSize != null && total != null && release.assetSize != total) {
                    throw IOException("размер APK не совпадает с релизом")
                }
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            read += n
                            if (total != null) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            val actualSha = digest.digest().toHexString()
            if (!matchesDownloadedAsset(release.assetSize, release.sha256, read, actualSha)) {
                throw IOException("размер или SHA-256 APK не совпадает с релизом")
            }
            if (!tmp.renameTo(target)) throw IOException("не удалось переименовать файл")
            AppLog.d(TAG, "обновления: скачан ${release.tag}, ${target.length()} байт, SHA-256 $actualSha")
            target
        }.onFailure {
            tmp.delete()
            AppLog.e(TAG, "обновления: не удалось скачать APK", it)
        }.getOrNull()
    }

    private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** Убирает оставшееся уведомление «доступна версия», когда обновляться уже некуда. */
    private fun cancelNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun notifyAvailable(context: Context, release: Release, apk: File?) {
        // Выключенное автообновление = никаких системных уведомлений, в том числе после ручной проверки.
        if (!isAutoCheckEnabled(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Обновления приложения",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = "Новые версии X-BAR" }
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

    /** Строго новее установленной версии — сравнение по MAJOR.MINOR.PATCH имени сборки. */
    internal fun isNewer(tag: String, currentName: String = APP_VERSION): Boolean =
        compareVersionNames(tag, currentName) > 0

    internal fun compareVersionNames(a: String, b: String): Int {
        fun parts(s: String) = s.trim().removePrefix("v").split('.', '-', '+')
            .map { it.toIntOrNull() ?: 0 }
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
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
