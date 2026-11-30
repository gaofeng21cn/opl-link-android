package cn.onepersonlab.opl.link.runtime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidRuntimeArtifactVerifierInstrumentedTest {
    @Test
    fun verifiesOwnerSignatureOnAndroidRuntime() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manifest = context.assets.open("runtime-v0.1.19/manifest.json").use { it.readBytes() }
        val signature = context.assets.open("runtime-v0.1.19/manifest.json.sig").use { it.readBytes() }

        val verified = AndroidRuntimeArtifactVerifier.verifySignedManifest(manifest, signature)

        assertEquals("0.1.19", verified.studioVersion)
        assertEquals("0.172.0", verified.codexVersion)
    }

    @Test
    fun rejectsChangedManifestOnAndroidRuntime() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manifest = context.assets.open("runtime-v0.1.19/manifest.json").use { it.readBytes() }
        val signature = context.assets.open("runtime-v0.1.19/manifest.json.sig").use { it.readBytes() }
        val changedManifest = manifest.copyOf().apply {
            val index = String(this, Charsets.UTF_8).indexOf("\"0.1.19\"")
            this[index + 1] = '9'.code.toByte()
        }

        assertThrows(IllegalArgumentException::class.java) {
            AndroidRuntimeArtifactVerifier.verifySignedManifest(changedManifest, signature)
        }
    }
}
