package com.xrayclient.app.core

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * AmneziaWG-конфиг (INI: [Interface] + [Peer], либо ключ vpn://...) и перевод в uapi-скрипт
 * ядра amneziawg-go: ключи в uapi — hex, обфускация Amnezia задаётся Jc/Jmin/Jmax/S1..S4/H1..H4/I1..I5,
 * новые параметры AWG 3.x (HeaderProtectionKey, RandomTrailers, DisableCookies, тайминги) тоже передаются.
 */
data class AwgConfig(
    val privateKey: String = "",          // hex
    val addresses: List<String> = emptyList(),   // CIDR, как в .conf
    val dns: List<String> = emptyList(),
    val mtu: Int = 1420,
    val peerPublicKey: String = "",       // hex
    val presharedKey: String = "",        // hex, может быть пустым
    val allowedIps: List<String> = emptyList(),
    val endpointHost: String = "",
    val endpointPort: Int = 51820,
    val keepalive: String? = null,        // int или диапазон "25-35" — UAPI ядра принимает оба
    /** Обфускация/параметры AWG: имя ключа uapi -> строковое значение (число, диапазон, hex или bool). */
    val obfuscation: List<Pair<String, String>> = emptyList()
) {
    // IpcSet принимает только тело uapi-скрипта: строка "set=1" здесь лишняя (device.IpcSetOperation).
    fun toUapi(): String = buildString {
        append("private_key=").append(privateKey).append('\n')
        // Параметры обфускации — ключи устройства: их надо отдать до public_key,
        // иначе парсер уже в контексте пира и отвечает "invalid UAPI peer key".
        obfuscation.forEach { (key, value) -> append(key).append('=').append(value).append('\n') }
        append("replace_peers=true\n")
        append("public_key=").append(peerPublicKey).append('\n')
        if (presharedKey.isNotEmpty()) append("preshared_key=").append(presharedKey).append('\n')
        // UAPI разбирает endpoint через net.SplitHostPort: IPv6 требует скобок.
        val host = if (endpointHost.contains(':')) "[$endpointHost]" else endpointHost
        append("endpoint=").append(host).append(':').append(endpointPort).append('\n')
        keepalive?.let { append("persistent_keepalive_interval=").append(it).append('\n') }
        append("replace_allowed_ips=true\n")
        val ips = allowedIps.ifEmpty { listOf("0.0.0.0/0", "::/0") }
        ips.forEach { append("allowed_ip=").append(it).append('\n') }
    }

    /** Адреса tun в виде (ip, префикс) для VpnService.Builder. */
    fun addressParts(): List<Pair<String, Int>> = addresses.mapNotNull { cidr ->
        val ip = cidr.substringBefore('/').trim()
        if (ip.isEmpty()) return@mapNotNull null
        val prefix = cidr.substringAfter('/', "").trim().toIntOrNull()
            ?: if (ip.contains(':')) 128 else 32
        ip to prefix.coerceIn(0, if (ip.contains(':')) 128 else 32)
    }

    companion object {
        private val OBFUSCATION_KEYS = listOf(
            "jc", "jmin", "jmax", "s1", "s2", "s3", "s4",
            "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5"
        )
        private val RANGE_KEYS = listOf(
            "rekeyaftertime" to "rekey_after_time",
            "rekeytimeout" to "rekey_timeout",
            "rejectaftertime" to "reject_after_time",
            "keepalivetimeout" to "keepalive_timeout",
            "maxhandshakeattempts" to "max_handshake_attempts",
            "contentpaddingaddition" to "content_padding_addition"
        )
        private val BOOL_KEYS = listOf(
            "randomtrailers" to "random_trailers",
            "disablecookies" to "disable_cookies"
        )

        /** Поддерживает обычный INI-конфиг и экспорт AmneziaVPN ключом vpn:// (JSON в zlib+base64url). */
        fun parse(text: String): AwgConfig? {
            val clean = text.removePrefix("\uFEFF").trim()
            if (clean.isEmpty()) return null
            val vpnLine = clean.lineSequence().map { it.trim() }.firstOrNull {
                it.startsWith("vpn://", ignoreCase = true)
            }
            if (vpnLine != null) return parseVpnKey(vpnLine)
            return parseIni(clean)
        }

        private fun parseIni(text: String): AwgConfig? {
            val iface = mutableMapOf<String, String>()
            val peer = mutableMapOf<String, String>()
            var section = ""
            // ponytail: берём только первый [Peer]; несколько пиров в мобильном профиле не встречаются
            var peerIndex = -1
            text.removePrefix("\uFEFF").lineSequence().forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) return@forEach
                if (line.startsWith("[")) {
                    section = line.trim('[', ']').trim().lowercase()
                    if (section == "peer") peerIndex++
                    return@forEach
                }
                val idx = line.indexOf('=')
                if (idx <= 0) return@forEach
                val key = line.substring(0, idx).trim().lowercase().replace("_", "").replace("-", "")
                val value = line.substring(idx + 1).trim()
                when (section) {
                    "interface" -> iface[key] = value
                    "peer" -> if (peerIndex == 0) peer[key] = value
                }
            }
            val privateKey = wireGuardHex(iface["privatekey"]) ?: return null
            val peerKey = wireGuardHex(peer["publickey"]) ?: return null
            val (host, port) = splitEndpoint(peer["endpoint"] ?: iface["endpoint"])
            if (host.isEmpty()) return null
            val obf = buildList {
                OBFUSCATION_KEYS.forEach { key ->
                    iface[key]?.takeIf { it.isNotBlank() }?.let { add(key to it) }
                }
                iface["headerprotectionkey"]?.takeIf { it.isNotBlank() }?.let { raw ->
                    wireGuardHex(raw)?.let { add("header_protection_key" to it) }
                }
                RANGE_KEYS.forEach { (ini, uapi) ->
                    iface[ini]?.takeIf { it.isNotBlank() }?.let { add(uapi to it) }
                }
                BOOL_KEYS.forEach { (ini, uapi) ->
                    iface[ini]?.let { boolValue(it) }?.let { add(uapi to it) }
                }
            }
            return AwgConfig(
                privateKey = privateKey,
                addresses = csv(iface["address"]),
                dns = csv(iface["dns"]),
                mtu = iface["mtu"]?.toIntOrNull() ?: 1420,
                peerPublicKey = peerKey,
                presharedKey = wireGuardHex(peer["presharedkey"]) ?: "",
                allowedIps = csv(peer["allowedips"]),
                endpointHost = host,
                endpointPort = port,
                keepalive = peer["persistentkeepalive"]?.takeIf { it.isNotBlank() },
                obfuscation = obf
            )
        }

        private fun parseVpnKey(encoded: String): AwgConfig? {
            val payload = encoded.trim().removePrefix("vpn://").removePrefix("VPN://").trim()
            val raw = base64Decode(payload, urlSafe = true)
                ?: base64Decode(payload, urlSafe = false)
                ?: return null
            val jsonBytes = inflateVpn(raw) ?: return null
            val root = runCatching {
                Json.parseToJsonElement(jsonBytes.toString(Charsets.UTF_8)).jsonObject
            }.getOrNull() ?: return null
            val awg = (root["containers"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.get("awg") as? JsonObject }
                ?.firstOrNull()
                ?: (root["awg"] as? JsonObject)
                ?: return null
            val last = awg["last_config"]?.jsonPrimitive?.contentOrNull?.let {
                runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
            }
            val confText = last?.get("config")?.jsonPrimitive?.contentOrNull
                ?: awg["config"]?.jsonPrimitive?.contentOrNull
                ?: return null
            val dns1 = root.str("dns1") ?: last?.str("dns1") ?: "1.1.1.1"
            val dns2 = root.str("dns2") ?: last?.str("dns2") ?: "1.0.0.1"
            var conf = confText
                .replace("\$PRIMARY_DNS", dns1)
                .replace("\$SECONDARY_DNS", dns2)
                .replace("\${PRIMARY_DNS}", dns1)
                .replace("\${SECONDARY_DNS}", dns2)
            val mtu = last?.str("mtu") ?: awg.str("mtu")
            if (mtu != null && conf.lineSequence().none { it.trim().startsWith("MTU", ignoreCase = true) }) {
                val lines = conf.lines().toMutableList()
                val ifaceIdx = lines.indexOfFirst { it.trim().equals("[Interface]", ignoreCase = true) }
                if (ifaceIdx >= 0) lines.add(ifaceIdx + 1, "MTU = $mtu")
                conf = lines.joinToString("\n")
            }
            return parseIni(conf)
        }

        private fun JsonObject?.str(key: String): String? =
            this?.get(key)?.jsonPrimitive?.contentOrNull

        private fun inflateVpn(raw: ByteArray): ByteArray? {
            fun inflate(offset: Int): ByteArray? {
                if (offset >= raw.size) return null
                val inflater = Inflater()
                return try {
                    inflater.setInput(raw, offset, raw.size - offset)
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    while (!inflater.finished()) {
                        val n = inflater.inflate(buf)
                        if (n > 0) out.write(buf, 0, n) else if (n == 0) break
                    }
                    out.toByteArray().takeIf { it.isNotEmpty() }
                } catch (e: Exception) {
                    null
                } finally {
                    inflater.end()
                }
            }
            // Amnezia vpn://: 4 байта длины (big-endian) + zlib-поток JSON.
            return inflate(4) ?: inflate(0)
        }

        private fun boolValue(value: String): String? = when (value.trim().lowercase()) {
            "on", "true", "1", "yes" -> "true"
            "off", "false", "0", "no" -> "false"
            else -> null
        }

        private fun csv(value: String?): List<String> =
            value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

        private fun splitEndpoint(value: String?): Pair<String, Int> {
            val raw = value?.trim().orEmpty()
            if (raw.isEmpty()) return "" to 51820
            if (raw.startsWith("[")) {
                val close = raw.indexOf(']')
                if (close < 0) return "" to 51820
                val host = raw.substring(1, close)
                val port = raw.substring(close + 1).removePrefix(":").toIntOrNull() ?: 51820
                return host to port
            }
            val colon = raw.lastIndexOf(':')
            if (colon <= 0) return raw to 51820
            return raw.substring(0, colon) to (raw.substring(colon + 1).toIntOrNull() ?: 51820)
        }

        /** Ключ WireGuard: base64 (32 байта, как в .conf) или уже hex. null — ключ битый. */
        private fun wireGuardHex(value: String?): String? {
            val v = value?.trim().orEmpty()
            if (v.isEmpty()) return null
            if (v.length == 64 && v.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return v.lowercase()
            val bytes = base64Decode(v, urlSafe = false) ?: return null
            if (bytes.size != 32) return null
            return buildString(64) {
                bytes.forEach { b ->
                    val i = b.toInt() and 0xFF
                    append(HEX[i shr 4]).append(HEX[i and 0x0F])
                }
            }
        }

        internal fun base64Decode(input: String, urlSafe: Boolean): ByteArray? {
            val alphabet = if (urlSafe)
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            else
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val out = ByteArrayOutputStream()
            var buffer = 0
            var bits = 0
            for (ch in input) {
                if (ch.isWhitespace() || ch == '=') continue
                val v = alphabet.indexOf(ch)
                if (v < 0) return null
                buffer = (buffer shl 6) or v
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out.write((buffer shr bits) and 0xFF)
                }
            }
            return out.toByteArray()
        }

        /** URL-safe Base64 без padding: из QR-частей Amnezia собирается обратно vpn://-ключ. */
        internal fun base64UrlEncodeNoPad(bytes: ByteArray): String {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            val out = StringBuilder((bytes.size + 2) / 3 * 4)
            var i = 0
            while (i + 2 < bytes.size) {
                val n = ((bytes[i].toInt() and 0xFF) shl 16) or
                    ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                    (bytes[i + 2].toInt() and 0xFF)
                out.append(alphabet[(n shr 18) and 63])
                out.append(alphabet[(n shr 12) and 63])
                out.append(alphabet[(n shr 6) and 63])
                out.append(alphabet[n and 63])
                i += 3
            }
            when (bytes.size - i) {
                1 -> {
                    val n = (bytes[i].toInt() and 0xFF) shl 16
                    out.append(alphabet[(n shr 18) and 63])
                    out.append(alphabet[(n shr 12) and 63])
                }
                2 -> {
                    val n = ((bytes[i].toInt() and 0xFF) shl 16) or
                        ((bytes[i + 1].toInt() and 0xFF) shl 8)
                    out.append(alphabet[(n shr 18) and 63])
                    out.append(alphabet[(n shr 12) and 63])
                    out.append(alphabet[(n shr 6) and 63])
                }
            }
            return out.toString()
        }

        private const val HEX = "0123456789abcdef"
    }
}
