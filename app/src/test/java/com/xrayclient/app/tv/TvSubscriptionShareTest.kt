package com.xrayclient.app.tv

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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

    /** Приёмник должен принимать только подписки, подписанные одноразовым токеном из QR. */
    private data class Attempt(val response: String?, val accepted: String?, val error: String?)
    private val token = "a".repeat(64)
    private val wireJson = Json { ignoreUnknownKeys = true }
    private val httpsSubscription = "https://example.com/sub.xml?token=user-secret"
    private val awgSubscription = listOf(
        "[Interface]",
        "PrivateKey = " + "a".repeat(64),
        "Address = 10.8.1.2/32",
        "[Peer]",
        "PublicKey = " + "b".repeat(64),
        "AllowedIPs = 0.0.0.0/0",
        "Endpoint = awg.example.com:51821"
    ).joinToString("\n")

    private suspend fun sendRaw(port: Int, raw: String): String? = withContextIo {
        connect(port).use { client ->
            client.soTimeout = 3000
            // Протокол построчный: без завершающего перевода строки сервер ждёт продолжения пакета.
            val line = if (raw.endsWith("\n")) raw else raw + "\n"
            client.getOutputStream().apply {
                write(line.toByteArray(Charsets.UTF_8))
                flush()
            }
            runCatching { BufferedReader(InputStreamReader(client.getInputStream())).readLine() }.getOrNull()
        }
    }

    /** Корректный пакет должен завершить сервер и вернуть ровно переданную подписку. */
    private fun attemptAccepted(raw: String): Attempt = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val accepted = AtomicReference<String?>()
        val error = AtomicReference<String?>()
        val payload = TvSubscriptionShare.QrPayload("127.0.0.1", port, token, System.currentTimeMillis())
        val receiver = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.set(it) }, { error.set(it) })
        }
        val response = sendRaw(port, raw)
        receiver.join()
        Attempt(response, accepted.get(), error.get())
    }

    /** Все попытки отклоняются, после чего тот же сервер принимает настоящую подписку. */
    private fun assertRejected(rawPayloads: List<Pair<String, String>>) = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val accepted = AtomicReference<String?>()
        val error = AtomicReference<String?>()
        val payload = TvSubscriptionShare.QrPayload("127.0.0.1", port, token, System.currentTimeMillis())
        val receiver = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.set(it) }, { error.set(it) })
        }
        for ((label, raw) in rawPayloads) {
            val response = sendRaw(port, raw)
            assertEquals(label, "{\"status\":\"error\"}", response)
            assertNull(label, accepted.get())
            assertNull(label, error.get())
            assertTrue("$label: сервер должен продолжать ждать подписку", receiver.isActive)
        }
        val delivered = TvSubscriptionShare.sendSubscriptionToTv("127.0.0.1", port, httpsSubscription, token)
        assertEquals(TvSubscriptionShare.TransferResult.SUCCESS, delivered)
        receiver.join()
        assertEquals(httpsSubscription, accepted.get())
        assertNull(error.get())
    }

    private suspend fun connect(port: Int): Socket {
        val deadline = System.nanoTime() + 3_000_000_000L
        while (true) {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress("127.0.0.1", port), 250)
                return socket
            } catch (e: IOException) {
                socket.close()
                if (System.nanoTime() >= deadline) throw e
                delay(20)
            }
        }
    }

    private suspend fun <T> withContextIo(block: suspend () -> T): T = kotlinx.coroutines.withContext(Dispatchers.IO) { block() }

    @Test
    fun acceptsValidSubscriptionAndReturnsIt() {
        val raw = wireJson.encodeToString(TvSubscriptionShare.SubscriptionPayload(httpsSubscription, token))
        val result = attemptAccepted(raw)
        assertEquals("invalid receiver result: $result", "{\"status\":\"ok\"}", result.response)
        assertEquals(httpsSubscription, result.accepted)
        assertNull(result.error)
    }

    @Test
    fun acceptsAmneziaStaticSubscription() {
        val raw = wireJson.encodeToString(TvSubscriptionShare.SubscriptionPayload(awgSubscription, token))
        val result = attemptAccepted(raw)
        assertEquals("invalid receiver result: $result", "{\"status\":\"ok\"}", result.response)
        assertEquals(awgSubscription, result.accepted)
    }

    @Test
    fun rejectsDataThatIsNotASubscription() {
        val invalid = listOf(
            "plain text" to "hello world",
            "node link" to "vless://11111111-2222-3333-4444-555555555555@example.com:443#node",
            "unknown scheme" to "ftp://example.com/sub.xml",
            "url with forged suffix" to "https://example.com/sub.xml\nfake data",
            "json instead of a subscription" to "{\"servers\":[]}",
            "empty" to "   "
        )
        assertRejected(invalid.map { (label, value) ->
            label to wireJson.encodeToString(TvSubscriptionShare.SubscriptionPayload(value, token))
        })
    }

    @Test
    fun rejectsExtraMissingOrWrongFields() {
        val wrongToken = wireJson.encodeToString(TvSubscriptionShare.SubscriptionPayload(httpsSubscription, "wrong"))
        val extraField = "{\"subscriptionUrl\":\"$httpsSubscription\",\"token\":\"$token\",\"admin\":true}"
        val missingToken = "{\"subscriptionUrl\":\"$httpsSubscription\"}"
        val numericUrl = "{\"subscriptionUrl\":123,\"token\":\"$token\"}"
        val expiredField = "{\"subscriptionUrl\":\"$httpsSubscription\",\"token\":\"$token\",\"expireAt\":0}"
        assertRejected(listOf(
            "wrong token" to wrongToken,
            "extra field" to extraField,
            "expired-like extra" to expiredField,
            "missing token" to missingToken,
            "numeric URL" to numericUrl
        ))
    }

    @Test
    fun oversizedOrMalformedAttemptDoesNotBlockValidTransfer() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val accepted = AtomicReference<String?>()
        val error = AtomicReference<String?>()
        val payload = TvSubscriptionShare.QrPayload("127.0.0.1", port, token, System.currentTimeMillis())
        val receiver = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.set(it) }, { error.set(it) })
        }
        val rejected = withContextIo {
            connect(port).use { client ->
                client.soTimeout = 3000
                runCatching {
                    client.getOutputStream().write(ByteArray(65_537) { 'x'.code.toByte() })
                    client.getOutputStream().flush()
                    BufferedReader(InputStreamReader(client.getInputStream())).readLine()
                }.getOrNull()
            }
        }
        assertTrue("Слишком большой пакет не должен быть принят: $rejected", rejected != "{\"status\":\"ok\"}")
        assertNull(accepted.get())
        assertFalse(receiver.isCompleted)
        val result = TvSubscriptionShare.sendSubscriptionToTv("127.0.0.1", port, httpsSubscription, token)
        assertEquals(TvSubscriptionShare.TransferResult.SUCCESS, result)
        receiver.join()
        assertEquals(httpsSubscription, accepted.get())
        assertNull(error.get())
    }

    @Test
    fun expiredCodeNeverDeliversSubscription() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val accepted = AtomicReference<String?>()
        val error = AtomicReference<String?>()
        val expired = TvSubscriptionShare.QrPayload("127.0.0.1", port, token, System.currentTimeMillis() - 16 * 60_000L)
        TvSubscriptionShare.startServerAndReceiveSubscription(expired, { accepted.set(it) }, { error.set(it) })
        assertNull(accepted.get())
        assertNotNull(error.get())
    }

    @Test
    fun overlappingStartsShareOneListenerAndDeliverOnce() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val payload = TvSubscriptionShare.QrPayload("127.0.0.1", port, token, System.currentTimeMillis())
        val accepted = AtomicInteger()
        val firstError = AtomicReference<String?>()
        val secondError = AtomicReference<String?>()
        val first = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.incrementAndGet() }, { firstError.set(it) })
        }
        val second = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.incrementAndGet() }, { secondError.set(it) })
        }
        delay(300)
        val result = TvSubscriptionShare.sendSubscriptionToTv("127.0.0.1", port, httpsSubscription, token)
        withTimeout(3000) {
            first.join()
            second.join()
        }
        assertEquals(TvSubscriptionShare.TransferResult.SUCCESS, result)
        assertEquals("подписка должна быть принята ровно один раз", 1, accepted.get())
        assertNull("первый запуск не должен получать ошибку", firstError.get())
        assertNull("повторный запуск не должен пытаться занять тот же порт", secondError.get())
    }

    @Test
    fun waitingStartTakesOverWhenActiveListenerIsCancelled() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val payload = TvSubscriptionShare.QrPayload("127.0.0.1", port, token, System.currentTimeMillis())
        val accepted = AtomicInteger()
        val firstError = AtomicReference<String?>()
        val secondError = AtomicReference<String?>()
        val first = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.incrementAndGet() }, { firstError.set(it) })
        }
        connect(port).close()
        val second = launch(Dispatchers.IO) {
            TvSubscriptionShare.startServerAndReceiveSubscription(payload, { accepted.incrementAndGet() }, { secondError.set(it) })
        }
        delay(100)
        first.cancelAndJoin()
        val result = TvSubscriptionShare.sendSubscriptionToTv("127.0.0.1", port, httpsSubscription, token)
        withTimeout(3000) { second.join() }
        assertEquals(TvSubscriptionShare.TransferResult.SUCCESS, result)
        assertEquals(1, accepted.get())
        assertNull(firstError.get())
        assertNull(secondError.get())
    }

    @Test
    fun acceptsOnlySupportedSubscriptionFormatsWithoutForeignLines() {
        assertTrue(TvSubscriptionShare.isShareableSubscription(httpsSubscription))
        assertTrue(TvSubscriptionShare.isShareableSubscription("http://example.com:8080/sub"))
        assertTrue(TvSubscriptionShare.isShareableSubscription(awgSubscription))
        assertTrue(TvSubscriptionShare.isShareableSubscription(awgSubscription + "\n\n" + awgSubscription.replace("10.8.1.2", "10.8.1.3")))
        assertFalse(TvSubscriptionShare.isShareableSubscription("https://example.com/sub with space"))
        assertFalse(TvSubscriptionShare.isShareableSubscription("https://example.com/sub\nevil"))
        assertFalse(TvSubscriptionShare.isShareableSubscription("javascript:alert(1)"))
        assertFalse(TvSubscriptionShare.isShareableSubscription("https://"))
        assertFalse(TvSubscriptionShare.isShareableSubscription("  " + awgSubscription))
        assertFalse(TvSubscriptionShare.isShareableSubscription(awgSubscription + "\nevil = data"))
        assertFalse(TvSubscriptionShare.isShareableSubscription(awgSubscription + "\n[Script]\nPostUp = rm -rf /"))
        assertFalse(TvSubscriptionShare.isShareableSubscription(awgSubscription + "\n" + awgSubscription))
        assertFalse(TvSubscriptionShare.isShareableSubscription("vpn://not-a-valid-key"))
        assertFalse(TvSubscriptionShare.isShareableSubscription("vpn://AAAA extra"))
    }
}
