package tv.lantern

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdaterTest {
    @Test
    fun comparesSemanticVersionStringsCorrectly() {
        assertTrue(isNewerVersion("v2.19", "2.18"))
        assertTrue(isNewerVersion("2.10", "2.9"))
        assertTrue(isNewerVersion("v3.0.0", "2.99"))
        assertFalse(isNewerVersion("v2.18", "2.18"))
        assertFalse(isNewerVersion("v2.17", "2.18"))
    }

    @Test
    fun parsesGitHubLatestReleaseAndRejectsInsecureOrOldReleases() {
        val json =
            JSONObject(
                """
                {
                  "tag_name": "v2.19",
                  "name": "Lantern TV v2.19",
                  "body": "Faster channel switching.",
                  "assets": [
                    {
                      "name": "notes.txt",
                      "browser_download_url": "https://github.com/Brendanbam/LanternTV/releases/download/v2.19/notes.txt"
                    },
                    {
                      "name": "LanternTV-US-v2.19.apk",
                      "browser_download_url": "https://github.com/Brendanbam/LanternTV/releases/download/v2.19/LanternTV-US-v2.19.apk"
                    }
                  ]
                }
                """
                    .trimIndent()
            )
        val parsed = parseLatestRelease(json, "2.18")
        assertNotNull(parsed)
        assertEquals("v2.19", parsed!!.tag)
        assertEquals("2.19", parsed.version)
        assertEquals("LanternTV-US-v2.19.apk", parsed.apkName)
        assertTrue(parsed.apkUrl.startsWith("https://"))

        // Same version returns null
        assertNull(parseLatestRelease(json, "2.19"))

        // Non-HTTPS APK URL is rejected
        val insecure =
            JSONObject(
                """
                {
                  "tag_name": "v2.20",
                  "assets": [
                    {
                      "name": "LanternTV-US-v2.20.apk",
                      "browser_download_url": "http://example.invalid/app.apk"
                    }
                  ]
                }
                """
                    .trimIndent()
            )
        assertNull(parseLatestRelease(insecure, "2.18"))
    }
}
