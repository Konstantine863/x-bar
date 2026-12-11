package com.xrayclient.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.xrayclient.app.core.FastPing
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.util.AppForeground
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.runBlocking

class XrayApplication : Application() {
    lateinit var dataStoreManager: DataStoreManager

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.d(TAG, "XrayApplication.onCreate")
        dataStoreManager = DataStoreManager(applicationContext)
        FastPing.init(this)
        AppForeground.install(this)
        createNotificationChannels()
        installLogRetention()
    }

    /** Период хранения логов читаем из DataStore вне главного потока. */
    private fun installLogRetention() {
        Thread({
            val days = runCatching { runBlocking { dataStoreManager.loadLogRetentionDays() } }
                .getOrDefault(AppLog.DEFAULT_RETENTION_DAYS)
            AppLog.setRetentionDays(days)
        }, "applog-retention").apply { isDaemon = true }.start()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "proxy_channel",
                "Прокси-соединение",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Уведомление о состоянии прокси-соединения"
            }

            val assistantChannel = NotificationChannel(
                "assistant_channel",
                "Помощник",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Ответ модели, когда приложение свёрнуто"
            }

            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
            notificationManager.createNotificationChannel(assistantChannel)
            AppLog.d(TAG, "Каналы уведомлений proxy_channel и assistant_channel созданы")
        }
    }

    private companion object {
        const val TAG = "XrayApplication"
    }
}
