package com.xrayclient.app.awg

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.xrayclient.app.util.AppLog
import com.xrayclient.awg.Awg

/**
 * Нативный движок AmneziaWG в отдельном процессе :awg.
 * libawg.so и libgojni.so (xray-core) содержат два Go runtime и не могут жить в одном процессе.
 */
class AwgEngineService : Service() {
    private var running = false

    private val binder = object : IAwgEngine.Stub() {
        override fun start(pfd: ParcelFileDescriptor?, mtu: Long, uapiConfig: String?): String {
            if (pfd == null) return "нет tun fd"
            stopEngine()
            val raw = pfd.detachFd()
            val err = try {
                Awg.start(raw.toLong(), mtu, uapiConfig ?: "")
            } catch (t: Throwable) {
                runCatching { ParcelFileDescriptor.adoptFd(raw).close() }
                t.message ?: t.javaClass.simpleName
            }
            if (err.isNotEmpty()) {
                AppLog.e(TAG, "[AWG] движок не запустился: $err")
                runCatching { Awg.stop() }
                return err
            }
            running = true
            AppLog.i(TAG, "[AWG] движок запущен в процессе :awg (fd=$raw, mtu=$mtu)")
            return ""
        }

        // Awg.stats() сам возвращает пустую строку без запущенного устройства,
        // а обращение к нему загружает libawg.so именно в процессе :awg.
        override fun stats(): String = Awg.stats()

        override fun stop() {
            stopEngine()
        }
    }

    private fun stopEngine() {
        if (!running) return
        running = false
        runCatching { Awg.stop() }.onFailure { AppLog.e(TAG, "[AWG] ошибка остановки движка", it) }
        AppLog.i(TAG, "[AWG] движок остановлен в процессе :awg")
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        stopEngine()
        super.onDestroy()
    }

    private companion object { const val TAG = "AwgEngineService" }
}
