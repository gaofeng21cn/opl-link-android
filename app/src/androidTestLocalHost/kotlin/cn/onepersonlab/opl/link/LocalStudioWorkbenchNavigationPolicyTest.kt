package cn.onepersonlab.opl.link

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalStudioWorkbenchNavigationPolicyTest {
    private val origin = URI("http://127.0.0.1:43177")

    @Test
    fun admitsOnlyStudioEntryRoutesAndRejectsNavigationPayloads() {
        listOf("/", "/index.html", "/guid", "/first-run", "/startup-gate").forEach { path ->
            assertTrue(path, allows(path))
        }
        assertTrue(allows("/?postLoginSetupCheck=1"))

        listOf(
            "/settings",
            "/first-run?next=https://example.com",
            "/first-run#//example.com",
            "/%2e%2e/first-run",
            "/%66irst-run",
            "https://example.com/first-run",
            "http://127.0.0.1:43178/first-run",
        ).forEach { target -> assertFalse(target, allows(target)) }

        assertFalse(allows("/first-run", method = "POST"))
        assertFalse(allows("/first-run", isForMainFrame = false))
        assertFalse(allows("/first-run", active = false))
        assertFalse(allows("/?postLoginSetupCheck=1&next=https://example.com"))
    }

    @Test
    fun contentPolicyHashesOnlyInlineScriptsAndPinsNavigationSourcesToTheSessionOrigin() {
        val inlineScript = "globalThis.__BOOT__ = 1"
        val externalFallback = "globalThis.__EXTERNAL_FALLBACK__ = true"
        val html = "<script>$inlineScript</script>" +
            "<script src=\"/renderer.js\">$externalFallback</script>"

        val policy = studioWorkbenchContentSecurityPolicy(origin.toString(), html.toByteArray(Charsets.UTF_8))

        assertTrue(policy.contains(cspHash(inlineScript)))
        assertFalse(policy.contains(cspHash(externalFallback)))
        assertTrue(policy.contains("connect-src ${origin};"))
        assertTrue(policy.contains("base-uri ${origin};"))
        assertFalse(policy.substringBefore(';').contains("'unsafe-inline'"))
        assertTrue(policy.contains("'unsafe-eval'"))
    }

    @Test
    fun contentPolicyDoesNotTreatMissingOrExternalScriptsAsInlineHashes() {
        val policy = studioWorkbenchContentSecurityPolicy(
            origin.toString(),
            "<script src=\"/renderer.js\"></script>".toByteArray(Charsets.UTF_8),
        )

        assertTrue(policy.contains("script-src 'self' 'unsafe-eval';"))
        assertFalse(policy.contains("sha256-"))
    }

    private fun allows(
        target: String,
        method: String = "GET",
        isForMainFrame: Boolean = true,
        active: Boolean = true,
    ): Boolean = StudioWorkbenchNavigationPolicy.allowsMainFrame(
        Uri.parse(if (target.startsWith("http")) target else origin.toString() + target),
        origin,
        method,
        isForMainFrame,
        active,
    )

    private fun cspHash(source: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
        return "'sha256-${Base64.getEncoder().encodeToString(digest)}'"
    }
}
