package com.xrayclient.app.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RustConfigAdapterTest {
    private fun config(outbound: String): String =
        "{\"inbounds\":[],\"outbounds\":[$outbound]}"

    private fun outbound(protocol: String = "vless", network: String = "tcp", flow: String = "", mux: String = "{\"enabled\":true,\"concurrency\":8,\"xudpConcurrency\":8,\"xudpProxyUDP443\":\"skip\"}"): String =
        "{\"protocol\":\"$protocol\",\"settings\":{\"vnext\":[{\"users\":[{\"id\":\"11111111-2222-4333-8444-555555555555\",\"flow\":\"$flow\"}]}]},\"streamSettings\":{\"network\":\"$network\"},\"mux\":$mux}"

    private fun muxOf(json: String): JsonObject =
        Json.parseToJsonElement(json).jsonObject["outbounds"]!!.jsonArray[0].jsonObject["mux"]!!.jsonObject

    @Test
    fun visionDisablesOnlyTcpMuxAndKeepsUdpPool() {
        val result = adaptRustConfig(config(outbound(flow = "xtls-rprx-vision")))
        val mux = muxOf(result)
        assertEquals(-1, mux["concurrency"]!!.jsonPrimitive.int)
        assertEquals(8, mux["xudpConcurrency"]!!.jsonPrimitive.int)
        assertEquals("true", mux["enabled"]!!.jsonPrimitive.content)
        assertEquals("skip", mux["xudpProxyUDP443"]!!.jsonPrimitive.content)
    }

    @Test
    fun xhttpAndSplitHttpAlsoRequireNegativeTcpConcurrency() {
        for (network in listOf("xhttp", "splithttp")) {
            val result = adaptRustConfig(config(outbound(network = network)))
            assertEquals(network, -1, muxOf(result)["concurrency"]!!.jsonPrimitive.int)
        }
    }

    @Test
    fun ordinaryTcpMuxIsNotChanged() {
        val original = config(outbound())
        assertSame(original, adaptRustConfig(original))
    }

    @Test
    fun alreadyDisabledTcpMuxOrDisabledMuxIsNotChanged() {
        val negative = config(outbound(flow = "xtls-rprx-vision", mux = "{\"enabled\":true,\"concurrency\":-1}"))
        assertSame(negative, adaptRustConfig(negative))
        val disabled = config(outbound(flow = "xtls-rprx-vision", mux = "{\"enabled\":false,\"concurrency\":8}"))
        assertSame(disabled, adaptRustConfig(disabled))
    }

    @Test
    fun missingConcurrencyOnEnabledMuxIsNormalizedForVision() {
        val result = adaptRustConfig(config(outbound(flow = "xtls-rprx-vision", mux = "{\"enabled\":true}")))
        assertEquals(-1, muxOf(result)["concurrency"]!!.jsonPrimitive.int)
    }

    @Test
    fun malformedJsonIsReturnedUnchangedForNativeErrorReport() {
        val malformed = "{not json"
        assertSame(malformed, adaptRustConfig(malformed))
    }

    @Test
    fun leastLoadZeroBaselineBecomesPositiveWithoutChangingOtherSettings() {
        val raw = "{\"routing\":{\"balancers\":[{\"tag\":\"lb\",\"selector\":[\"proxy\"],\"strategy\":{\"type\":\"leastLoad\",\"settings\":{\"maxRTT\":\"3s\",\"expected\":1,\"baselines\":[\"0ms\",\"1000ms\"],\"tolerance\":0.9}}}]}}"
        val result = Json.parseToJsonElement(adaptRustConfig(raw)).jsonObject
        val settings = result["routing"]!!.jsonObject["balancers"]!!.jsonArray[0].jsonObject["strategy"]!!.jsonObject["settings"]!!.jsonObject
        assertEquals(listOf("1ns", "1000ms"), settings["baselines"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("3s", settings["maxRTT"]!!.jsonPrimitive.content)
        assertEquals(1, settings["expected"]!!.jsonPrimitive.int)
        assertEquals(0.9, settings["tolerance"]!!.jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test
    fun unsupportedDnsDetourAndBlockedDomainsAreRemovedButDnsPolicyIsKept() {
        val raw = "{\"dns\":{\"tag\":\"dns-inbound\",\"queryStrategy\":\"UseIPv4\",\"blockedDomains\":[\"domain:ads.example\"],\"servers\":[{\"detour\":\"direct\",\"address\":\"193.58.251.251\",\"domains\":[\"domain:ru.example\"],\"skipFallback\":true},{\"detour\":\"proxy\",\"address\":\"8.8.8.8\"}]}}"
        val dns = Json.parseToJsonElement(adaptRustConfig(raw)).jsonObject["dns"]!!.jsonObject
        assertEquals(setOf("tag", "queryStrategy", "servers"), dns.keys)
        assertEquals("UseIPv4", dns["queryStrategy"]!!.jsonPrimitive.content)
        val servers = dns["servers"]!!.jsonArray.map { it.jsonObject }
        assertEquals(setOf("address", "domains", "skipFallback"), servers[0].keys)
        assertEquals("193.58.251.251", servers[0]["address"]!!.jsonPrimitive.content)
        assertEquals(setOf("address"), servers[1].keys)
        assertEquals("8.8.8.8", servers[1]["address"]!!.jsonPrimitive.content)
    }

    @Test
    fun configWithoutUnsupportedFieldsIsNotRewritten() {
        val raw = "{\"dns\":{\"servers\":[\"8.8.8.8\"]},\"routing\":{\"rules\":[]}}"
        assertSame(raw, adaptRustConfig(raw))
    }

    @Test
    fun vlessOverHysteriaTransportRequiresGoCore() {
        val raw = config("{\"tag\":\"proxy\",\"protocol\":\"vless\",\"settings\":{\"vnext\":[{\"address\":\"example.test\",\"port\":31245,\"users\":[{\"id\":\"11111111-2222-4333-8444-555555555555\",\"encryption\":\"none\"}]}]},\"streamSettings\":{\"network\":\"hysteria\",\"hysteriaSettings\":{\"version\":2,\"auth\":\"token\"},\"security\":\"tls\"},\"mux\":{\"enabled\":true,\"concurrency\":8}}")
        assertEquals(true, requiresGoXrayCore(raw))
        assertSame(raw, adaptRustConfig(raw))
    }

    @Test
    fun nativeHysteriaAndOrdinaryVlessAreNotConverted() {
        val hysteria = config("{\"protocol\":\"hysteria\",\"settings\":{\"version\":2,\"address\":\"example.test\",\"port\":31245},\"streamSettings\":{\"network\":\"hysteria\"}}")
        assertEquals(false, requiresGoXrayCore(hysteria))
        assertSame(hysteria, adaptRustConfig(hysteria))
        val vless = config(outbound())
        assertEquals(false, requiresGoXrayCore(vless))
        assertSame(vless, adaptRustConfig(vless))
    }

    @Test
    fun legacyTopLevelOutboundSockoptMovesIntoStreamSettings() {
        val raw = config("{\"tag\":\"direct\",\"sockopt\":{\"domainStrategy\":\"UseIP\"},\"protocol\":\"freedom\",\"settings\":{}}")
        val direct = Json.parseToJsonElement(adaptRustConfig(raw)).jsonObject["outbounds"]!!.jsonArray[0].jsonObject
        assertEquals(setOf("tag", "protocol", "settings", "streamSettings"), direct.keys)
        val sockopt = direct["streamSettings"]!!.jsonObject["sockopt"]!!.jsonObject
        assertEquals("UseIP", sockopt["domainStrategy"]!!.jsonPrimitive.content)
    }

    @Test
    fun rustErrorSummaryKeepsOnlyDistinctActionableReasons() {
        val raw = listOf(
            "`stats` is ignored: xray-rust keeps no Xray traffic counters",
            "`tcpNoDelay` is ignored, as Xray-core v26.10.31 ignores it",
            "`tcpNoDelay` is ignored, as Xray-core v26.10.31 ignores it",
            "freedom domainStrategy is deprecated",
            "its value was migrated to `streamSettings.sockopt.domainStrategy`",
            "`domainMatcher` is ignored, as Xray-core v26.10.31 ignores it",
            "unsupported field `detour`",
            "unsupported field `detour`"
        ).joinToString("; ")
        assertEquals("unsupported field `detour`", summarizeRustError(raw))
        assertEquals("plain failure", summarizeRustError("plain failure"))
    }
}
