package cn.onepersonlab.opl.link

import android.app.Application
import android.content.Context
import androidx.core.content.FileProvider
import cn.onepersonlab.opl.link.transport.AppUpdater
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeManager
import cn.onepersonlab.opl.link.ui.UnavailableLocalHostRuntimeManager

/** Keeps repository identity, local runtime manager, updater, and the Activity model process-scoped. */
class LinkApplication : Application() {
    val repository: LinkRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LinkRepository(applicationContext, BuildConfig.LOCAL_HOST_ENABLED, BuildConfig.VERSION_NAME)
    }

    val appUpdater: AppUpdater by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppUpdater(
            context = applicationContext,
            distributionFlavor = BuildConfig.DISTRIBUTION_FLAVOR,
            currentVersionName = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
            debugBuild = BuildConfig.DEBUG,
            apkUriProvider = { apk ->
                FileProvider.getUriForFile(applicationContext, "${BuildConfig.APPLICATION_ID}.files", apk)
            },
        ).also { updater ->
            Thread({ runCatching { updater.cleanupCache() } }, "opl-updater-cleanup").apply {
                isDaemon = true
                start()
            }
        }
    }

    val localRuntimeManager: LocalHostRuntimeManager? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        if (!BuildConfig.LOCAL_HOST_ENABLED) return@lazy null
        runCatching {
            Class.forName("cn.onepersonlab.opl.link.LocalRuntimeManagerAdapter")
                .getConstructor(Context::class.java, LinkRepository::class.java)
                .newInstance(applicationContext, repository) as LocalHostRuntimeManager
        }.getOrElse { error ->
            android.util.Log.e("LinkApplication", "Failed to initialize LocalRuntimeManagerAdapter", error)
            UnavailableLocalHostRuntimeManager()
        }
    }
}
