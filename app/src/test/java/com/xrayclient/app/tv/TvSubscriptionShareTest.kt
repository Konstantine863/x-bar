package com.xrayclient.app.tv

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvSubscriptionShareTest {

    @Test
    fun parsesQrPayloadAndSupportsDifferentIpAddresses() {
        val payload = TvSubscriptionShare.parseQrString(
            "xbar-share://192.168.1.120:62248?token=abc123&ts=1700000000000"
        )
        assertNotNull(payload)
        assertEquals("192.168.1.120", payload!!.ip)
        assertEquals(62248, payload.port)
        assertEquals("abc123", payload.token)
        assertEquals(1700000000000L, payload.timestamp)

        val second = TvSubscriptionShare.parseQrString(
            "xbar-share://10.0.0.5:49152?ts=1700000000001&token=def456"
        )
        assertNotNull(second)
        assertEquals("10.0.0.5", second!!.ip)
        assertEquals(49152, second.port)
        assertEquals("def456", second.token)
    }

    @Test
    fun rejectsMalformedQrPayload() {
        assertNull(TvSubscriptionShare.parseQrString("https://example.com:443?token=a"))
        assertNull(TvSubscriptionShare.parseQrString("xbar-share://192.168.1.1?token=a"))
        assertNull(TvSubscriptionShare.parseQrString("xbar-share://192.168.1.1:5000?ts=1"))
        assertNull(TvSubscriptionShare.parseQrString("not a uri"))
    }

    @Test
    fun tokenExpiresAfterFifteenMinutes() {
        val now = System.currentTimeMillis()
        val fresh = TvSubscriptionShare.QrPayload("192.168.1.10", 50000, "token", now - 60_000L)
        val expired = TvSubscriptionShare.QrPayload("192.168.1.10", 50000, "token", now - 16 * 60_000L)
        assertFalse(TvSubscriptionShare.isTokenExpired(fresh))
        assertTrue(TvSubscriptionShare.isTokenExpired(expired))
    }

    @Test
    fun generatesJsonWithSubscriptionUrl() {
        val json = TvSubscriptionShare.generateSubscriptionJson("https://example.com/sub.xml")
        assertTrue(json.contains("\"subscriptionUrl\":\"https://example.com/sub.xml\""))
        val parsed = TvSubscriptionShare.parseQrString("xbar-share://192.168.1.1:1?token=t")
        assertNotNull(parsed)
    }

    @Test
    fun unreachableTvReturnsUnreachable() {
        val port = ServerSocket(0).use { it.localPort }
        val result = runBlocking {
            TvSubscriptionShare.sendSubscriptionToTv("127.0.0.1", port, "https://example.com/sub", "token")
        }
        assertEquals(TvSubscriptionShare.TransferResult.UNREACHABLE, result)
    }

    @Test
    fun transferHandlesOkAndErrorResponses() {
        assertEquals(TvSubscriptionShare.TransferResult.SUCCESS, runTransfer("ok"))
        assertEquals(TvSubscriptionShare.TransferResult.REJECTED, runTransfer("error"))
    }

    private fun runTransfer(status: String): TvSubscriptionShare.TransferResult {
        val received = AtomicReference<String>()
        val server = ServerSocket(0)
        val port = server.localPort
        val worker = thread {
            server.use { socket ->
                socket.accept().use { client ->
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    received.set(reader.readLine())
                    val writer = OutputStreamWriter(client.getOutputStream())
                    writer.write("{\"status\":\"$status\"}\n")
                    writer.flush()
                }
            }
        }
        return try {
            runBlocking {
                TvSubscriptionShare.sendSubscriptionToTv(
                    "127.0.0.1", port, "https://example.com/sub", "token123"
                )
            }
        } finally {
            worker.join(3000)
            server.close()
        }
    }
}
