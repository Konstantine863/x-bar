package com.xrayclient.app.core

import android.util.Base64

/**
 * AmneziaWG-конфиг (INI: [Interface] + [Peer]) и перевод в uapi-скрипт ядра amneziawg-go:
 * ключи в uapi — hex, обфускация Amnezia задаётся Jc/Jmin/Jmax/S1/S2/H1..H4.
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
    val keepalive: Int? = null,
    /** Обфускация Amnezia: имя ключа uapi -> значение. */
    val obfuscation: List<Pair<String, Long>> = emptyList()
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

        fun parse(text: String): AwgConfig? {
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
                keepalive = peer["persistentkeepalive"]?.toIntOrNull(),
                obfuscation = OBFUSCATION_KEYS.mapNotNull { key ->
                    iface[key]?.toLongOrNull()?.let { key to it }
                }
            )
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
            val bytes = try {
                Base64.decode(v, Base64.DEFAULT)
            } catch (e: Exception) {
                null
            } ?: return null
            if (bytes.size != 32) return null
            return buildString(64) {
                bytes.forEach { b ->
                    val i = b.toInt() and 0xFF
                    append(HEX[i shr 4]).append(HEX[i and 0x0F])
                }
            }
        }

        private const val HEX = "0123456789abcdef"
    }
}
