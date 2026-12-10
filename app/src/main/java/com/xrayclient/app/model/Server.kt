package com.xrayclient.app.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class Server(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    /** Группа (например название подписки/конфига), пустая — «Без группы». */
    val group: String = "",
    /** Описание группы из подписки (meta.serverDescription). */
    val groupDescription: String = "",
    /** Описание подключения из подписки; пусто — в списке показываем тип (VLESS · XHTTP). */
    val description: String = "",
    /** Провайдер (подписка), из которой пришёл узел; пусто — добавлен вручную. */
    val providerId: String = "",
    val protocol: Protocol = Protocol.VLESS,
    val address: String = "",
    val port: Int = 443,

    // Учётные данные
    val uuid: String = "",          // VLESS / VMess id
    val username: String = "",      // SOCKS
    val password: String = "",      // Trojan / Shadowsocks / SOCKS
    val method: String = "",        // Shadowsocks: aes-256-gcm и т.п.
    val alterId: Int = 0,           // VMess

    // Транспорт
    val network: String = "tcp",    // tcp, ws, grpc, h2, http, xhttp
    val path: String = "",
    val host: String = "",
    val serviceName: String = "",   // gRPC

    // TLS / REALITY
    val tls: String = "none",       // none, tls, reality
    val sni: String = "",
    val alpn: String = "",
    val fingerprint: String = "",
    val publicKey: String = "",     // REALITY
    val shortId: String = "",       // REALITY
    val allowInsecure: Boolean = false,
    val flow: String = "",

    // Hysteria2: obfs (salamander) поверх QUIC; password — это auth-строка
    val obfs: String = "",
    val obfsPassword: String = "",

    /** AmneziaWG: исходный .conf целиком (разбирается в AwgConfig при подключении). */
    val awgConfig: String = "",

    /** Оригинальный streamSettings из подписки (JSON). Пусто — строим из полей выше. */
    val streamJson: String = "",

    val trafficStats: TrafficStats = TrafficStats()
)

enum class Protocol {
    VLESS,
    VMess,
    Trojan,
    Shadowsocks,
    Socks,
    Hysteria2,
    AmneziaWG
}

@Serializable
data class TrafficStats(
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L
)
