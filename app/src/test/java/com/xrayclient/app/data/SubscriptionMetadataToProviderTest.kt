package com.xrayclient.app.data

import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Provider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Чистое преобразование метаданных подписки в Provider (без Context). */
class SubscriptionMetadataToProviderTest {

    @Test
    fun `empty metadata produces empty provider with defaults`() {
        val provider = SubscriptionMetadata().toProvider("https://sub.example/sub")

        assertEquals("https://sub.example/sub", provider.url)
        assertTrue(provider.id.isNotBlank())
        assertEquals("", provider.title)
        assertEquals("", provider.description)
        assertEquals("", provider.supportUrl)
        assertEquals("", provider.webPageUrl)
        assertEquals(0, provider.updateIntervalMinutes)
        assertEquals(0L, provider.expireAt)
        assertEquals(0L, provider.upload)
        assertFalse(provider.pinned)
        assertTrue(provider.features.isEmpty())
        assertTrue(provider.disabledFeatures.isEmpty())
        assertTrue(provider.params.isEmpty())
        assertTrue(provider.disabledParams.isEmpty())
    }

    @Test
    fun `metadata fields and conversions are copied`() {
        val metadata = SubscriptionMetadata(
            title = "T",
            description = "D",
            supportUrl = "S",
            webPageUrl = "W",
            updateInterval = 5,
            upload = 10L,
            download = 20L,
            total = 100L,
            expire = 1_700_000_000L,
            rawConfigs = mapOf("g" to "{}"),
            backupUrls = listOf("https://backup"),
        )

        val provider = metadata.toProvider("https://sub")

        assertEquals("T", provider.title)
        assertEquals("D", provider.description)
        assertEquals("S", provider.supportUrl)
        assertEquals("W", provider.webPageUrl)
        assertEquals(300, provider.updateIntervalMinutes)
        assertEquals(10L, provider.upload)
        assertEquals(20L, provider.download)
        assertEquals(100L, provider.total)
        assertEquals(1_700_000_000_000L, provider.expireAt)
        assertEquals(mapOf("g" to "{}"), provider.rawConfigs)
        assertEquals(listOf("https://backup"), provider.backupUrls)
    }

    @Test
    fun `blank metadata keeps previous values and id`() {
        val previous = Provider(
            id = "provider-1",
            title = "Old title",
            description = "Old desc",
            supportUrl = "Old support",
            webPageUrl = "Old page",
            pinned = true,
            disabledFeatures = listOf("node_list"),
            disabledParams = listOf("some_param"),
        )
        val metadata = SubscriptionMetadata(title = "   ", description = "", supportUrl = " ", webPageUrl = "")

        val provider = metadata.toProvider("https://sub", previous)

        assertEquals("provider-1", provider.id)
        assertEquals("Old title", provider.title)
        assertEquals("Old desc", provider.description)
        assertEquals("Old support", provider.supportUrl)
        assertEquals("Old page", provider.webPageUrl)
        assertTrue(provider.pinned)
        assertEquals(listOf("node_list"), provider.disabledFeatures)
        assertEquals(listOf("some_param"), provider.disabledParams)
    }

    @Test
    fun `pin param wins over previous pinned flag`() {
        fun pinned(value: String, previousPinned: Boolean = true): Boolean =
            SubscriptionMetadata(params = mapOf(Managed.SUBSCRIPTION_PIN to value))
                .toProvider("u", Provider(pinned = previousPinned))
                .pinned

        assertTrue(pinned("1"))
        assertTrue(pinned("true"))
        assertTrue(pinned("TRUE"))
        assertFalse(pinned("0"))
        assertFalse(pinned("yes"))
        // Другие параметры не влияют на pinned — остаётся предыдущее значение.
        assertTrue(
            SubscriptionMetadata(params = mapOf("other" to "1"))
                .toProvider("u", Provider(pinned = true))
                .pinned
        )
    }

    @Test
    fun `missing update interval keeps previous one`() {
        val previous = Provider(updateIntervalMinutes = 300)

        // Обновление подписки без Profile-Update-Interval не должно обнулять интервал.
        assertEquals(300, SubscriptionMetadata().toProvider("u", previous).updateIntervalMinutes)
    }

    @Test
    fun `explicit update interval overrides previous one`() {
        val previous = Provider(updateIntervalMinutes = 360)

        assertEquals(120, SubscriptionMetadata(updateInterval = 2).toProvider("u", previous).updateIntervalMinutes)
    }

    @Test
    fun `explicit zero interval disables auto update`() {
        val previous = Provider(updateIntervalMinutes = 300)

        assertEquals(0, SubscriptionMetadata(updateInterval = 0).toProvider("u", previous).updateIntervalMinutes)
    }

    @Test
    fun `transmitted features and params clear manual disabling`() {
        val previous = Provider(
            disabledFeatures = listOf("node_list", "banner"),
            disabledParams = listOf("alpha", "beta"),
        )
        val metadata = SubscriptionMetadata(
            transmittedFeatures = mapOf("node_list" to true),
            params = mapOf("alpha" to "1"),
        )

        val provider = metadata.toProvider("u", previous)

        assertEquals(listOf("banner"), provider.disabledFeatures)
        assertEquals(listOf("beta"), provider.disabledParams)
        assertEquals(mapOf("node_list" to true), provider.features)
        assertEquals(mapOf("alpha" to "1"), provider.params)
    }

    @Test
    fun `status remarks are copied to provider`() {
        val provider = SubscriptionMetadata(statusRemarks = listOf("Подписка закончилась"))
            .toProvider("https://sub")

        assertEquals(listOf("Подписка закончилась"), provider.statusRemarks)
    }
}
