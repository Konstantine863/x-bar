package com.xrayclient.app.util

import java.net.URLDecoder

private const val INCY_IMPORT_PREFIX = "incy://import/"

/**
 * Разбирает `incy://import/{SUBSCRIPTION_LINK}` в URL подписки http(s).
 * Ссылка может быть вставлена как есть или percent-encoded; уже готовый URL не декодируем повторно.
 */
internal fun parseIncyImportLink(link: String): String? {
    val trimmed = link.trim()
    if (!trimmed.startsWith(INCY_IMPORT_PREFIX, ignoreCase = true)) return null
    val payload = trimmed.substring(INCY_IMPORT_PREFIX.length).trimStart('/').trim()
    if (payload.startsWith("http://", ignoreCase = true) || payload.startsWith("https://", ignoreCase = true)) {
        return payload
    }
    val decoded = runCatching {
        URLDecoder.decode(payload.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(payload).trim()
    return decoded.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }
}
