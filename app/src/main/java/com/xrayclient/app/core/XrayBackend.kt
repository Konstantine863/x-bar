package com.xrayclient.app.core

/** Выбор Xray-ядра для новых подключений. Неизвестное значение означает стабильный Go. */
enum class XrayBackend(val storedValue: String) {
    GO("go"),
    RUST("rust");

    companion object {
        fun fromStored(raw: String?): XrayBackend =
            entries.firstOrNull { it.storedValue == raw?.trim()?.lowercase() } ?: GO
    }
}

/** Общий контракт Go Xray-core и экспериментального Rust xray-rust для SOCKS-режима. */
interface XrayCoreEngine {
    fun start(config: String, geoDir: String? = null): Boolean
    fun stop()
    /** Байты (upload, download), накопленные с предыдущего вызова. */
    fun traffic(): Pair<Long, Long>
    fun lastError(): String?
    fun isRunning(): Boolean
}
