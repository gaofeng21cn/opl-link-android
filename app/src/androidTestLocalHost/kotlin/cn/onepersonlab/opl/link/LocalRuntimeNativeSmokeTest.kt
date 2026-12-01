package cn.onepersonlab.opl.link

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.runtime.LocalNativeRuntimeFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LocalRuntimeNativeSmokeTest {
    @Test
    fun packagedProotStartsInsideTheAppProcess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val native = LocalNativeRuntimeFiles.ensure(context)
        val proot = File(native, "libproot.so")
        val loader = File(native, "libloader.so")
        assertTrue("localHost must package the PRoot executable", proot.isFile)

        val process = ProcessBuilder(proot.absolutePath, "--version").apply {
            directory(context.filesDir)
            redirectErrorStream(true)
            environment()["LD_LIBRARY_PATH"] = native.absolutePath
            environment()["PROOT_LOADER"] = loader.absolutePath
        }.start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertTrue("PRoot did not report its version: $output", output.contains("proot"))
        assertEquals("PRoot exited unsuccessfully: $output", 0, process.waitFor())
    }
}
