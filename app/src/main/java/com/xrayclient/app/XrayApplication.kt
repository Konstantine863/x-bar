package com.xrayclient.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.xrayclient.app.core.FastPing
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.util.AppLog

class XrayApplication : Application() {
    lateinit var dataStoreManager: DataStoreManager

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.d(TAG, "XrayApplication.onCreate")
        dataStoreManager = DataStoreManager(applicationContext)
        FastPing.init(this)
        createNotificationChannels()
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

            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
            AppLog.d(TAG, "Канал уведомлений proxy_channel создан")
        }
    }

    private companion object {
        const val TAG = "XrayApplication"
    }
}
