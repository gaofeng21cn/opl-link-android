package cn.onepersonlab.opl.link.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cn.onepersonlab.opl.link.protocol.HostPlatformInfo
import cn.onepersonlab.opl.link.protocol.HostPlatformKind
import cn.onepersonlab.opl.link.protocol.PairingLink
import cn.onepersonlab.opl.link.protocol.RemoteWire
import cn.onepersonlab.opl.link.transport.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale

private fun hostFingerprint(key: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(RemoteWire.decodeBase64Url(key))
    return digest.take(8).joinToString("") { "%02X".format(Locale.ROOT, it) }.chunked(4).joinToString(" ")
}

private fun formatTokenShort(tokens: Long?): String = when {
    tokens == null -> "--"
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
    else -> tokens.toString()
}

/** A link stays in composition memory until its fingerprint has been reviewed. */
private class PairCandidate(val link: String, val fingerprint: String)

private fun decodePairingLink(bitmap: Bitmap): String? {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
    val hints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )
    for (binary in listOf(BinaryBitmap(HybridBinarizer(source)), BinaryBitmap(GlobalHistogramBinarizer(source)))) {
        val reader = MultiFormatReader().apply { setHints(hints) }
        val text = try {
            reader.decodeWithState(binary).text
        } catch (_: NotFoundException) {
            null
        } catch (_: ChecksumException) {
            null
        } catch (_: FormatException) {
            null
        }
        if (text != null) return text
    }
    return null
}

