package com.xrayclient.app.awg

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AwgNativeLibraryDeviceTest {
    @Test
    fun nativeBridgeLoadsAndReportsStoppedState() {
        // libawg.so нельзя загружать в процесс instrumentation: его Go/gobind-символы
        // конфликтуют с libgojni.so из xray-core. Поэтому проверяем мост в процессе :awg.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val connected = CountDownLatch(1)
        val engine = AtomicReference<IAwgEngine?>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                engine.set(IAwgEngine.Stub.asInterface(service))
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        assertTrue(
            context.bindService(Intent(context, AwgEngineService::class.java), connection, Context.BIND_AUTO_CREATE)
        )
        try {
            assertTrue("сервис :awg не подключился", connected.await(5, TimeUnit.SECONDS))
            // Первый stats() загружает libawg.so в :awg; без библиотеки для ABI будет ошибка.
            assertEquals("", engine.get()!!.stats())
            engine.get()!!.stop()
        } finally {
            context.unbindService(connection)
        }
    }
}
