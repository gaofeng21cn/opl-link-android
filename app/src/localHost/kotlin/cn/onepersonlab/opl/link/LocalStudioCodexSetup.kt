package cn.onepersonlab.opl.link

import androidx.compose.runtime.Composable
import cn.onepersonlab.opl.link.runtime.AndroidLocalRuntimeManager

/** Opens Studio's canonical first-run setup page inside the authenticated workbench. */
@Composable
internal fun LocalStudioCodexSetup(manager: AndroidLocalRuntimeManager, onClose: () -> Unit) {
    LocalStudioWorkbench(manager, onClose, initialPath = "/first-run")
}
