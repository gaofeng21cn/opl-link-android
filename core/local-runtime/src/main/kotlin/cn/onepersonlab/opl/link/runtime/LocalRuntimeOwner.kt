package cn.onepersonlab.opl.link.runtime

import android.content.Context

/** Process-wide owner shared by the localHost UI adapter, import flow, and service. */
object LocalRuntimeOwner {
    @Volatile
    private var instance: AndroidLocalRuntimeManager? = null

    fun manager(context: Context): AndroidLocalRuntimeManager {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: AndroidLocalRuntimeManager(context.applicationContext).also { instance = it }
        }
    }
}
