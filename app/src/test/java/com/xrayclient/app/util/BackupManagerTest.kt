package com.xrayclient.app.util

import com.xrayclient.app.model.Provider
import com.xrayclient.app.model.Server
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Сериализуемая модель резервной копии. export()/import() требуют Context+DataStore
 * (instrumentation), поэтому здесь проверяем JSON-модель: round-trip, дефолт версии,
 * отказ на битом JSON и отсутствующих полях.
 */
class BackupManagerTest {

    private val json = Json { encodeDefaults = true }

    @Test
    fun `backup json round trip preserves providers servers and settings`() {
        val backup = BackupManager.Backup(
            exportedAt = 1_700_000_000_000L,
            providers = listOf(Provider(id = "p1", url = "https://sub", title = "My", pinned = true)),
            servers = listOf(Server(id = "s1", name = "node", address = "1.2.3.4", port = 443, uuid = "u")),
            settings = mapOf("theme" to "Фиолетовый", "notif_speed" to "true"),
        )

        val text = json.encodeToString(BackupManager.Backup.serializer(), backup)
        val decoded = json.decodeFromString(BackupManager.Backup.serializer(), text)

        assertEquals(backup, decoded)
        assertEquals(1, decoded.version)
    }

    @Test
    fun `version defaults to 1 when field is absent`() {
        val text = """{"exportedAt":1,"providers":[],"servers":[],"settings":{}}"""
        val decoded = json.decodeFromString(BackupManager.Backup.serializer(), text)
        assertEquals(1, decoded.version)
        assertEquals(emptyList<Provider>(), decoded.providers)
        assertEquals(emptyMap<String, String>(), decoded.settings)
    }

    @Test
    fun `malformed json is rejected`() {
        assertThrows(SerializationException::class.java) {
            json.decodeFromString(BackupManager.Backup.serializer(), "not json")
        }
    }

    @Test
    fun `json without required fields is rejected`() {
        assertThrows(SerializationException::class.java) {
            json.decodeFromString(BackupManager.Backup.serializer(), """{"version":1}""")
        }
    }
}
