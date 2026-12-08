package cn.onepersonlab.opl.link

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import cn.onepersonlab.opl.link.runtime.AndroidLocalRuntimeManager
import cn.onepersonlab.opl.link.runtime.StudioWebSession
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun LocalStudioWorkbench(
    manager: AndroidLocalRuntimeManager,
    onClose: () -> Unit,
    initialPath: String = "/",
) {
    require(initialPath in StudioWorkbenchNavigationPolicy.MAIN_FRAME_PATHS)
    var session by remember(manager) { mutableStateOf<StudioWebSession?>(null) }
    var failed by remember(manager) { mutableStateOf(false) }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(manager) {
        try {
            val opened = withContext(Dispatchers.IO) { manager.openWorkbenchSession() }
            session = opened
            while (withContext(Dispatchers.IO) { manager.isWorkbenchActive(opened) }) delay(500)
            close()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val active = session
    if (active == null) {
        BackHandler { close() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (failed) Button(onClick = close) { Text("本机 Studio 未能鉴权，返回") }
            else CircularProgressIndicator()
        }
        return
    }
    StudioWorkbenchView(active, { manager.isWorkbenchActive(active) }, close, initialPath)
}

@Composable
internal fun StudioWorkbenchView(
    session: StudioWebSession,
    isActive: () -> Boolean,
    onClose: () -> Unit,
    initialPath: String = "/",
) {
    var browser by remember(session) { mutableStateOf<StudioWorkbenchBrowser?>(null) }
    var picker by remember(session) { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = picker
        picker = null
        val selected = if (result.resultCode == android.app.Activity.RESULT_OK && browser?.active() == true) {
            val data = result.data
            buildList {
                data?.data?.let(::add)
                data?.clipData?.let { items -> for (i in 0 until items.itemCount) items.getItemAt(i).uri?.let(::add) }
            }.distinct().takeIf { uris -> uris.isNotEmpty() && uris.all { browser?.isUserDocument(it) == true } }
                ?.toTypedArray()
        } else null
        pending?.onReceiveValue(selected)
    }
    val close by rememberUpdatedState(onClose)
    BackHandler { browser?.goBackOrClose { close() } ?: close() }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            StudioWorkbenchBrowser(context, session, isActive, initialPath) { intent, callback ->
                if (picker != null) callback.onReceiveValue(null)
                else {
                    picker = callback
                    try { launcher.launch(intent) }
                    catch (_: android.content.ActivityNotFoundException) { picker = null; callback.onReceiveValue(null) }
                }
            }.also { browser = it }
        },
        onRelease = { view ->
            picker?.onReceiveValue(null)
            picker = null
            browser = null
            view.dispose()
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
internal class StudioWorkbenchBrowser(
    context: Context,
    private val session: StudioWebSession,
    private val running: () -> Boolean,
    private val initialPath: String = "/",
    choose: (Intent, ValueCallback<Array<Uri>>) -> Unit,
) : WebView(context) {
    @Volatile private var disposed = false
    private val origin = URI(session.origin)
    private val cookies = CookieManager.getInstance()

    init {
        layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
        require(initialPath in StudioWorkbenchNavigationPolicy.MAIN_FRAME_PATHS)
        require(origin.scheme == "http" && origin.host == "127.0.0.1" && origin.port in 1..65535 &&
            origin.rawAuthority == "127.0.0.1:${origin.port}" && origin.rawPath.isEmpty() &&
            origin.rawQuery == null && origin.rawFragment == null)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setGeolocationEnabled(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(true)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        cookies.setAcceptThirdPartyCookies(this, false)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !StudioWorkbenchNavigationPolicy.allowsMainFrame(
                    request.url, origin, request.method, request.isForMainFrame, active(),
                )

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!active() || !StudioWorkbenchNavigationPolicy.isLocal(request.url, origin)) return denied()
                if (!request.isForMainFrame) return null
                if (!StudioWorkbenchNavigationPolicy.allowsMainFrame(
                        request.url, origin, request.method, true, active(),
                    )) return denied()
                return runCatching { entryPage(request.url) }.getOrElse { denied() }
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) =
                callback.invoke(origin, false, false)

            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                if (!active() || view.url?.let {
                        StudioWorkbenchNavigationPolicy.allowsMainFrame(Uri.parse(it), origin, "GET", true, active())
                    } != true ||
                    params.mode !in setOf(FileChooserParams.MODE_OPEN, FileChooserParams.MODE_OPEN_MULTIPLE)) {
                    callback.onReceiveValue(null)
                    return true
                }
                val types = params.acceptTypes.flatMap { it.split(',') }.map(String::trim)
                    .filter { it.matches(Regex("[A-Za-z0-9.+-]+/([A-Za-z0-9.+*-]+)")) }.distinct()
                choose(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = types.singleOrNull() ?: "*/*"
                    if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                }, callback)
                return true
            }
        }
        // A session cookie has no persistent Max-Age. Its HttpOnly value never enters renderer JavaScript.
        cookies.setCookie(session.origin, "${session.cookie}; Path=/; HttpOnly; SameSite=Strict") { accepted ->
            if (accepted && active()) loadUrl(session.origin + initialPath)
        }
    }

    fun active(): Boolean = !disposed && running()

    fun isUserDocument(uri: Uri): Boolean = uri.scheme == "content" &&
        DocumentsContract.isDocumentUri(context, uri) && context.checkUriPermission(uri,
            android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun denied() = WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))

    // WebView request callbacks alone do not cover WebSockets or redirected subresources.
    // The authenticated HTML response scopes every renderer request to the current origin.
    private fun entryPage(uri: Uri): WebResourceResponse {
        val query = uri.encodedQuery?.let { "?$it" }.orEmpty()
        require(query.length <= 2048)
        val path = uri.encodedPath?.ifEmpty { "/" } ?: "/"
        val request = (URL("${session.origin}$path$query").openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 3000
            readTimeout = 10000
            setRequestProperty("Cookie", session.cookie)
            setRequestProperty("Accept", "text/html")
        }
        try {
            if (request.responseCode != 200 || request.contentType?.substringBefore(';') != "text/html") return denied()
            val bytes = request.inputStream.use { it.readNBytes(2 * 1024 * 1024 + 1) }
            if (bytes.size > 2 * 1024 * 1024 || !active()) return denied()
            val policy = studioWorkbenchContentSecurityPolicy(session.origin, bytes)
            return WebResourceResponse("text/html", "UTF-8", 200, "OK", mapOf(
                "Content-Security-Policy" to policy, "Cache-Control" to "no-store", "Referrer-Policy" to "no-referrer",
            ), ByteArrayInputStream(bytes))
        } finally { request.disconnect() }
    }

    fun goBackOrClose(close: () -> Unit) {
        if (!active()) { close(); return }
        // Studio's React menus and dialogs already handle the native Escape key.
        evaluateJavascript("!!document.querySelector('dialog[open], [role=dialog], [role=menu], [role=listbox]')") { overlay ->
            if (!active()) return@evaluateJavascript
            if (overlay == "true") {
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
            } else if (canGoBack()) goBack() else close()
        }
    }

    fun dispose() {
        disposed = true
        stopLoading()
        cookies.setCookie(session.origin, "opl-studio-session=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict")
        WebStorage.getInstance().deleteOrigin(session.origin)
        clearHistory()
        destroy()
    }

}

