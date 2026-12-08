package cn.onepersonlab.opl.link

import android.app.Application
import androidx.core.content.FileProvider
import cn.onepersonlab.opl.link.transport.AppUpdater
import cn.onepersonlab.opl.link.transport.LinkRepository

/** Keeps repository identity, updater, and the Activity model process-scoped. */
class LinkApplication : Application() {
    val repository: LinkRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LinkRepository(applicationContext, BuildConfig.VERSION_NAME)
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
}