private fun decodeSelectedImage(context: android.content.Context, uri: android.net.Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConnectionSheet(
    repo: LinkRepository,
    account: GatewayAccount,
    paired: List<HostRef>,
    initialLink: String?,
    initialProfile: GatewayProfile? = null,
    initialUsage: GatewayUsageSummary? = null,
    onConnected: (HostRef) -> Unit,
    onRemoved: (String) -> Unit,
    onSignOut: () -> Unit,
    dismiss: () -> Unit,
    onAccountChanged: ((GatewayProfile?, GatewayUsageSummary?) -> Unit)? = null,
    onBeginOidcSignIn: (() -> GatewayOidcAuthRequest)? = null,
    oidcBusy: Boolean = false,
    onDiscoveredHosts: ((List<GatewayHost>) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var profile by remember(account) { mutableStateOf(initialProfile) }
    var usage by remember(account) { mutableStateOf(initialUsage) }
    var hosts by remember(account) { mutableStateOf<List<GatewayHost>>(emptyList()) }
    var verifying by remember(account) { mutableStateOf(account.verificationPending) }
    var email by remember(account) { mutableStateOf("") }
    var password by remember(account) { mutableStateOf("") }
    var verificationCode by remember(account) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var restored by remember(account) { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var showPair by remember { mutableStateOf(initialLink != null) }
    var link by remember { mutableStateOf("") }
    var candidate by remember { mutableStateOf<PairCandidate?>(null) }
    var remove by remember { mutableStateOf<HostRef?>(null) }

    fun acceptInput(raw: String) {
        showPair = true
        candidate = null
        try {
            val parsed = PairingLink.parse(raw)
            candidate = PairCandidate(raw.trim(), hostFingerprint(parsed.hostIdentityKey))
            link = ""
            feedback = null
        } catch (_: IllegalArgumentException) {
            feedback = "配对链接无效或已过期，请在原设备上重新生成。"
        }
    }

    fun launchWork(failure: String, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        feedback = null
        scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: GatewayError) {
                feedback = error.message ?: failure
            } catch (_: Exception) {
                // Service and transport exceptions may contain untrusted payload or URL details.
                feedback = failure
            } finally {
                busy = false
            }
        }
    }

    fun discover(silentEmpty: Boolean = false) = launchWork("未能读取云端设备目录，可使用下方二维码或配对链接。") {
        val loadedHosts = withContext(Dispatchers.IO) { account.hosts() }
        hosts = loadedHosts
        val summary = withContext(Dispatchers.IO) { runCatching { account.refreshAccountSummary() }.getOrNull() }
        if (summary != null) {
            profile = summary.first
            usage = summary.second
            onAccountChanged?.invoke(summary.first, summary.second)
        }
        onDiscoveredHosts?.invoke(loadedHosts)
        if (loadedHosts.isEmpty() && !silentEmpty) {
            feedback = null
        }
    }

    LaunchedEffect(initialLink) {
        if (initialLink != null) acceptInput(initialLink)
    }
    LaunchedEffect(initialProfile, initialUsage) {
        profile = initialProfile
        usage = initialUsage
    }
    LaunchedEffect(account) {
        try {
            val cached = withContext(Dispatchers.IO) { account.profile() }
            if (cached != null) profile = cached
            val summary = withContext(Dispatchers.IO) { runCatching { account.refreshAccountSummary() }.getOrNull() }
            if (summary != null) {
                profile = summary.first
                usage = summary.second
                onAccountChanged?.invoke(summary.first, summary.second)
            }
            if ((cached ?: profile) != null && !showPair) {
                val discovered = withContext(Dispatchers.IO) { runCatching { account.hosts() }.getOrNull() }
                if (discovered != null) hosts = discovered
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            feedback = "读取账号信息失败。"
        } finally {
            restored = true
        }
    }
    LaunchedEffect(profile?.id) {
        if (profile == null) {
            hosts = emptyList()
            usage = null
        } else if (!showPair && !busy && (hosts.isEmpty() || usage == null)) {
            discover(silentEmpty = true)
        }
    }

    var captureFile by remember { mutableStateOf<File?>(null) }
    var captureUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val scanPicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val file = captureFile
        val uri = captureUri
        captureFile = null
        captureUri = null
        if (!captured || uri == null) {
            file?.delete()
            feedback = "已取消相机拍摄。也可以从相册选择二维码，或粘贴配对链接。"
        } else {
            launchWork("相机图像没有清晰的 OPL Link 配对码，请从相册选择原图或粘贴链接。") {
                try {
                    val bitmap = withContext(Dispatchers.IO) { decodeSelectedImage(context, uri) }
                    if (bitmap == null) {
                        feedback = "无法读取拍摄的图片。"
                    } else {
                        val raw = withContext(Dispatchers.Default) {
                            try { decodePairingLink(bitmap) } finally { bitmap.recycle() }
                        }
                        if (raw == null) feedback = "没有识别到配对码，请重新拍摄、选择二维码原图或粘贴链接。"
                        else acceptInput(raw)
                    }
                } finally {
                    file?.delete()
                }
            }
        }
    }
    val selectPicture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            feedback = "已取消选择。"
        } else {
            launchWork("没有识别到配对码，请选择包含完整清晰二维码的图片。") {
                val bitmap = withContext(Dispatchers.IO) {
                    decodeSelectedImage(context, uri)
                }
                if (bitmap == null) {
                    feedback = "无法读取所选图片。"
                } else {
                    val raw = withContext(Dispatchers.Default) {
                        try { decodePairingLink(bitmap) } finally { bitmap.recycle() }
                    }
                    if (raw == null) feedback = "没有识别到配对码，请重新选择清晰的二维码原图。"
                    else acceptInput(raw)
                }
            }
        }
    }
    fun scanPair() {
        val tempFile = runCatching {
            val directory = File(context.cacheDir, "qr-capture").apply { mkdirs() }
            File.createTempFile("qr-", ".jpg", directory)
        }.getOrNull()
        val uri = tempFile?.let { file ->
            runCatching { FileProvider.getUriForFile(context, "${context.packageName}.files", file) }.getOrNull()
        }
        if (tempFile == null || uri == null) {
            tempFile?.delete()
            feedback = "无法准备拍照临时文件，请从相册选择二维码或粘贴链接。"
            return
        }
        captureFile?.delete()
        captureFile = tempFile
        captureUri = uri
        try {
            scanPicture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            captureFile?.delete()
            captureFile = null
            captureUri = null
            feedback = "设备没有可用的相机。也可以从相册选择二维码或粘贴配对链接。"
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) dismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("OPL Cloud 账号与设备", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (busy || oidcBusy || !restored) LinearProgressIndicator(Modifier.fillMaxWidth())
            feedback?.let { message ->
                val isForbidden = "尚未开通" in message
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        if (isForbidden) {
                            FilledTonalButton(
                                onClick = {
                                    val targetUrl = usage?.origins?.cloud ?: GatewayEcosystemOrigins.PRODUCTION.cloud
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))) }
                                        .onFailure { feedback = "无法打开系统浏览器，请手动访问 $targetUrl" }
                                },
                            ) { Text("前往 OPL Cloud 开通服务") }
                        }
                    }
                }
            }

            if (candidate != null) {
                val current = candidate!!
                Text("核对设备身份", style = MaterialTheme.typography.titleMedium)
                Text("请核对原设备上配对二维码旁的指纹。")
                Text(current.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                Button(
                    enabled = !busy,
                    onClick = {
                        launchWork("配对未完成。请检查原设备上的配对状态，必要时生成新的二维码。") {
                            val host = withContext(Dispatchers.IO) { repo.pair(current.link) }
                            candidate = null
                            onConnected(host)
                        }
                    },
                ) { Text("指纹一致，连接") }
                TextButton(enabled = !busy, onClick = { candidate = null; feedback = null }) { Text("取消配对") }
                return@Column
            }

            if (restored && !showPair) {
                val signedIn = profile
                if (signedIn == null) {
                    Text(if (verifying) "双重验证" else "登录 OPL Cloud 账号", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "OPL Cloud 与 OPL Gateway 共用同一账号，登录后可查看账户余额、今日用量并自动发现云端与本地设备。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!verifying && onBeginOidcSignIn != null) {
                        Button(
                            enabled = !busy && !oidcBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                runCatching {
                                    val req = onBeginOidcSignIn()
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(req.authorizeUrl)))
                                }.onFailure {
                                    feedback = "无法拉起系统浏览器完成 OPL Cloud 登录，可使用下方邮箱密码登录。"
                                }
                            },
                        ) {
                            Text(if (oidcBusy) "正在完成 OPL Cloud 授权…" else "使用 OPL Cloud 登录（支持通行密钥）")
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider(Modifier.weight(1f))
                            Text("或使用账号密码登录", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HorizontalDivider(Modifier.weight(1f))
                        }
                    }
                    if (verifying) {
                        OutlinedTextField(verificationCode, { verificationCode = it.trim() }, Modifier.fillMaxWidth(),
                            enabled = !busy, singleLine = true, label = { Text("验证器验证码") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                        Button(enabled = !busy && verificationCode.isNotBlank(), onClick = {
                            launchWork("验证失败，请核对验证码后重试。") {
                                val verified = withContext(Dispatchers.IO) { account.verify(verificationCode) }
                                verificationCode = ""
                                verifying = false
                                val summary = withContext(Dispatchers.IO) { runCatching { account.refreshAccountSummary() }.getOrNull() }
                                profile = summary?.first ?: verified
                                usage = summary?.second
                                onAccountChanged?.invoke(profile, usage)
                            }
                        }) { Text("验证并登录") }
                        TextButton(enabled = !busy, onClick = {
                            verifying = false
                            verificationCode = ""
                            scope.launch(Dispatchers.IO) { account.cancelVerification() }
                        }) { Text("返回重填账号") }
                    } else {
                        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                            label = { Text("邮箱") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                            label = { Text("密码") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation())
                        Button(enabled = !busy && email.isNotBlank() && password.isNotEmpty(), onClick = {
                            val submittedEmail = email.trim()
                            val submittedPassword = password
                            launchWork("登录失败，请核对账号、密码和网络连接。") {
                                val result = withContext(Dispatchers.IO) { account.login(submittedEmail, submittedPassword) }
                                password = ""
                                when (result) {
                                    is GatewayLoginResult.SignedIn -> {
                                        val summary = withContext(Dispatchers.IO) { runCatching { account.refreshAccountSummary() }.getOrNull() }
                                        val discovered = withContext(Dispatchers.IO) { runCatching { account.hosts() }.getOrDefault(emptyList()) }
                                        hosts = discovered
                                        profile = summary?.first ?: result.profile
                                        usage = summary?.second
                                        onAccountChanged?.invoke(profile, usage)
                                    }
                                    GatewayLoginResult.VerificationRequired -> verifying = true
                                }
                            }
                        }) { Text("登录") }
                    }
                } else {
                    GatewayAccountCard(
                        profile = signedIn,
                        usage = usage,
                        busy = busy,
                        onRefresh = { discover(silentEmpty = true) },
                        onSignOut = {
                            launchWork("退出失败，请检查账号状态后重试。") {
                                val revocationFailed = withContext(Dispatchers.IO) {
                                    try {
                                        account.signOut()
                                        false
                                    } catch (error: Exception) {
                                        if (account.profile() != null) throw error
                                        true
                                    }
                                }
                                profile = null
                                usage = null
                                hosts = emptyList()
                                onAccountChanged?.invoke(null, null)
                                onSignOut()
                                if (revocationFailed) feedback = "本机已退出，远端撤销结果仍需确认。"
                            }
                        },
                    )

                    Text("可连接的远程设备", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (hosts.isEmpty()) {
                        Text(
                            "暂未发现账号下在线的远程设备。请在 Mac / Linux 启动 OPL Fleet Bridge，或在平板「One Person Lab」开启跨设备远控后点击刷新。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val cloudHosts = hosts.filter { HostPlatformInfo.resolve(it.platform, it.name).kind == HostPlatformKind.CLOUD }
                        val localHosts = hosts.filter { HostPlatformInfo.resolve(it.platform, it.name).kind != HostPlatformKind.CLOUD }
                        val sections = buildList {
                            if (cloudHosts.isNotEmpty()) add("OPL Cloud 云端工作空间" to cloudHosts)
                            if (localHosts.isNotEmpty()) add("我的本地设备" to localHosts)
                        }
                        sections.forEach { (sectionTitle, sectionHosts) ->
                            Text(sectionTitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            sectionHosts.forEach { host ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        HostDeviceGlyph(
                                            platform = host.platform,
                                            hostName = host.name,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Column(Modifier.weight(1f)) {
                                            val platformLabel = HostPlatformInfo.resolve(host.platform, host.name).displayLabel
                                            Text(host.name, style = MaterialTheme.typography.bodyLarge)
                                            Text(
                                                "$platformLabel · " + if (host.online) "远程在线 · 可连接" else "离线",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        FilledTonalButton(enabled = !busy && host.online, onClick = {
                                            launchWork("未能连接这台设备，请刷新目录并检查远程访问设置。") {
                                                onConnected(withContext(Dispatchers.IO) { account.enroll(host) })
                                            }
                                        }) { Text("连接") }
                                    }
                                }
                            }
                        }
                    }
                    if (usage?.linkServiceEnabled == false) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("当前账号尚未开通 OPL Link 跨设备服务。", style = MaterialTheme.typography.bodySmall)
                                FilledTonalButton(onClick = {
                                    val targetUrl = usage?.origins?.cloud ?: GatewayEcosystemOrigins.PRODUCTION.cloud
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))) }
                                        .onFailure { feedback = "无法打开浏览器，请访问 $targetUrl" }
                                }) { Text("前往 OPL Cloud 开通服务") }
                            }
                        }
                    }
                    val origins = usage?.origins ?: GatewayEcosystemOrigins.PRODUCTION
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "OPL Cloud" to origins.cloud,
                            "OPL Gateway" to origins.gateway,
                            "服务状态" to origins.status,
                        ).forEach { (label, url) ->
                            TextButton(
                                onClick = {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                        .onFailure { feedback = "无法打开浏览器，请手动访问 $url" }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) { Text(label, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }

            if (!showPair) {
                OutlinedButton(enabled = !busy, onClick = { showPair = true; password = ""; verificationCode = ""; feedback = null }) {
                    Text("使用二维码或配对链接连接其他设备")
                }
            } else {
                Text("使用配对码", style = MaterialTheme.typography.titleMedium)
                Text("在 Mac / Linux 的 OPL Fleet Bridge，或桌面 / 平板端「One Person Lab」跨设备远控弹窗生成配对码，两分钟内有效。")
                OutlinedButton(enabled = !busy, onClick = ::scanPair) { Text("拍摄设备二维码") }
                OutlinedButton(enabled = !busy, onClick = { selectPicture.launch(arrayOf("image/*")) }) {
                    Text("从相册选择二维码")
                }
                OutlinedTextField(link, { link = it.take(16_384) }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text("粘贴配对链接") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation())
                Button(enabled = !busy && link.isNotBlank(), onClick = { acceptInput(link) }) { Text("查看设备指纹") }
                TextButton(enabled = !busy, onClick = { showPair = false; link = ""; feedback = null }) { Text("返回账号与设备") }
            }

            if (paired.isNotEmpty()) {
                HorizontalDivider()
                Text("已保存的设备", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                paired.forEach { host ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(host.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(enabled = !busy, onClick = { onConnected(host) }) { Text("打开") }
                        TextButton(enabled = !busy, onClick = { remove = host }) { Text("移除") }
                    }
                }
            }
        }
    }
    remove?.let { host ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("移除这台设备？") },
            text = { Text("将清除本机保存的「${host.name}」连接信息。") },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    remove = null
                    launchWork("未能移除设备，请检查连接状态。") {
                        withContext(Dispatchers.IO) { repo.forget(host.key) }
                        onRemoved(host.key)
                    }
                }) { Text("移除") }
            })
    }
}

