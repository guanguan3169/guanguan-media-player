package com.github.tvbox.osc.mobile.ui.settings

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    @Test fun picksHighestSymplReleaseAndApkAsset() {
        val releases = JSONArray(
            """[
                {"tag_name":"personal-50","assets":[{"name":"Koreplay-personal-50.apk","browser_download_url":"https://example.com/p50.apk","size":1}]},
                {"tag_name":"sympl-1.3","assets":[{"name":"SYMPL-1.3.apk","browser_download_url":"https://example.com/1.3.apk","size":3}]},
                {"tag_name":"sympl-1.10","body":"notes","assets":[
                    {"name":"notes.txt","browser_download_url":"https://example.com/notes.txt","size":1},
                    {"name":"SYMPL-1.10.apk","browser_download_url":"https://example.com/1.10.apk","size":10}
                ]},
                {"tag_name":"sympl-2.0","prerelease":true,"assets":[{"name":"SYMPL-2.0.apk","browser_download_url":"https://example.com/2.0.apk","size":20}]}
            ]""",
        )
        val latest = AppUpdate.parseLatestRelease(releases)
        assertEquals("1.10", latest?.version)
        assertEquals("SYMPL-1.10.apk", latest?.apkName)
        assertEquals(10L, latest?.apkSize)
    }

    @Test fun noSymplReleaseReturnsNull() {
        assertNull(AppUpdate.parseLatestRelease(JSONArray("""[{"tag_name":"personal-50","assets":[]}]""")))
    }

    @Test fun comparesVersionsNumerically() {
        assertTrue(AppUpdate.compareVersions("1.10", "1.9") > 0)
        assertEquals(0, AppUpdate.compareVersions("1.4", "1.4.0"))
        assertTrue(AppUpdate.compareVersions("1.4", "1.5") < 0)
    }
}
