package cn.onepersonlab.opl.link.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
    onConnected: (HostRef) -> Unit,
    onRemoved: (String) -> Unit,
    onSignOut: () -> Unit,
    dismiss: () -> Unit,
    onSyncLocalGateway: (suspend (String, String) -> Result<Unit>)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var profile by remember(account) { mutableStateOf<GatewayProfile?>(null) }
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
            feedback = "配对链接无效或已过期，请在电脑上重新生成。"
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

    LaunchedEffect(initialLink) {
        if (initialLink != null) acceptInput(initialLink)
    }
    LaunchedEffect(account) {
        try {
            profile = withContext(Dispatchers.IO) { account.profile() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            feedback = "读取账号信息失败。"
        } finally {
            restored = true
        }
    }
    fun discover() = launchWork("未能读取电脑目录。可以使用电脑生成的配对二维码或链接。") {
        hosts = withContext(Dispatchers.IO) { account.hosts() }
        if (hosts.isEmpty()) feedback = "账号下尚无电脑，请在电脑上开启 OPL Link 访问。"
    }
    LaunchedEffect(profile?.id) {
        if (profile == null) {
            hosts = emptyList()
        } else if (!showPair && hosts.isEmpty() && !busy) {
            discover()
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("连接电脑", style = MaterialTheme.typography.headlineSmall)
            if (busy || !restored) LinearProgressIndicator(Modifier.fillMaxWidth())
            feedback?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (candidate != null) {
                val current = candidate!!
                Text("核对电脑身份", style = MaterialTheme.typography.titleMedium)
                Text("请核对电脑上配对二维码旁的指纹。")
                Text(current.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                Button(
                    enabled = !busy,
                    onClick = {
                        launchWork("配对未完成。请检查电脑上的配对状态，必要时生成新的二维码。") {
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
                    Text(if (verifying) "双重验证" else "OPL 账号", style = MaterialTheme.typography.titleMedium)
                    if (verifying) {
                        OutlinedTextField(verificationCode, { verificationCode = it.trim() }, Modifier.fillMaxWidth(),
                            enabled = !busy, singleLine = true, label = { Text("验证器验证码") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                        Button(enabled = !busy && verificationCode.isNotBlank(), onClick = {
                            launchWork("验证失败，请核对验证码后重试。") {
                                val result = withContext(Dispatchers.IO) { account.verify(verificationCode) }
                                verificationCode = ""
                                verifying = false
                                profile = result
                            }
                        }) { Text("验证并登录") }
                        TextButton(enabled = !busy, onClick = {
                            verifying = false
                            verificationCode = ""
                            scope.launch(Dispatchers.IO) { account.cancelVerification() }
                        }) { Text("返回登录") }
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
                                        val syncMessage = onSyncLocalGateway?.let { sync ->
                                            withContext(Dispatchers.IO) { sync(submittedEmail, submittedPassword) }.fold(
                                                onSuccess = { "已同步登录本机 OPL 节点并更新模型与远程状态。" },
                                                onFailure = { err -> "远程已登录；本机节点同步未完成：${err.message ?: err::class.java.simpleName}" },
                                            )
                                        }
                                        val discovered = withContext(Dispatchers.IO) { runCatching { account.hosts() }.getOrDefault(emptyList()) }
                                        hosts = discovered
                                        profile = result.profile
                                        feedback = syncMessage ?: if (discovered.isEmpty()) "账号下尚无电脑，请在电脑上开启 OPL Link 访问。" else null
                                    }
                                    GatewayLoginResult.VerificationRequired -> verifying = true
                                }
                            }
                        }) { Text("登录") }
                    }
                } else {
                    Text(signedIn.email, style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton(enabled = !busy, onClick = ::discover) { Text("刷新电脑目录") }
                        TextButton(enabled = !busy, onClick = {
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
                                hosts = emptyList()
                                onSignOut()
                                if (revocationFailed) feedback = "本机已退出，远端撤销结果仍需确认。"
                            }
                        }) { Text("退出账号") }
                    }
                    hosts.forEach { host ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(host.name)
                                Text(if (host.online) "在线" else "离线", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(enabled = !busy && host.online, onClick = {
                                launchWork("未能连接这台电脑，请刷新目录并检查电脑上的远程访问设置。") {
                                    onConnected(withContext(Dispatchers.IO) { account.enroll(host) })
                                }
                            }) { Text("连接") }
                        }
                    }
                }
            }

            if (!showPair) {
                OutlinedButton(enabled = !busy, onClick = { showPair = true; password = ""; verificationCode = ""; feedback = null }) {
                    Text("使用二维码或配对链接")
                }
            } else {
                Text("使用配对码", style = MaterialTheme.typography.titleMedium)
                Text("在 OPL Link Host 或 OPL App 上生成配对码，两分钟内有效。")
                OutlinedButton(enabled = !busy, onClick = ::scanPair) { Text("拍摄电脑二维码") }
                OutlinedButton(enabled = !busy, onClick = { selectPicture.launch(arrayOf("image/*")) }) {
                    Text("从相册选择二维码")
                }
                OutlinedTextField(link, { link = it.take(16_384) }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text("粘贴配对链接") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation())
                Button(enabled = !busy && link.isNotBlank(), onClick = { acceptInput(link) }) { Text("查看电脑指纹") }
                TextButton(enabled = !busy, onClick = { showPair = false; link = ""; feedback = null }) { Text("返回账号") }
            }

            if (paired.isNotEmpty()) {
                HorizontalDivider()
                Text("已配对的电脑", style = MaterialTheme.typography.titleMedium)
                paired.forEach { host ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(host.name, Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = { onConnected(host) }) { Text("打开") }
                        TextButton(enabled = !busy, onClick = { remove = host }) { Text("移除") }
                    }
                }
            }
        }
    }
    remove?.let { host ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("移除这台电脑？") },
            text = { Text("将清除本机保存的「" + host.name + "」连接信息。") },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    remove = null
                    launchWork("未能移除电脑，请检查连接状态。") {
                        withContext(Dispatchers.IO) { repo.forget(host.key) }
                        onRemoved(host.key)
                    }
                }) { Text("移除") }
            })
    }
}
