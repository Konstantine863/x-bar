package com.xrayclient.app.util

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM-тесты NetPing. Сетевой позитивный путь (реальный HEAD/TCP) намеренно
 * не проверяется: юнит-тест должен быть детерминированным и без сети.
 * Проверяем только ветки, которые отказывают ДО установки соединения.
 */
class NetUtilsTest {

    @Test
    fun `httpHeadLatency returns null for empty url`() = runBlocking {
        assertNull(NetPing.httpHeadLatency(""))
    }

    @Test
    fun `httpHeadLatency returns null for blank url`() = runBlocking {
        assertNull(NetPing.httpHeadLatency("   "))
    }

    @Test
    fun `httpHeadLatency returns null for malformed url`() = runBlocking {
        assertNull(NetPing.httpHeadLatency("not a url"))
        assertNull(NetPing.httpHeadLatency("://missing-scheme"))
        assertNull(NetPing.httpHeadLatency("http://"))
    }

    @Test
    fun `httpHeadLatency returns null for non-http scheme`() = runBlocking {
        // URL.openConnection() не открывает соединение до responseCode, поэтому сети здесь нет.
        assertNull(NetPing.httpHeadLatency("ftp://example.com/"))
        assertNull(NetPing.httpHeadLatency("file:/tmp/ping-test"))
    }
}
