package com.xrayclient.app.awg

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.xrayclient.app.util.AppLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Клиент движка AmneziaWG в отдельном процессе :awg. */
object AwgEngineClient {
    private const val TAG = "AwgEngineClient"
    private const val BIND_TIMEOUT_MS = 5_000L
    private val lock = Any()
    private var appContext: Context? = null
    private var connection: ServiceConnection? = null
    @Volatile private var engine: IAwgEngine? = null

    private fun bindLocked(context: Context): Boolean {
        if (engine != null) return true
        val ctx = context.applicationContext
        appContext = ctx
        val latch = CountDownLatch(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                engine = IAwgEngine.Stub.asInterface(service)
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                engine = null
            }
            override fun onBindingDied(name: ComponentName?) {
                engine = null
            }
        }
        val ok = runCatching {
            ctx.bindService(Intent(ctx, AwgEngineService::class.java), conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!ok) return false
        connection = conn
        val connected = latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (!connected) {
            unbindLocked()
            return false
        }
        return engine != null
    }

    private fun unbindLocked() {
        val conn = connection
        connection = null
        engine = null
        val ctx = appContext
        if (conn != null && ctx != null) runCatching { ctx.unbindService(conn) }
    }

    fun start(context: Context, pfd: ParcelFileDescriptor, mtu: Long, uapiConfig: String): String {
        synchronized(lock) {
            if (!bindLocked(context)) return "не удалось подключить сервис AmneziaWG"
            return try {
                val err = engine?.start(pfd, mtu, uapiConfig) ?: "сервис AmneziaWG недоступен"
                if (err.isNotEmpty()) unbindLocked()
                err
            } catch (t: Throwable) {
                AppLog.e(TAG, "[AWG] ошибка запуска в :awg", t)
                unbindLocked()
                t.message ?: t.javaClass.simpleName
            }
        }
    }

    fun stats(): String = synchronized(lock) {
        runCatching { engine?.stats() ?: "" }.getOrDefault("")
    }

    fun stop() = synchronized(lock) {
        runCatching { engine?.stop() }.onFailure { AppLog.w(TAG, "[AWG] ошибка остановки в :awg: ${it.message}") }
        unbindLocked()
        Unit
    }
}
