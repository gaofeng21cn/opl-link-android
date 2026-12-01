package cn.onepersonlab.opl.link.runtime

import android.content.Context
import java.io.File

/** The APK installer owns the executable directory for the localHost launcher. */
object LocalNativeRuntimeFiles {
    fun ensure(context: Context): File {
        val directory = File(context.applicationInfo.nativeLibraryDir)
        for (name in listOf("libproot.so", "libloader.so", "libtalloc.so", "libandroid-shmem.so")) {
            require(File(directory, name).isFile) { "localHost APK is missing $name" }
        }
        return directory
    }
}
