package com.xrayclient.app.awg

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.xrayclient.app.util.AppLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Клиент временного VpnService для пинга AmneziaWG/Wireguard. */
object AwgPingClient {
    private const val TAG = "AwgPingClient"
    private const val BIND_TIMEOUT_MS = 5_000L
    private val lock = Any()

    fun probe(
        context: Context,
        config: String,
        url: String,
        method: String,
        timeoutMs: Int,
        mode: String
    ): Long? = synchronized(lock) {
        val ctx = context.applicationContext
        val latch = CountDownLatch(1)
        var service: IAwgPing? = null
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = IAwgPing.Stub.asInterface(binder)
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) { service = null }
            override fun onBindingDied(name: ComponentName?) { service = null }
        }
        val bound = runCatching {
            ctx.bindService(Intent(ctx, AwgPingService::class.java), conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) return@synchronized null
        return try {
            if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                AppLog.w(TAG, "[AWG-PING] тайм-аут подключения к сервису")
                null
            } else {
                val ms = service?.probe(config, url, method, timeoutMs, mode) ?: -1L
                ms.takeIf { it > 0 }
            }
        } catch (t: Throwable) {
            AppLog.w(TAG, "[AWG-PING] ошибка вызова: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            runCatching { ctx.unbindService(conn) }
        }
    }
}
