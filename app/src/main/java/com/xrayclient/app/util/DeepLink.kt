package com.xrayclient.app.util

import java.net.URLDecoder

private const val XBAR_IMPORT_PREFIX = "xbar://import"
private const val URL_QUERY_PREFIX = "url="

/**
 * Разбирает `xbar://import?url={SUBSCRIPTION_LINK}` и `xbar://import/{SUBSCRIPTION_LINK}`
 * в URL подписки http(s). Ссылка может быть вставлена как есть или percent-encoded;
 * уже готовый URL не декодируем повторно.
 */
internal fun parseXbarImportLink(link: String): String? {
    val trimmed = link.trim()
    if (!trimmed.startsWith(XBAR_IMPORT_PREFIX, ignoreCase = true)) return null
    val rest = trimmed.substring(XBAR_IMPORT_PREFIX.length)
    val payload = when {
        rest.startsWith("/?") || rest.startsWith("?") -> {
            val query = if (rest.startsWith("?")) rest.substring(1) else rest.substring(2)
            if (!query.startsWith(URL_QUERY_PREFIX, ignoreCase = true)) return null
            query.substring(URL_QUERY_PREFIX.length).trim()
        }
        rest.startsWith("/") -> rest.trimStart('/').trim()
        else -> return null
    }
    if (payload.isEmpty()) return null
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
