package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAgentCustomTest {
    @Test
    fun parsesValidCustomModelAndSkipsInvalidEntries() {
        val raw = "[" +
            "{\"id\":\"custom-1\",\"name\":\"My Model\",\"url\":\"https://example.com/a.gguf\",\"apiKey\":\"secret\"}," +
            "{\"id\":\"bad id\",\"name\":\"x\",\"url\":\"https://example.com/x\"}," +
            "{\"id\":\"c2\",\"name\":\"\",\"url\":\"https://example.com/x\"}," +
            "{\"id\":\"c3\",\"name\":\"bad url\",\"url\":\"ftp://example.com/x\"}" +
            "]"
        val parsed = OfflineAgent.parseCustomModels(raw)
        assertEquals(1, parsed.size)
        assertEquals("custom-1", parsed[0].id)
        assertEquals("My Model", parsed[0].name)
        assertEquals("secret", parsed[0].apiKey)
        assertTrue(parsed[0].custom)
        assertFalse(parsed[0].recommended)
        assertEquals("", parsed[0].remoteModel)
    }

    @Test
    fun blankOrBrokenJsonGivesEmptyList() {
        assertTrue(OfflineAgent.parseCustomModels("").isEmpty())
        assertTrue(OfflineAgent.parseCustomModels("not json").isEmpty())
    }

    @Test
    fun remoteModelIdIsTrimmedAndInvalidIdIsRejected() {
        val raw = "[" +
            "{\"id\":\"custom-api\",\"name\":\"Qwen4 local\",\"url\":\"http://192.168.1.10:8081/v1\",\"remoteModel\":\"  qwen4  \"}," +
            "{\"id\":\"custom-bad\",\"name\":\"Bad\",\"url\":\"https://example.com/v1\",\"remoteModel\":\"qwen4\\nmodel\"}" +
            "]"
        val parsed = OfflineAgent.parseCustomModels(raw)
        assertEquals(listOf("custom-api"), parsed.map { it.id })
        assertEquals("qwen4", parsed[0].remoteModel)
        assertTrue(parsed[0].custom)
    }
}
