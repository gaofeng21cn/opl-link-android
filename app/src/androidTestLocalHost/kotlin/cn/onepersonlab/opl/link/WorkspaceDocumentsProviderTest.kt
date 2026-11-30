package cn.onepersonlab.opl.link

import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.runtime.LocalWorkspace
import cn.onepersonlab.opl.link.runtime.WorkspaceActivity
import cn.onepersonlab.opl.link.runtime.WorkspaceDocumentsProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.util.Base64
import java.util.Comparator
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkspaceDocumentsProviderTest {
    @Test
    fun providerEnumeratesAndReadsAndWritesPrivateWorkspaceFiles() {
        val context = targetContext()
        val provider = provider(context)
        val directoryName = "provider-test-${UUID.randomUUID()}"
        val directoryId = provider.createDocument(
            ROOT_DOCUMENT_ID,
            DocumentsContract.Document.MIME_TYPE_DIR,
            directoryName,
        )
        val fileId = provider.createDocument(directoryId, "text/plain", "note.txt")

        try {
            ParcelFileDescriptor.AutoCloseOutputStream(provider.openDocument(fileId, "w", null)).use { output ->
                output.write(TEST_CONTENT)
            }
            ParcelFileDescriptor.AutoCloseInputStream(provider.openDocument(fileId, "r", null)).use { input ->
                assertArrayEquals(TEST_CONTENT, input.readBytes())
            }

            provider.queryRoots(null).use { roots ->
                assertTrue(roots.moveToFirst())
                assertEquals(WorkspaceDocumentsProvider.ROOT_ID, roots.getString(
                    roots.getColumnIndexOrThrow(DocumentsContract.Root.COLUMN_ROOT_ID),
                ))
            }
            provider.queryChildDocuments(directoryId, null, null as String?).use { children ->
                assertTrue(children.moveToFirst())
                assertEquals("note.txt", children.getString(
                    children.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                ))
            }
        } finally {
            deleteTestDirectory(context, directoryName)
        }
    }

    @Test
    fun providerRejectsNonCanonicalUtf8AndTraversalDocumentIds() {
        val provider = provider(targetContext())

        assertDocumentNotFound(provider, "YQ==")
        assertDocumentNotFound(provider, Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(0xc0.toByte())))
        assertDocumentNotFound(provider, encodedId("../outside.txt"))
    }

    @Test
    fun recentAndSearchQueriesDoNotFollowWorkspaceSymlinks() {
        val context = targetContext()
        val provider = provider(context)
        val directoryName = "symlink-test-${UUID.randomUUID()}"
        val directoryId = provider.createDocument(
            ROOT_DOCUMENT_ID,
            DocumentsContract.Document.MIME_TYPE_DIR,
            directoryName,
        )
        provider.createDocument(directoryId, "text/plain", "visible.txt")

        val externalDirectory = File(context.cacheDir, directoryName).apply {
            mkdirs()
            File(this, "secret-needle.txt").writeText("outside workspace")
        }
        val workspaceDirectory = File(LocalWorkspace.root(context), directoryName)
        val linkedFile = File(workspaceDirectory, "linked-needle.txt")
        val linkedDirectory = File(workspaceDirectory, "linked-directory")
        try {
            Files.createSymbolicLink(linkedFile.toPath(), File(externalDirectory, "secret-needle.txt").toPath())
            Files.createSymbolicLink(linkedDirectory.toPath(), externalDirectory.toPath())

            provider.querySearchDocuments(WorkspaceDocumentsProvider.ROOT_ID, "needle", null).use { results ->
                assertEquals(0, results.count)
            }
            provider.queryRecentDocuments(WorkspaceDocumentsProvider.ROOT_ID, null).use { results ->
                while (results.moveToNext()) {
                    assertTrue(results.getString(
                        results.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    ) != "secret-needle.txt")
                }
            }
            assertDocumentNotFound(provider, encodedId("$directoryName/linked-needle.txt"))
        } finally {
            deleteTestDirectory(context, directoryName)
            externalDirectory.deleteRecursively()
        }
    }

    @Test
    fun workspaceActivityOpensTheSystemDocumentTreePicker() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        ActivityScenario.launch(WorkspaceActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val labels = mutableListOf<String>()
                collectText(activity.window.decorView, labels)
                assertTrue(labels.containsAll(listOf("导入文件", "导出文件", "分享文件", "浏览工作区")))
                findButton(activity.window.decorView, "浏览工作区")?.performClick()
            }

            val deadline = android.os.SystemClock.uptimeMillis() + 5_000
            var pickerResumed = false
            while (android.os.SystemClock.uptimeMillis() < deadline && !pickerResumed) {
                val output = instrumentation.uiAutomation.executeShellCommand("dumpsys activity activities").use {
                    ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
                }
                pickerResumed = output.contains("com.google.android.documentsui") && output.contains("PickActivity")
                if (!pickerResumed) android.os.SystemClock.sleep(100)
            }
            assertTrue("Browse must open the system DocumentsUI picker", pickerResumed)
        }
    }

    private fun provider(context: Context): WorkspaceDocumentsProvider {
        val info = context.packageManager.resolveContentProvider(
            context.packageName + ".workspaces",
            PackageManager.GET_META_DATA,
        ) ?: error("Workspace DocumentsProvider is not registered")
        return WorkspaceDocumentsProvider().apply {
            attachInfo(context, info)
            onCreate()
        }
    }

    private fun targetContext() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun assertDocumentNotFound(provider: WorkspaceDocumentsProvider, documentId: String) {
        try {
            provider.queryDocument(documentId, null).close()
            throw AssertionError("Expected the document ID to be rejected")
        } catch (_: FileNotFoundException) {
            // Malformed and out-of-workspace IDs must fail as missing documents.
        }
    }

    private fun deleteTestDirectory(context: Context, name: String) {
        val directory = File(LocalWorkspace.root(context), name)
        if (directory.exists() || Files.isSymbolicLink(directory.toPath())) {
            Files.walk(directory.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
            }
        }
    }

    private fun collectText(view: View, result: MutableList<String>) {
        if (view is TextView) result += view.text.toString()
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) collectText(view.getChildAt(index), result)
        }
    }

    private fun findButton(view: View, label: String): Button? {
        if (view is Button && view.text.toString() == label) return view
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) findButton(view.getChildAt(index), label)?.let { return it }
        return null
    }

    private fun encodedId(value: String) =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    private companion object {
        const val ROOT_DOCUMENT_ID = "root"
        val TEST_CONTENT = "private workspace content".toByteArray(Charsets.UTF_8)
    }
}