internal fun studioWorkbenchContentSecurityPolicy(origin: String, html: ByteArray): String {
    val inlineHashes = INLINE_SCRIPT_TAG.findAll(html.toString(Charsets.UTF_8))
        .mapNotNull { match ->
            val attributes = match.groupValues[1]
            if (SCRIPT_SOURCE_ATTRIBUTE.containsMatchIn(attributes)) return@mapNotNull null
            val source = match.groupValues[2].replace("\r\n", "\n").replace('\r', '\n')
            if (source.isEmpty()) return@mapNotNull null
            val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
            "'sha256-${Base64.getEncoder().encodeToString(digest)}'"
        }
        .distinct()
        .joinToString(" ")
    val scripts = listOf("'self'", "'unsafe-eval'", inlineHashes).filter(String::isNotEmpty).joinToString(" ")
    return "default-src 'none'; script-src $scripts; style-src 'self' 'unsafe-inline'; " +
        "img-src 'self' data: blob:; font-src 'self' data:; connect-src $origin; " +
        "media-src 'self' blob:; object-src 'none'; frame-src 'none'; worker-src 'none'; " +
        "base-uri $origin; form-action 'none'; frame-ancestors 'none'"
}

private val INLINE_SCRIPT_TAG = Regex("<script\\b([^>]*)>([\\s\\S]*?)</script\\s*>", RegexOption.IGNORE_CASE)
private val SCRIPT_SOURCE_ATTRIBUTE = Regex("(?:^|\\s)src\\s*=", RegexOption.IGNORE_CASE)

/** Restricts top-level WebView navigation to the Studio shell's canonical entry routes. */
internal object StudioWorkbenchNavigationPolicy {
    val MAIN_FRAME_PATHS = setOf("", "/", "/index.html", "/guid", "/first-run", "/startup-gate")

    fun isLocal(uri: Uri, origin: URI): Boolean =
        uri.scheme == origin.scheme && uri.encodedAuthority == origin.rawAuthority

    fun allowsMainFrame(
        uri: Uri,
        origin: URI,
        method: String,
        isForMainFrame: Boolean,
        active: Boolean,
    ): Boolean {
        if (!active || !isForMainFrame || method != "GET" || !isLocal(uri, origin)) return false
        val path = uri.encodedPath.orEmpty()
        if (path !in MAIN_FRAME_PATHS || uri.encodedFragment != null) return false
        val query = uri.encodedQuery ?: return true
        return path in setOf("", "/", "/index.html") && query == "postLoginSetupCheck=1"
    }
}
