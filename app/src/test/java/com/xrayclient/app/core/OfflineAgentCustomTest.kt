package com.xrayclient.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertEquals(null, parsed[0].contextTokens)
        assertEquals(null, parsed[0].maxTokens)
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

    @Test
    fun parsesPositiveApiLimitsAndIgnoresMalformedStoredValues() {
        val raw = "[" +
            "{\"id\":\"custom-api\",\"name\":\"API\",\"url\":\"http://192.168.1.10:8081/v1\",\"remoteModel\":\"qwen4\",\"contextTokens\":65536,\"maxTokens\":1024}," +
            "{\"id\":\"custom-old\",\"name\":\"Old\",\"url\":\"http://192.168.1.10:8081/v1\",\"remoteModel\":\"qwen4\",\"contextTokens\":0,\"maxTokens\":\"512\"}," +
            "{\"id\":\"custom-bad\",\"name\":\"Bad\",\"url\":\"http://192.168.1.10:8081/v1\",\"remoteModel\":\"qwen4\",\"contextTokens\":-1,\"maxTokens\":-5}" +
            "]"
        val parsed = OfflineAgent.parseCustomModels(raw)
        assertEquals(65536, parsed[0].contextTokens)
        assertEquals(1024, parsed[0].maxTokens)
        assertTrue(parsed.drop(1).all { it.contextTokens == null && it.maxTokens == null })
    }

    @Test
    fun remoteLimitsRejectNonPositiveAndOutputNotSmallerThanContext() {
        assertEquals(null, OfflineAgent.remoteLimitsError(null, null))
        assertEquals(null, OfflineAgent.remoteLimitsError(8192, 4095))
        assertEquals(null, OfflineAgent.remoteLimitsError(null, 1024))
        assertTrue(OfflineAgent.remoteLimitsError(null, 4096)!!.contains("меньше контекста"))
        assertTrue(OfflineAgent.remoteLimitsError(2048, 2048)!!.contains("меньше контекста"))
        assertTrue(OfflineAgent.remoteLimitsError(0, 512)!!.contains("Контекст"))
        assertTrue(OfflineAgent.remoteLimitsError(8192, -1)!!.contains("Лимит ответа"))
    }

    @Test
    fun manualModelEditChangesConnectionAndLimitsButKeepsIdentity() {
        val original = AiModel(
            id = "custom-api", name = "Old", params = "", sizeMb = 0, ramGb = 0,
            note = "Добавлена вручную", url = "http://192.168.1.10:8081/v1",
            recommended = false, chip = "—", freeMb = 0, custom = true
        )
        val changed = OfflineAgent.editedCustomModel(
            existing = original, name = " qwen4 local ", url = " https://api.example.com/v1 ",
            apiKey = " new-key ", remoteModel = " qwen4 ", contextTokens = 1_048_576, maxTokens = 131_072
        ).getOrThrow()
        assertEquals(original.id, changed.id)
        assertTrue(changed.custom)
        assertEquals("qwen4 local", changed.name)
        assertEquals("https://api.example.com/v1", changed.url)
        assertEquals("new-key", changed.apiKey)
        assertEquals("qwen4", changed.remoteModel)
        assertEquals(1_048_576, changed.contextTokens)
        assertEquals(131_072, changed.maxTokens)

        val gguf = OfflineAgent.editedCustomModel(
            existing = changed, name = "Local file", url = "https://example.com/model.gguf",
            apiKey = "", remoteModel = " ", contextTokens = null, maxTokens = null
        ).getOrThrow()
        assertEquals("", gguf.remoteModel)
        assertNull(gguf.contextTokens)
        assertNull(gguf.maxTokens)
    }

    @Test
    fun invalidManualModelEditIsRejectedWithoutChangingExistingModel() {
        val original = AiModel(
            id = "custom-api", name = "Qwen4", params = "", sizeMb = 0, ramGb = 0,
            note = "Добавлена вручную", url = "http://192.168.1.10:8081/v1",
            chip = "—", freeMb = 0, custom = true, remoteModel = "qwen4",
            contextTokens = 1_048_576, maxTokens = 131_072
        )
        assertTrue(OfflineAgent.editedCustomModel(original, " ", original.url, "", "qwen4", null, null).isFailure)
        assertTrue(OfflineAgent.editedCustomModel(original, "Qwen4", "ftp://example.com/v1", "", "qwen4", null, null).isFailure)
        assertTrue(OfflineAgent.editedCustomModel(original, "Qwen4", original.url, "", "bad\nid", null, null).isFailure)
        assertTrue(OfflineAgent.editedCustomModel(original, "Qwen4", original.url, "", "qwen4", 4096, 4096).isFailure)
        assertTrue(OfflineAgent.editedCustomModel(original, "Qwen4", original.url, "", "", 4096, null).isFailure)
        assertEquals("Qwen4", original.name)
        assertEquals(131_072, original.maxTokens)
    }

    @Test
    fun publishedDefaultsFillOnlyMissingLimitsAndKeepLargeContextAndManualOutput() {
        val manual = AiModel(
            id = "custom-api", name = "Qwen4", params = "", sizeMb = 0, ramGb = 0,
            note = "Добавлена вручную", url = "http://192.168.1.10:8081/v1",
            chip = "—", freeMb = 0, custom = true, remoteModel = "qwen4", maxTokens = 131_072
        )
        val loaded = OfflineAgent.withPublishedLimits(manual, RemoteModelDefaults(1_048_576, 4096))
        assertEquals(1_048_576, loaded.contextTokens)
        assertEquals(131_072, loaded.maxTokens)
        val manualBoth = manual.copy(contextTokens = 8192, maxTokens = 2048)
        assertEquals(manualBoth, OfflineAgent.withPublishedLimits(manualBoth, RemoteModelDefaults(1_048_576, 131_072)))
        val incompatibleContext = OfflineAgent.withPublishedLimits(manual, RemoteModelDefaults(65536, null))
        assertNull(incompatibleContext.contextTokens)
        assertEquals(131_072, incompatibleContext.maxTokens)
        val unpublished = manual.copy(maxTokens = null)
        assertEquals(unpublished, OfflineAgent.withPublishedLimits(unpublished, RemoteModelDefaults(null, null)))
    }
}
