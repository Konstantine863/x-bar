package com.xrayclient.app.core

import kotlinx.coroutines.flow.MutableStateFlow

enum class ConnState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

/**
 * Общее состояние туннеля для UI и сервиса (один процесс).
 */
object RuntimeStatus {
    val state = MutableStateFlow(ConnState.DISCONNECTED)
    val serverId = MutableStateFlow<String?>(null)
    val host = MutableStateFlow<String?>(null)
    val port = MutableStateFlow(0)
    val upload = MutableStateFlow(0L)
    val download = MutableStateFlow(0L)
    val error = MutableStateFlow<String?>(null)

    fun reset() {
        state.value = ConnState.DISCONNECTED
        serverId.value = null
        host.value = null
        port.value = 0
        upload.value = 0L
        download.value = 0L
        error.value = null
    }
}
