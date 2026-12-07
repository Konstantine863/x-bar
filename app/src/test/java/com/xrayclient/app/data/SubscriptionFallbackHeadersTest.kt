package com.xrayclient.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Разбор заголовков подписки `fallback-url` / `fallback-url_2.._9` (чистая функция). */
class SubscriptionFallbackHeadersTest {

    private val manager = SubscriptionManager()

    @Test
    fun `collects fallback urls in order and supports key variants`() {
        val headers = mapOf(
            "fallback-url" to " https://a ",
            "fallback-url_2" to "https://b",
            "fallback-url-3" to "https://c",
            "fallback-url4" to "https://d",
        )

        assertEquals(
            listOf("https://a", "https://b", "https://c", "https://d"),
            manager.collectFallbackUrls { headers[it] },
        )
    }

    @Test
    fun `deduplicates repeated urls keeping first occurrence`() {
        val headers = mapOf(
            "fallback-url" to "https://a",
            "fallback-url_2" to "https://b",
            "fallback-url_3" to "https://a",
        )

        assertEquals(
            listOf("https://a", "https://b"),
            manager.collectFallbackUrls { headers[it] },
        )
    }

    @Test
    fun `ignores blank values and absent headers`() {
        val headers = mapOf(
            "fallback-url" to "   ",
            "fallback-url_2" to "https://b",
            "fallback-url_3" to "",
        )

        assertEquals(
            listOf("https://b"),
            manager.collectFallbackUrls { headers[it] },
        )
        assertEquals(emptyList<String>(), manager.collectFallbackUrls { null })
    }
}
