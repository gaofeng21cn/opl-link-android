package cn.onepersonlab.opl.link

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.ui.AppRoot
import cn.onepersonlab.opl.link.ui.CompanionModel
import cn.onepersonlab.opl.link.ui.OplLinkTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as LinkApplication
    private val repository get() = app.repository
    private val model by viewModels<CompanionModel> { LinkModelFactory(repository) }
    private val appUpdater get() = app.appUpdater
    private var pairingLink by mutableStateOf<String?>(null)
    private var oidcCallbackUri by mutableStateOf<String?>(null)
    private var appearanceMode by mutableStateOf("system")
    private var externalShare by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        appearanceMode = prefs.getString(PREF_APPEARANCE, "system")?.takeIf { it in setOf("system", "light", "dark") } ?: "system"
        pairingLink = savedInstanceState?.getString(STATE_PAIR_LINK) ?: intent?.dataString.takeIf(::isPairLink)
        oidcCallbackUri = savedInstanceState?.getString(STATE_OIDC_CALLBACK) ?: intent?.dataString.takeIf(::isOidcCallback)
        externalShare = savedInstanceState?.let { restoreSharedIntent(it) } ?: intent.takeIf(::isShareIntent)?.let(::copyShareIntent)
        intent?.data = null
        setContent {
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (appearanceMode) {
                "dark" -> true
                "light" -> false
                else -> systemDark
            }
            OplLinkTheme(darkTheme = darkTheme) {
                AppRoot(
                    repository = repository,
                    model = model,
                    initialLink = pairingLink,
                    onPairLinkConsumed = { pairingLink = null },
                    oidcCallbackUri = oidcCallbackUri,
                    onOidcCallbackConsumed = { oidcCallbackUri = null },
                    shareIntent = externalShare,
                    onShareIntentConsumed = { externalShare = null },
                    appUpdater = appUpdater,
                    appearanceMode = appearanceMode,
                    onAppearanceChange = { next ->
                        val normalized = next.takeIf { it in setOf("system", "light", "dark") } ?: "system"
                        appearanceMode = normalized
                        prefs.edit().putString(PREF_APPEARANCE, normalized).apply()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.dataString?.takeIf(::isPairLink)?.let { pairingLink = it }
        intent.dataString?.takeIf(::isOidcCallback)?.let { oidcCallbackUri = it }
        intent.takeIf(::isShareIntent)?.let(::copyShareIntent)?.let { externalShare = it }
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

    override fun onSaveInstanceState(outState: Bundle) {
        if (pairingLink != null) outState.putString(STATE_PAIR_LINK, pairingLink)
        if (oidcCallbackUri != null) outState.putString(STATE_OIDC_CALLBACK, oidcCallbackUri)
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

    private fun isOidcCallback(value: String?): Boolean =
        value?.startsWith("opllink://oauth/callback", ignoreCase = true) == true ||
            value?.startsWith("cn.onepersonlab.opl.link://oauth/callback", ignoreCase = true) == true

    private fun isShareIntent(value: Intent?): Boolean =
        value?.action in setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)

    private fun sharedUris(value: Intent): List<Uri> = buildList {
        value.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let(::add)
        value.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let(::addAll)
        value.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add) }
    }.distinct().take(5)

    private companion object {
        const val PREFS_NAME = "opl_link_prefs"
        const val PREF_APPEARANCE = "opl_link_appearance"
        const val STATE_PAIR_LINK = "pairing_link"
        const val STATE_OIDC_CALLBACK = "oidc_callback_uri"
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
