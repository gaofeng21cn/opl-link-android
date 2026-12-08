package cn.onepersonlab.opl.link

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.ui.AppRoot
import cn.onepersonlab.opl.link.ui.CompanionModel
import cn.onepersonlab.opl.link.ui.OplLinkTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as LinkApplication
    private val repository get() = app.repository
    private val model by viewModels<CompanionModel> { LinkModelFactory(repository) }
    private val localRuntimeManager get() = app.localRuntimeManager
    private val appUpdater get() = app.appUpdater
    private var pairingLink by mutableStateOf<String?>(null)
    private var externalShare by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pairingLink = savedInstanceState?.getString(STATE_PAIR_LINK) ?: intent?.dataString.takeIf(::isPairLink)
        externalShare = savedInstanceState?.let { restoreSharedIntent(it) } ?: intent.takeIf(::isShareIntent)?.let(::copyShareIntent)
        intent?.data = null
        setContent {
            OplLinkTheme {
                AppRoot(
                    repository = repository,
                    model = model,
                    initialLink = pairingLink,
                    onPairLinkConsumed = { pairingLink = null },
                    shareIntent = externalShare,
                    onShareIntentConsumed = { externalShare = null },
                    localRuntimeManager = localRuntimeManager,
                    appUpdater = appUpdater,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pairingLink = intent.dataString.takeIf(::isPairLink)
        externalShare = intent.takeIf(::isShareIntent)?.let(::copyShareIntent)
        intent.data = null
    }

    override fun onStart() {
        super.onStart()
        model.setForegroundActive(true)
    }

    override fun onStop() {
        model.setForegroundActive(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val runtime = localRuntimeManager ?: return
        lifecycleScope.launch {
            runtime.refresh()
            if (runtime.state.value.status != cn.onepersonlab.opl.link.ui.LocalHostRuntimeStatus.RUNNING) {
                model.localHostStopped()
                model.refreshPairedHosts()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (pairingLink != null) outState.putString(STATE_PAIR_LINK, pairingLink)
        externalShare?.let { share ->
            share.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { outState.putString(STATE_SHARE_TEXT, it.toString()) }
            val uris = sharedUris(share)
            if (uris.isNotEmpty()) outState.putStringArrayList(STATE_SHARE_URIS, ArrayList(uris.map(Uri::toString)))
            outState.putString(STATE_SHARE_MIME, share.type)
        }
        super.onSaveInstanceState(outState)
    }

    private fun restoreSharedIntent(state: Bundle): Intent? {
        val text = state.getString(STATE_SHARE_TEXT)
        val uris = state.getStringArrayList(STATE_SHARE_URIS).orEmpty().mapNotNull(Uri::parse)
        if (text.isNullOrBlank() && uris.isEmpty()) return null
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            setClass(this@MainActivity, MainActivity::class.java)
            type = state.getString(STATE_SHARE_MIME) ?: "application/octet-stream"
            putExtra(Intent.EXTRA_TEXT, text)
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    }

    private fun copyShareIntent(source: Intent) = Intent(source)

    private fun isPairLink(value: String?): Boolean = value?.startsWith("opllink://pair?", ignoreCase = true) == true

    private fun isShareIntent(value: Intent?): Boolean =
        value?.action in setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)

    private fun sharedUris(value: Intent): List<Uri> = buildList {
        value.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let(::add)
        value.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let(::addAll)
        value.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add) }
    }.distinct().take(5)

    private companion object {
        const val STATE_PAIR_LINK = "pairing_link"
        const val STATE_SHARE_TEXT = "share_text"
        const val STATE_SHARE_URIS = "share_uris"
        const val STATE_SHARE_MIME = "share_mime"
    }
}

private class LinkModelFactory(private val repository: LinkRepository) : androidx.lifecycle.ViewModelProvider.Factory {
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        check(modelClass.isAssignableFrom(CompanionModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return CompanionModel(repository) as T
    }
}
