package com.xrayclient.app.core

import org.junit.Assert.assertEquals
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
        assertTrue(parsed[0].recommended)
    }

    @Test
    fun blankOrBrokenJsonGivesEmptyList() {
        assertTrue(OfflineAgent.parseCustomModels("").isEmpty())
        assertTrue(OfflineAgent.parseCustomModels("not json").isEmpty())
    }
}