@Composable
private fun GatewayAccountCard(
    profile: GatewayProfile,
    usage: GatewayUsageSummary?,
    busy: Boolean,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier.size(42.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        profile.label.take(1).uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(profile.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(profile.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = !busy, onClick = onRefresh) { Text("刷新") }
                TextButton(
                    enabled = !busy,
                    onClick = onSignOut,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) { Text("退出") }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuotaStatTile(
                    title = "账户余额",
                    primary = formatQuotaAmount(profile.balance, profile.currency),
                    secondary = "OPL Cloud",
                    modifier = Modifier.weight(1f),
                )
                QuotaStatTile(
                    title = "今日用量",
                    primary = formatQuotaAmount(usage?.todayCost, usage?.currency ?: profile.currency),
                    secondary = "${formatTokenShort(usage?.todayTokens)} tok · ${usage?.todayRequests ?: 0} 次",
                    modifier = Modifier.weight(1f),
                )
                QuotaStatTile(
                    title = "累计消费",
                    primary = formatQuotaAmount(usage?.totalCost, usage?.currency ?: profile.currency),
                    secondary = "${formatTokenShort(usage?.totalTokens)} tok · ${usage?.totalRequests ?: 0} 次",
                    modifier = Modifier.weight(1f),
                )
            }

            if (usage != null && usage.activeGroups.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已开通分组", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    usage.activeGroups.forEach { group ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                group,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaStatTile(
    title: String,
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(secondary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
