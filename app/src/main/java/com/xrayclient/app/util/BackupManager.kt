package com.xrayclient.app.util

import android.content.Context
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Экспорт/импорт настроек и подписок в JSON-файл (перенос между устройствами). */
object BackupManager {
    private const val TAG = "Backup"
    private const val VERSION = 1

    @Serializable
    data class Backup(
        val version: Int = VERSION,
        val exportedAt: Long,
        val providers: List<Provider>,
        val servers: List<Server>,
        val settings: Map<String, String>
    )

    data class ImportResult(
        val providers: Int,
        val servers: Int,
        val settings: Int
    )

    private val format = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun export(context: Context): String {
        val manager = DataStoreManager(context.applicationContext)
        val providers = manager.loadProviders()
        val servers = manager.loadServers()
        val settings = manager.exportSettings()
        val backup = Backup(
            exportedAt = System.currentTimeMillis(),
            providers = providers,
            servers = servers,
            settings = settings
        )
        val text = format.encodeToString(Backup.serializer(), backup)
        AppLog.i(
            TAG,
            "[BACKUP] экспорт: провайдеров=${providers.size}, узлов=${servers.size}, настроек=${settings.size}"
        )
        return text
    }

    /**
     * Импортирует резервную копию. При битом JSON или чужой версии бросает
     * IllegalArgumentException — вызывающая сторона показывает текст ошибки.
     */
    suspend fun import(context: Context, json: String): ImportResult {
        val backup = try {
            format.decodeFromString(Backup.serializer(), json)
        } catch (e: Exception) {
            throw IllegalArgumentException("Не удалось прочитать файл резервной копии: ${e.message}", e)
        }
        require(backup.version == VERSION) {
            "Неподдерживаемая версия резервной копии: ${backup.version} (ожидается $VERSION)"
        }
        val manager = DataStoreManager(context.applicationContext)
        manager.restoreBackup(backup.providers, backup.servers, backup.settings)
        AppLog.i(
            TAG,
            "[BACKUP] импорт: провайдеров=${backup.providers.size}, " +
                "узлов=${backup.servers.size}, настроек=${backup.settings.size}"
        )
        return ImportResult(backup.providers.size, backup.servers.size, backup.settings.size)
    }
}
