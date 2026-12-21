package com.xrayclient.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AmneziaQrTest {
    private fun frame(total: Int, index: Int, chunk: ByteArray): String {
        val out = ByteArray(8 + chunk.size)
        out[0] = (AmneziaQr.MAGIC shr 8).toByte()
        out[1] = AmneziaQr.MAGIC.toByte()
        out[2] = total.toByte()
        out[3] = index.toByte()
        val len = chunk.size
        out[4] = (len ushr 24).toByte()
        out[5] = (len ushr 16).toByte()
        out[6] = (len ushr 8).toByte()
        out[7] = len.toByte()
        chunk.copyInto(out, 8)
        return AwgConfig.base64UrlEncodeNoPad(out)
    }

    @Test
    fun assemblesSplitAmneziaQrOutOfOrderAndIgnoresDuplicates() {
        val original = ByteArray(1000) { ((it * 7 + 3) and 0xFF).toByte() }
        val first = frame(2, 0, original.copyOfRange(0, AmneziaQr.CHUNK_BYTES))
        val second = frame(2, 1, original.copyOfRange(AmneziaQr.CHUNK_BYTES, original.size))
        val assembler = AmneziaQrAssembler()

        val step1 = assembler.accept(second)
        assertNotNull(step1)
        assertNull(step1!!.result)
        assertEquals(1, step1.got)
        assertEquals(2, step1.total)

        val duplicate = assembler.accept(second)
        assertNull(duplicate!!.result)
        assertEquals(1, duplicate.got)

        val done = assembler.accept(first)
        assertNotNull(done)
        val result = done!!.result
        assertNotNull(result)
        assertEquals(2, done.got)
        val encoded = result!!.removePrefix("vpn://")
        val decoded = AwgConfig.base64Decode(encoded, urlSafe = true)
        assertArrayEquals(original, decoded)
    }

    @Test
    fun nonFrameValuesAreRejected() {
        assertNull(AmneziaQr.parseFrame("xbar-share://192.168.1.2:5000?token=abc"))
        assertNull(AmneziaQr.parseFrame("https://example.com/sub"))
        assertNull(AmneziaQr.parseFrame("not-base64!"))
        assertNull(AmneziaQr.parseFrame(""))
        assertNull(AmneziaQrAssembler().accept("xbar-share://host"))
    }
}
