package com.xrayclient.app.core

import java.io.ByteArrayOutputStream

/**
 * AmneziaVPN разбивает длинный vpn://-ключ на несколько QR-кадров.
 * Кадр в base64url (без padding) — QDataStream big-endian:
 * qint16 magic=1984, quint8 count, quint8 index, quint32 length, затем chunk.
 */
object AmneziaQr {
    const val MAGIC = 1984
    const val CHUNK_BYTES = 850

    data class Frame(val total: Int, val index: Int, val data: ByteArray)
    data class Step(val result: String? = null, val got: Int = 0, val total: Int = 0)

    fun parseFrame(raw: String): Frame? {
        val text = raw.trim()
        if (text.isEmpty() || text.contains("://")) return null
        val bytes = AwgConfig.base64Decode(text, urlSafe = true) ?: return null
        if (bytes.size < 8) return null
        val magic = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        if (magic != MAGIC) return null
        val total = bytes[2].toInt() and 0xFF
        val index = bytes[3].toInt() and 0xFF
        val length = ((bytes[4].toInt() and 0xFF) shl 24) or
            ((bytes[5].toInt() and 0xFF) shl 16) or
            ((bytes[6].toInt() and 0xFF) shl 8) or
            (bytes[7].toInt() and 0xFF)
        if (total !in 1..255 || index >= total || length != bytes.size - 8) return null
        return Frame(total, index, bytes.copyOfRange(8, bytes.size))
    }
}

class AmneziaQrAssembler {
    private var total = 0
    private val chunks = arrayOfNulls<ByteArray>(256)
    private var completed = false

    fun accept(raw: String): AmneziaQr.Step? {
        if (completed) return null
        val frame = AmneziaQr.parseFrame(raw) ?: return null
        if (frame.total != total) {
            total = frame.total
            chunks.fill(null)
        }
        chunks[frame.index] = frame.data
        val got = (0 until total).count { chunks[it] != null }
        if (got == total) {
            val out = ByteArrayOutputStream()
            for (i in 0 until total) out.write(chunks[i]!!)
            completed = true
            return AmneziaQr.Step(
                result = "vpn://" + AwgConfig.base64UrlEncodeNoPad(out.toByteArray()),
                got = got,
                total = total
            )
        }
        return AmneziaQr.Step(got = got, total = total)
    }
}
