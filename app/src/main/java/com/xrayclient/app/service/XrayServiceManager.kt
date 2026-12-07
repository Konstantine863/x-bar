package com.xrayclient.app.service

import android.content.Context
import android.content.Intent
import android.os.Build
import com.xrayclient.app.util.AppLog

/**
 * Тонкая обёртка для UI: запускает/останавливает [ProxyService].
 */
object XrayServiceManager {

    private const val TAG = "XrayServiceManager"

    /** Ключ группы для [RuntimeStatus.serverId] и для кнопки подключения на главном экране. */
    fun groupKey(providerId: String, group: String): String = "group:$providerId|$group"

    fun startGroup(context: Context, providerId: String, group: String) {
        val key = groupKey(providerId, group)
        AppLog.i(TAG, "[SERVICE] startGroup: provider=$providerId, group=\"$group\", key=$key")
        send(
            context,
            Intent(context, ProxyService::class.java)
                .setAction(ProxyService.ACTION_START)
                .putExtra(ProxyService.EXTRA_SERVER_ID, key)
                .putExtra(ProxyService.EXTRA_PROVIDER_ID, providerId)
                .putExtra(ProxyService.EXTRA_GROUP, group)
        )
    }

    fun start(context: Context, serverId: String) {
        AppLog.i(TAG, "[SERVICE] start: serverId=$serverId, sdk=${Build.VERSION.SDK_INT}")
        send(
            context,
            Intent(context, ProxyService::class.java)
                .setAction(ProxyService.ACTION_START)
                .putExtra(ProxyService.EXTRA_SERVER_ID, serverId)
        )
    }

    private fun send(context: Context, intent: Intent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
                AppLog.d(TAG, "[SERVICE] startForegroundService отправлен")
            } else {
                context.startService(intent)
                AppLog.d(TAG, "[SERVICE] startService отправлен")
            }
        } catch (t: Exception) {
            AppLog.e(TAG, "[SERVICE] не удалось запустить ProxyService (action=${intent.action})", t)
            throw t
        }
    }

    fun stop(context: Context) {
        AppLog.i(TAG, "[SERVICE] stop: отправляю ACTION_STOP")
        try {
            context.startService(
                Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_STOP)
            )
            AppLog.d(TAG, "[SERVICE] stop: intent отправлен")
        } catch (t: Exception) {
            AppLog.e(TAG, "[SERVICE] не удалось остановить ProxyService", t)
            throw t
        }
    }
}
