package cn.onepersonlab.opl.link

import android.app.Application
import android.content.Context
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeManager
import cn.onepersonlab.opl.link.ui.UnavailableLocalHostRuntimeManager

/** Keeps repository identity, local runtime manager, and the Activity model process-scoped. */
class LinkApplication : Application() {
    val repository: LinkRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LinkRepository(applicationContext, BuildConfig.LOCAL_HOST_ENABLED)
    }

    val localRuntimeManager: LocalHostRuntimeManager? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        if (!BuildConfig.LOCAL_HOST_ENABLED) return@lazy null
        runCatching {
            Class.forName("cn.onepersonlab.opl.link.LocalRuntimeManagerAdapter")
                .getConstructor(Context::class.java, LinkRepository::class.java)
                .newInstance(applicationContext, repository) as LocalHostRuntimeManager
        }.getOrElse { UnavailableLocalHostRuntimeManager() }
    }
}
