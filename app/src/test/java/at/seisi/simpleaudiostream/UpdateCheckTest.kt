package at.seisi.simpleaudiostream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test
    fun parsesVersionsWithAndWithoutVPrefix() {
        assertEquals(listOf(1, 11), UpdateCheck.parseVersion("v1.11"))
        assertEquals(listOf(1, 12), UpdateCheck.parseVersion("1.12"))
        assertEquals(listOf(2), UpdateCheck.parseVersion("v2"))
        assertNull(UpdateCheck.parseVersion("latest"))
    }

    @Test
    fun comparesNumericallyNotLexicographically() {
        fun cmp(a: String, b: String) =
            UpdateCheck.compareVersions(UpdateCheck.parseVersion(a)!!, UpdateCheck.parseVersion(b)!!)
        assertTrue(cmp("1.9", "1.11") < 0)
        assertTrue(cmp("1.11", "1.9") > 0)
        assertEquals(0, cmp("1.11", "1.11"))
        assertEquals(0, cmp("1.11", "1.11.0"))
        assertTrue(cmp("2.0", "1.99") > 0)
        assertTrue(cmp("1.12", "1.11") > 0)
    }

    private val releaseJson = """
        {
          "url": "https://api.github.com/repos/Picstory/SonosCast/releases/1",
          "html_url": "https://github.com/Picstory/SonosCast/releases/tag/v1.12",
          "tag_name": "v1.12",
          "name": "SonosCast 1.12",
          "assets": [
            {
              "name": "sonoscast-1.12.apk",
              "browser_download_url": "https://github.com/Picstory/SonosCast/releases/download/v1.12/sonoscast-1.12.apk"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun newerReleaseLinksToApkAsset() {
        val result = UpdateCheck.evaluate(releaseJson, "1.11")
        val release = (result as UpdateCheck.Result.UpdateAvailable).release
        assertEquals("1.12", release.version)
        assertEquals(
            "https://github.com/Picstory/SonosCast/releases/download/v1.12/sonoscast-1.12.apk",
            release.downloadUrl,
        )
    }

    @Test
    fun sameOrOlderReleaseIsUpToDate() {
        assertEquals(UpdateCheck.Result.UpToDate, UpdateCheck.evaluate(releaseJson, "1.12"))
        assertEquals(UpdateCheck.Result.UpToDate, UpdateCheck.evaluate(releaseJson, "1.13"))
    }

    @Test
    fun fallsBackToReleasePageWithoutApkAsset() {
        val json = """{"html_url": "https://github.com/Picstory/SonosCast/releases/tag/v1.12", "tag_name": "v1.12", "assets": []}"""
        val release = (UpdateCheck.evaluate(json, "1.11") as UpdateCheck.Result.UpdateAvailable).release
        assertEquals("https://github.com/Picstory/SonosCast/releases/tag/v1.12", release.downloadUrl)
    }

    @Test
    fun malformedJsonFails() {
        assertEquals(UpdateCheck.Result.Failed, UpdateCheck.evaluate("not json", "1.11"))
        assertEquals(UpdateCheck.Result.Failed, UpdateCheck.evaluate("""{"tag_name": "nightly"}""", "1.11"))
    }
}
