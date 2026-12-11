package com.xrayclient.app.core

import com.xrayclient.app.model.Managed
import com.xrayclient.app.model.Provider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** П.7: фрагментирование из подписки включает fragment-аутбаунд и подставляет её параметры. */
class XrayCoreFragmentTest {

    private fun provider(vararg params: Pair<String, String>) = Provider(params = params.toMap())

    private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.content

    @Test
    fun fragmentDisabledEverywhereMeansNull() {
        assertNull(XrayCore.resolveFragmentConfig(XraySettings(), null))
        val p = provider(Managed.FRAGMENTATION_ENABLE to "0", Managed.FRAGMENTATION_LENGTH to "10-20")
        assertNull(XrayCore.resolveFragmentConfig(XraySettings(fragment = false), p))
    }

    @Test
    fun localSettingUsesLocalValues() {
        val config = XrayCore.resolveFragmentConfig(
            XraySettings(
                fragment = true,
                fragmentPackets = "1-3",
                fragmentLength = "5-10",
                fragmentInterval = "5-10"
            ),
            null
        )
        assertEquals(FragmentConfig("1-3", "5-10", "5-10"), config)
    }

    @Test
    fun subscriptionEnablesFragmentAndOverridesValues() {
        val p = provider(
            Managed.FRAGMENTATION_ENABLE to "1",
            Managed.FRAGMENTATION_PACKETS to "tlshello",
            Managed.FRAGMENTATION_LENGTH to "120-250",
            Managed.FRAGMENTATION_INTERVAL to "10-20"
        )
        val config = XrayCore.resolveFragmentConfig(
            XraySettings(fragment = false, fragmentLength = "100-200"),
            p
        )
        assertEquals(FragmentConfig("tlshello", "120-250", "10-20"), config)
    }

    @Test
    fun invalidSubscriptionValueFallsBackToLocal() {
        val p = provider(
            Managed.FRAGMENTATION_ENABLE to "true",
            Managed.FRAGMENTATION_LENGTH to "не число",
            Managed.FRAGMENTATION_PACKETS to "wrong"
        )
        val config = XrayCore.resolveFragmentConfig(XraySettings(fragment = true), p)
        assertEquals(FragmentConfig("tlshello", "100-200", "10-20"), config)
    }

    @Test
    fun applyLocalSettingsAddsFragmentOutboundFromSubscription() {
        val json = """{"outbounds":[{"tag":"proxy","protocol":"vless","settings":{},"streamSettings":{}}]}"""
        val p = provider(
            Managed.FRAGMENTATION_ENABLE to "1",
            Managed.FRAGMENTATION_LENGTH to "120-250",
            Managed.FRAGMENTATION_INTERVAL to "15-30"
        )

        val result = XrayCore.applyLocalSettings(json, XraySettings(), p)
        val root = Json.parseToJsonElement(result) as JsonObject
        val outbounds = root["outbounds"] as JsonArray
        val proxy = outbounds.map { it.jsonObject }.first { it.text("tag") == "proxy" }
        val dialer = proxy["streamSettings"]!!.jsonObject["sockopt"]!!.jsonObject.text("dialerProxy")
        assertEquals("fragment", dialer)

        val fragment = outbounds.map { it.jsonObject }.first { it.text("tag") == "fragment" }
        val settings = fragment["settings"]!!.jsonObject["fragment"]!!.jsonObject
        assertEquals("tlshello", settings.text("packets"))
        assertEquals("120-250", settings.text("length"))
        assertEquals("15-30", settings.text("interval"))
    }
}
