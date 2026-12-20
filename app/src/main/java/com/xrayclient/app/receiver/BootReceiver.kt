package com.xrayclient.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.xrayclient.app.data.DataStoreManager
import com.xrayclient.app.service.ProxyService
import androidx.core.content.ContextCompat
import com.xrayclient.app.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        AppLog.i(TAG, "[BOOT] onReceive: action=${intent.action}")
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) {
            AppLog.d(TAG, "[BOOT] не ACTION_BOOT_COMPLETED, игнорирую")
            return
        }

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = DataStoreManager(context.applicationContext)
                val autoStart = store.loadAutoStart()
                AppLog.d(TAG, "[BOOT] autostart=$autoStart")
                if (!autoStart) {
                    AppLog.d(TAG, "[BOOT] автозапуск выключен, выходим")
                    return@launch
                }
                val serverId = store.loadLastServerId()
                AppLog.d(TAG, "[BOOT] lastServerId=$serverId")
                if (serverId == null) {
                    AppLog.w(TAG, "[BOOT] нет последнего сервера, автозапуск невозможен")
                    return@launch
                }
                // Согласие на VPN выдаётся один раз и сохраняется между перезагрузками.
                val prepare = VpnService.prepare(context)
                AppLog.i(
                    TAG,
                    "[BOOT] VpnService.prepare: " +
                        if (prepare == null) "разрешение уже есть" else "требуется подтверждение (intent=$prepare)"
                )
                if (prepare != null) {
                    AppLog.w(TAG, "[BOOT] нет VPN-разрешения, автозапуск пропущен")
                    return@launch
                }
                AppLog.i(TAG, "[BOOT] запускаю ProxyService: serverId=$serverId")
                val serviceIntent = Intent(context, ProxyService::class.java).apply {
                    action = ProxyService.ACTION_START
                    putExtra(ProxyService.EXTRA_SERVER_ID, serverId)
                }
                ContextCompat.startForegroundService(context, serviceIntent)
                AppLog.i(TAG, "[BOOT] ProxyService запущен")
            } catch (t: Exception) {
                AppLog.e(TAG, "[BOOT] ошибка автозапуска после перезагрузки", t)
            } finally {
                AppLog.d(TAG, "[BOOT] завершение обработки, pending.finish()")
                pending.finish()
            }
        }
    }

    private companion object {
        private const val TAG = "BootReceiver"
    }
}
