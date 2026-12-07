package com.xrayclient.app.service

import android.content.Context
import com.xrayclient.app.util.AppLog
import org.amnezia.awg.hevtunnel.TProxyService
import java.io.File

/**
 * tun2socks: заворачивает трафик из VPN-дескриптора в локальный SOCKS xray-core.
 */
object HevTunnel {

    private const val TAG = "HevTunnel"
    private const val DEFAULT_SOCKS_PORT = 10808

    /**
     * Порт SOCKS в hev.yaml обязан совпадать с socks-inbound в конфиге xray,
     * иначе tun2socks не подключится и туннель не поднимется.
     */
    fun start(
        context: Context,
        fd: Int,
        socksUser: String = "",
        socksPass: String = "",
        socksPort: Int = DEFAULT_SOCKS_PORT
    ) {
        val file = File(context.filesDir, "hev.yaml")
        val config = buildConfig(socksPort, socksUser, socksPass)
        // В лог YAML попадает только замаскированный: логин и пароль SOCKS — секреты.
        val masked = config
            .replace("username: \"${escape(socksUser)}\"", "username: \"***\"")
            .replace("password: \"${escape(socksPass)}\"", "password: \"***\"")
        AppLog.i(
            TAG,
            "[TUN] start: конфиг ${file.absolutePath}, fd=$fd, socks-port=$socksPort, socks-auth=" +
                if (socksUser.isNotEmpty() && socksPass.isNotEmpty()) "manual" else "noauth"
        )
        AppLog.d(TAG, "[TUN] YAML:\n$masked")
        try {
            if (!file.exists() || file.readText() != config) {
                file.writeText(config)
                AppLog.d(TAG, "[TUN] hev.yaml записан заново")
            } else {
                AppLog.d(TAG, "[TUN] hev.yaml актуален, перезапись не нужна")
            }
            AppLog.d(TAG, "[TUN] вызов TProxyService.TProxyStartService(path=${file.absolutePath}, fd=$fd)")
            TProxyService.TProxyStartService(file.absolutePath, fd)
            AppLog.i(TAG, "[TUN] TProxyService.TProxyStartService выполнен успешно")
        } catch (t: Throwable) {
            AppLog.e(TAG, "[TUN] ошибка запуска tun2socks (fd=$fd)", t)
            throw t
        }
    }

    /**
     * YAML для hev-socks5-tunnel: логин/пароль добавляются только когда заданы оба,
     * иначе конфиг байт-в-байт как раньше (SOCKS без авторизации).
     */
    private fun buildConfig(socksPort: Int, socksUser: String, socksPass: String): String {
        val base = "tunnel:\n" +
            "  mtu: 8500\n" +
            "  log-level: warn\n" +
            "socks5:\n" +
            "  port: $socksPort\n" +
            "  address: 127.0.0.1\n" +
            "  udp: udp\n"
        if (socksUser.isEmpty() || socksPass.isEmpty()) return base
        return base +
            "  username: \"${escape(socksUser)}\"\n" +
            "  password: \"${escape(socksPass)}\"\n"
    }

    /** Экранирование для YAML в двойных кавычках. */
    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\r", "\\r")
        .replace("\n", "\\n")

    fun stop() {
        AppLog.i(TAG, "[TUN] stop: вызов TProxyService.TProxyStopService()")
        try {
            TProxyService.TProxyStopService()
            AppLog.d(TAG, "[TUN] TProxyService.TProxyStopService выполнен")
        } catch (t: Throwable) {
            AppLog.e(TAG, "[TUN] ошибка остановки tun2socks", t)
            throw t
        }
    }
}
