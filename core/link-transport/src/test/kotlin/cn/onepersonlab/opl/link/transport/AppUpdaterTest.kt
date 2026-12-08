package cn.onepersonlab.opl.link.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun semVerComparesStableAndBetaVersionsAccurately() {
        val v022Beta1 = SemVer.parse("v0.2.2-beta.1")!!
        val v030Beta1 = SemVer.parse("0.3.0-beta.1")!!
        val v030Beta2 = SemVer.parse("v0.3.0-beta.2")!!
        val v030AndroidBeta2 = SemVer.parse("android-v0.3.0-beta.2")!!
        val v030Stable = SemVer.parse("0.3.0")!!

        assertTrue(v030Beta1 > v022Beta1)
        assertTrue(v030Beta2 > v030Beta1)
        assertEquals(v030Beta2, v030AndroidBeta2)
        assertTrue(v030AndroidBeta2 > v030Beta1)
        assertTrue(v030Stable > v030Beta2)
        assertFalse(v030Beta1 > v030Beta1)
        assertNull(SemVer.parse("not-a-version"))
    }

    @Test
    fun selectsExpectedFlavorAssetAndParsesSha256Sums() {
        assertEquals("app-base-release.apk", AppUpdater.expectedAssetName("base"))
        assertEquals("app-localHost-release.apk", AppUpdater.expectedAssetName("localHost"))

        val digestA = "a".repeat(64)
        val digestB = "b".repeat(64)
        assertEquals(digestA, AppUpdater.parseSha256Digest("sha256:${digestA.uppercase()}"))
        assertNull(AppUpdater.parseSha256Digest("sha256:short"))

        val sums = """
            $digestA  app-base-release.apk
            $digestB *dist/app-localHost-release.apk
        """.trimIndent()
        assertEquals(digestA, AppUpdater.parseChecksumFromText(sums, "app-base-release.apk"))
        assertEquals(digestB, AppUpdater.parseChecksumFromText(sums, "app-localHost-release.apk"))
        assertNull(AppUpdater.parseChecksumFromText(sums, "missing.apk"))
    }

    @Test
    fun urlAllowlistRejectsPlainHttpAndUntrustedHosts() {
        AppUpdater.requireAllowlistedHttpsUrl("https://api.github.com/repos/gaofeng21cn/opl-link-android/releases")
        AppUpdater.requireAllowlistedHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset/123")
        AppUpdater.requireAllowlistedHttpsUrl("https://release-assets.githubusercontent.com/asset")
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdater.requireAllowlistedHttpsUrl("http://github.com/gaofeng21cn/opl-link-android")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdater.requireAllowlistedHttpsUrl("https://evil.example.com/app-localHost-release.apk")
        }
    }

    @Test
    fun parsesAtomFeedTagsAndExpandedAssetsForRateLimitFallback() {
        val atom = """
            <feed>
              <entry><link rel="alternate" type="text/html" href="https://github.com/gaofeng21cn/opl-link-android/releases/tag/v0.3.0-beta.3"/></entry>
              <entry><link rel="alternate" type="text/html" href="https://github.com/gaofeng21cn/opl-link-android/releases/tag/android-runtime-v0.1.19"/></entry>
              <entry><link rel="alternate" type="text/html" href="https://github.com/gaofeng21cn/opl-link-android/releases/tag/v0.3.0-beta.3"/></entry>
            </feed>
        """.trimIndent()
        assertEquals(
            listOf("v0.3.0-beta.3", "android-runtime-v0.1.19"),
            AppUpdater.parseAtomReleaseTags(atom, "gaofeng21cn/opl-link-android"),
        )

        val expanded = """
            <ul>
              <li><a href="/gaofeng21cn/opl-link-android/releases/download/v0.3.0-beta.3/app-base-release.apk">base</a></li>
              <li><a href="/gaofeng21cn/opl-link-android/releases/download/v0.3.0-beta.3/app-localHost-release.apk">local</a></li>
              <li><a href="/gaofeng21cn/opl-link-android/releases/download/v0.3.0-beta.3/SHA256SUMS.txt">sums</a></li>
            </ul>
        """.trimIndent()
        assertEquals(
            setOf("app-base-release.apk", "app-localHost-release.apk", "SHA256SUMS.txt"),
            AppUpdater.parseExpandedAssetNames(expanded, "gaofeng21cn/opl-link-android", "v0.3.0-beta.3"),
        )
    }
}
