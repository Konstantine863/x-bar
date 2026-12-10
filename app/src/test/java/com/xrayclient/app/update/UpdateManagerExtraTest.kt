package com.xrayclient.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Дополнительное покрытие UpdateManager без сети и Android:
 * версии, сравнение, разбор релиза GitHub и фильтр очистки кэша.
 * Сеть (httpGet/download/install/notify) остаётся за пределами JVM-тестов.
 */
class UpdateManagerExtraTest {

    // ---------- versionCodeOf / isNewer ----------

    @Test
    fun `versionCodeOf keeps patch for current release`() {
        assertEquals(10_005, UpdateManager.versionCodeOf("v1.0.5"))
        assertEquals(10_005, UpdateManager.versionCodeOf("1.0.5"))
        assertEquals(10_005, UpdateManager.versionCodeOf(" v1.0.5 "))
        assertEquals(100_203, UpdateManager.versionCodeOf("v10.2.3"))
    }

    @Test
    fun `versionCodeOf returns zero for non-numeric garbage`() {
        assertEquals(0, UpdateManager.versionCodeOf("latest"))
        assertEquals(0, UpdateManager.versionCodeOf("v-draft"))
        assertEquals(0, UpdateManager.versionCodeOf("v.."))
    }

    @Test
    fun `isNewer compares version names`() {
        assertFalse(UpdateManager.isNewer("v1.0.5", "v1.0.5"))
        assertFalse(UpdateManager.isNewer("v1.0.4", "v1.0.5"))
        assertFalse(UpdateManager.isNewer("latest", "v1.0.5"))
        assertTrue(UpdateManager.isNewer("v1.0.6", "v1.0.5"))
        assertTrue(UpdateManager.isNewer("v1.1.0", "v1.0.5"))
        assertTrue(UpdateManager.isNewer("v2.0.0", "v1.0.5"))
        assertTrue(UpdateManager.isNewer("v0.0.1", "v0.0.0"))
    }

    // ---------- устаревший скачанный APK ----------

    @Test
    fun `isStaleArchive rejects older or equal cached apk`() {
        assertTrue(UpdateManager.isStaleArchive(9, 10))
        assertTrue(UpdateManager.isStaleArchive(10, 10))
        assertFalse(UpdateManager.isStaleArchive(11, 10))
        // Нечитаемый файл (код 0) не считаем устаревшим: пусть решит установщик.
        assertFalse(UpdateManager.isStaleArchive(0, 10))
    }

    // ---------- parseRelease ----------

    private val releaseJson = """
        {
          "tag_name": "v1.0.6",
          "name": "X-BAR 1.0.6",
          "assets": [
            {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
            {"name": "x-bar-1.0.6.apk", "browser_download_url": "https://example.com/app.apk"},
            {"name": "other.apk", "browser_download_url": "https://example.com/other.apk"}
          ]
        }
    """.trimIndent()

    @Test
    fun `parseRelease extracts tag and first apk asset url`() {
        val release = UpdateManager.parseRelease(releaseJson)
        assertNotNull(release)
        assertEquals("1.0.6", release!!.tag)
        assertEquals(10_006, release.versionCode)
        assertEquals("https://example.com/app.apk", release.apkUrl)
    }

    @Test
    fun `parseRelease accepts tag without v prefix and uppercase APK name`() {
        val json = """
            {"tag_name":"2.3.4","assets":[{"name":"APP.APK","browser_download_url":"https://example.com/a.apk"}]}
        """.trimIndent()
        val release = UpdateManager.parseRelease(json)

        assertNotNull(release)
        assertEquals("2.3.4", release!!.tag)
        assertEquals(20_304, release.versionCode)
        assertEquals("https://example.com/a.apk", release.apkUrl)
    }

    @Test
    fun `parseRelease skips non-apk assets`() {
        val json = """
            {"tag_name":"v3.0.0","assets":[
              {"name":"release.zip","browser_download_url":"https://example.com/zip"},
              {"name":"app.apk","browser_download_url":"https://example.com/apk"}
            ]}
        """.trimIndent()

        assertEquals("https://example.com/apk", UpdateManager.parseRelease(json)!!.apkUrl)
    }

    @Test
    fun `parseRelease returns null for missing or invalid parts`() {
        assertNull(UpdateManager.parseRelease("not json"))
        assertNull(UpdateManager.parseRelease("[]"))
        assertNull(UpdateManager.parseRelease("""{"assets":[]}"""))
        assertNull(UpdateManager.parseRelease("""{"tag_name":"","assets":[]}"""))
        assertNull(UpdateManager.parseRelease("""{"tag_name":"v","assets":[]}"""))
        assertNull(UpdateManager.parseRelease("""{"tag_name":"v1.0.6"}"""))
        assertNull(UpdateManager.parseRelease("""{"tag_name":"v1.0.6","assets":[]}"""))
        assertNull(
            UpdateManager.parseRelease(
                """{"tag_name":"v1.0.6","assets":[{"name":"a.apk","browser_download_url":"  "}]}""",
            ),
        )
    }

    // ---------- cleanup filter ----------

    @Test
    fun `shouldDelete removes old apk and part files`() {
        assertTrue(UpdateManager.shouldDelete("x-bar-latest.apk", null))
        assertTrue(UpdateManager.shouldDelete("x-bar-latest.apk.part", null))
        assertTrue(UpdateManager.shouldDelete("OLD.APK", null))
    }

    @Test
    fun `shouldDelete keeps the current apk and unrelated files`() {
        assertFalse(UpdateManager.shouldDelete("x-bar-latest.apk", "x-bar-latest.apk"))
        assertFalse(UpdateManager.shouldDelete("x-bar-latest.apk.part", "x-bar-latest.apk.part"))
        assertFalse(UpdateManager.shouldDelete("notes.txt", null))
        assertFalse(UpdateManager.shouldDelete("backup.zip", "x-bar-latest.apk"))
    }
}