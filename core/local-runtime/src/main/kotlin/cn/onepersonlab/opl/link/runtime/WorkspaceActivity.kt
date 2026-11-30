package cn.onepersonlab.opl.link.runtime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

/** User-selected SAF imports, exports, and shares for private POSIX workspaces. */
class WorkspaceActivity : Activity() {
    private lateinit var status: TextView
    private var pendingFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocalWorkspace.root(this)
        status = TextView(this).apply {
            text = "文件存放在本机私有工作区，通过系统选择器进行传递。"
            textSize = 16f
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
            addView(status)
            addView(button("导入文件") { chooseImports() })
            addView(button("导出文件") { chooseExport() })
            addView(button("分享文件") { chooseShare() })
            addView(button("浏览工作区") { browseProvider() })
        }
        setContentView(layout)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 }
    }

    private fun chooseImports() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }, REQUEST_IMPORT)
    }

    private fun chooseExport() {
        val files = workspaceFiles()
        if (files.isEmpty()) {
            status.text = "工作区还没有文件"
            return
        }
        AlertDialog.Builder(this).setTitle("选择要导出的文件")
            .setItems(files.map { LocalWorkspace.relative(this, it) }.toTypedArray()) { _, index ->
                pendingFile = files[index]
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = contentResolver.getType(providerUri(files[index])) ?: "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, files[index].name)
                }, REQUEST_EXPORT)
            }.setNegativeButton("取消", null).show()
    }

    private fun chooseShare() {
        val files = workspaceFiles()
        if (files.isEmpty()) {
            status.text = "工作区还没有文件"
            return
        }
        AlertDialog.Builder(this).setTitle("选择要分享的文件")
            .setItems(files.map { LocalWorkspace.relative(this, it) }.toTypedArray()) { _, index ->
                shareFile(files[index])
            }.setNegativeButton("取消", null).show()
    }

    private fun workspaceFiles(): List<File> = LocalWorkspace.regularFiles(this)

    private fun browseProvider() {
        startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildRootUri(packageName + ".workspaces", "opl-link-workspaces"))
        })
    }

    @Deprecated("Uses the system SAF selection result.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        try {
            when (requestCode) {
                REQUEST_IMPORT -> status.text = "已导入 " + importUris(data) + " 个文件到本机私有工作区"
                REQUEST_EXPORT -> {
                    export(requireNotNull(pendingFile), requireNotNull(data.data))
                    status.text = "文件已导出"
                }
            }
        } catch (_: Exception) {
            status.text = "文件操作失败，请检查工作区权限和可用空间"
        }
    }

    private fun importUris(result: Intent): Int {
        val imported = buildDir(LocalWorkspace.DIRECTORY, "imported")
        val uris = buildList {
            result.data?.let(::add)
            result.clipData?.let { clip -> for (index in 0 until clip.itemCount) add(clip.getItemAt(index).uri) }
        }.distinct()
        require(uris.isNotEmpty())
        for (uri in uris) {
            val name = LocalWorkspace.safeName(displayName(uri))
            val target = uniqueFile(imported, name)
            val temporary = File.createTempFile(".opl-import-", ".part", imported)
            try {
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input)
                    FileOutputStream(temporary).use { output ->
                        input.copyBoundedTo(output)
                        output.fd.sync()
                    }
                }
                check(temporary.renameTo(target))
            } finally {
                temporary.delete()
            }
        }
        return uris.size
    }

    private fun export(source: File, target: Uri) {
        require(LocalWorkspace.resolve(this, LocalWorkspace.relative(this, source)) == source.canonicalFile)
        contentResolver.openOutputStream(target, "w").use { output ->
            requireNotNull(output)
            source.inputStream().use { it.copyBoundedTo(output) }
        }
    }

    private fun shareFile(source: File) {
        val uri = providerUri(source)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri) ?: "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newUri(contentResolver, source.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "分享文件"))
    }

    private fun providerUri(file: File): Uri {
        val id = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(LocalWorkspace.relative(this, file).toByteArray(Charsets.UTF_8))
        return DocumentsContract.buildDocumentUri(packageName + ".workspaces", id)
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import"

    private fun buildDir(vararg names: String): File {
        var current = LocalWorkspace.root(this)
        for (part in names) {
            current = LocalWorkspace.resolve(this, join(current, LocalWorkspace.safeName(part)))
            if (!current.exists()) require(current.mkdir())
            require(current.isDirectory)
        }
        return current
    }

    private fun join(parent: File, name: String) =
        if (parent == LocalWorkspace.root(this)) name else LocalWorkspace.relative(this, parent) + "/" + name

    private fun uniqueFile(directory: File, name: String): File {
        var target = LocalWorkspace.resolve(this, join(directory, name))
        var suffix = 1
        while (target.exists()) {
            val extension = name.substringAfterLast('.', "").takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
            val base = if (extension.isEmpty()) name else name.dropLast(extension.length)
            target = LocalWorkspace.resolve(this, join(directory, "$base-$suffix$extension"))
            suffix++
        }
        return target
    }

    private fun java.io.InputStream.copyBoundedTo(output: java.io.OutputStream) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_FILE_BYTES)
            output.write(buffer, 0, read)
        }
    }

    companion object {
        private const val REQUEST_IMPORT = 1
        private const val REQUEST_EXPORT = 2
        private const val MAX_FILE_BYTES = 256L * 1024 * 1024
    }
}
