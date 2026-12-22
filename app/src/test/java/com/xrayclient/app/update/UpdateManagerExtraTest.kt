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

    // ---------- проверка скачанного APK и разрешение установки ----------

    private val newArchive = UpdateManager.ArchiveIdentity(26, "1.0.25")
    private val oldArchive = UpdateManager.ArchiveIdentity(25, "1.0.24")
    private val readyNew = UpdateManager.State(
        phase = UpdateManager.Phase.READY,
        version = "1.0.25",
        readyPath = "/cache/updates/x-bar-latest.apk",
        archiveVersionCode = 26,
    )

    @Test
    fun `downloaded archive must match announced release and be newer than installed`() {
        assertTrue(UpdateManager.isDownloadedArchiveValid(newArchive, "1.0.25", installedCode = 25))
        assertTrue(UpdateManager.isDownloadedArchiveValid(newArchive, "v1.0.25", installedCode = 25))
        assertFalse(UpdateManager.isDownloadedArchiveValid(oldArchive, "1.0.25", installedCode = 24))
        assertFalse(UpdateManager.isDownloadedArchiveValid(newArchive, "1.0.26", installedCode = 25))
        assertFalse(UpdateManager.isDownloadedArchiveValid(newArchive, "1.0.25", installedCode = 26))
    }

    @Test
    fun `unreadable archive with version code zero is rejected`() {
        assertFalse(UpdateManager.isDownloadedArchiveValid(null, "1.0.25", installedCode = 25))
        assertFalse(
            UpdateManager.isDownloadedArchiveValid(
                UpdateManager.ArchiveIdentity(0, "1.0.25"), "1.0.25", installedCode = 25,
            ),
        )
    }

    @Test
    fun `stale cached 1_0_24 is not offered to installer when 1_0_25 is expected`() {
        // Установлено 1.0.23 (код 24), в кэше 1.0.24 (код 25), доступно 1.0.25 (код 26).
        assertFalse(UpdateManager.canInstallArchive(readyNew, oldArchive, installedCode = 24))
        assertTrue(UpdateManager.canInstallArchive(readyNew, newArchive, installedCode = 25))
    }

    @Test
    fun `installer stays closed while checking or downloading and without verified archive`() {
        assertFalse(UpdateManager.canInstallArchive(UpdateManager.State(UpdateManager.Phase.CHECKING), newArchive, 25))
        assertFalse(
            UpdateManager.canInstallArchive(
                UpdateManager.State(UpdateManager.Phase.DOWNLOADING, version = "1.0.25"), newArchive, 25,
            ),
        )
        assertFalse(UpdateManager.canInstallArchive(UpdateManager.State(UpdateManager.Phase.IDLE), newArchive, 25))
        assertFalse(UpdateManager.canInstallArchive(readyNew, null, 25))
        assertFalse(
            UpdateManager.canInstallArchive(readyNew, UpdateManager.ArchiveIdentity(0, "1.0.25"), 25),
        )
        assertFalse(
            UpdateManager.canInstallArchive(readyNew, UpdateManager.ArchiveIdentity(26, "1.0.24"), 25),
        )
    }

    @Test
    fun `downloaded asset must match GitHub size and sha256 when provided`() {
        val sha = "508f55a207c964ab19b52aab3890fa732aa9559fa5d0979a53f4271ccdffc869"
        assertTrue(UpdateManager.matchesDownloadedAsset(103166883L, sha, 103166883L, sha.uppercase()))
        assertFalse(UpdateManager.matchesDownloadedAsset(103166883L, sha, 103166882L, sha))
        assertFalse(UpdateManager.matchesDownloadedAsset(103166883L, sha, 103166883L, "0".repeat(64)))
        assertTrue(UpdateManager.matchesDownloadedAsset(null, null, 123L, "0".repeat(64)))
        assertFalse(UpdateManager.matchesDownloadedAsset(123L, null, 124L, "0".repeat(64)))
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
    fun `parseRelease extracts apk sha256 and size when provided by GitHub`() {
        val sha = "508f55a207c964ab19b52aab3890fa732aa9559fa5d0979a53f4271ccdffc869"
        val release = UpdateManager.parseRelease(
            """{"tag_name":"v1.0.25","assets":[{"name":"X-BAR.apk","size":103166883,"digest":"sha256:${sha.uppercase()}","browser_download_url":"https://example.com/app.apk"}]}""",
        )
        assertNotNull(release)
        assertEquals(103166883L, release!!.assetSize)
        assertEquals(sha, release.sha256)
    }

    @Test
    fun `parseRelease rejects malformed digest or size instead of skipping verification`() {
        val base = """{"tag_name":"v1.0.25","assets":[{"name":"X-BAR.apk",%s,"browser_download_url":"https://example.com/app.apk"}]}"""
        assertNull(UpdateManager.parseRelease(base.format("\"digest\":\"sha256:not-a-digest\"")))
        assertNull(UpdateManager.parseRelease(base.format("\"digest\":\"md5:abc\"")))
        assertNull(UpdateManager.parseRelease(base.format("\"size\":0")))
        assertNull(UpdateManager.parseRelease(base.format("\"size\":-1")))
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
