package cn.onepersonlab.opl.link.runtime

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** Imports the owner-signed manifest, signature and ARM64 runtime archive through SAF. */
class RuntimeImportActivity : Activity() {
    private lateinit var status: TextView
    private var archiveUri: Uri? = null
    private var manifestUri: Uri? = null
    private var signatureUri: Uri? = null
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 16f; text = "选择已签名的 Linux ARM64 运行时文件。" }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
            addView(status)
            addView(button("选择 runtime.tar.gz") { choose(REQUEST_ARCHIVE, "application/gzip") })
            addView(button("选择 manifest.json") { choose(REQUEST_MANIFEST, "application/json") })
            // Android's DocumentsUI commonly reports .sig as application/octet-stream.
            // A text/plain filter makes the signed file visible but unselectable on API 35.
            addView(button("选择 manifest.json.sig") { choose(REQUEST_SIGNATURE, "*/*") })
            addView(button("校验并安装") { install() })
        }
        setContentView(layout)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 }
    }

    private fun choose(request: Int, type: String) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = type
        }, request)
    }

    @Deprecated("Uses the system SAF selection result.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQUEST_ARCHIVE -> archiveUri = data?.data
            REQUEST_MANIFEST -> manifestUri = data?.data
            REQUEST_SIGNATURE -> signatureUri = data?.data
        }
        status.text = "归档 ${if (archiveUri != null) "✓" else "○"} · manifest ${if (manifestUri != null) "✓" else "○"} · 签名 ${if (signatureUri != null) "✓" else "○"}"
    }

    private fun install() {
        val archive = archiveUri
        val manifest = manifestUri
        val signature = signatureUri
        if (archive == null || manifest == null || signature == null) {
            status.text = "请先选择归档、manifest 和签名文件。"
            return
        }
        status.text = "正在复制并校验运行时，首次安装可能需要几分钟。"
        executor.execute {
            try {
                val manifestBytes = contentResolver.openInputStream(manifest).use { requireNotNull(it).readBounded(MAX_MANIFEST_BYTES) }
                val signatureBytes = contentResolver.openInputStream(signature).use { requireNotNull(it).readBounded(MAX_SIGNATURE_BYTES) }
                val parsed = AndroidRuntimeArtifactVerifier.parseManifest(manifestBytes)
                val temporary = File.createTempFile("opl-runtime-", ".tar.gz", cacheDir)
                try {
                    contentResolver.openInputStream(archive).use { input ->
                        requireNotNull(input)
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= parsed.artifactBytes) { "运行时归档超过 manifest 声明长度" }
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                            require(total == parsed.artifactBytes) { "运行时归档长度不匹配" }
                        }
                    }
                    val result = LocalRuntimeOwner.manager(this).install(manifestBytes, signatureBytes, temporary)
                    runOnUiThread {
                        status.text = if (result.status == LocalRuntimeStatus.VERIFIED) {
                            "运行时已安装并通过验签，可返回 OPL Link 启动。"
                        } else result.detail
                    }
                } finally {
                    temporary.delete()
                }
            } catch (error: Throwable) {
                runOnUiThread { status.text = "安装失败：${error.message ?: error::class.java.simpleName}" }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun java.io.InputStream.readBounded(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "文件超过大小限制" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        private const val REQUEST_ARCHIVE = 1
        private const val REQUEST_MANIFEST = 2
        private const val REQUEST_SIGNATURE = 3
        private const val MAX_MANIFEST_BYTES = 64 * 1024
        private const val MAX_SIGNATURE_BYTES = 16 * 1024
    }
}
