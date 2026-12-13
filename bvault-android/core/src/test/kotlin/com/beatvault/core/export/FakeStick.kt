package com.beatvault.core.export

import android.content.ContentResolver
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Robolectric
import java.io.File
import java.io.FileNotFoundException

/** A stick behind a real DocumentsProvider, kept in a folder of this PC. */
class FakeStick : DocumentsProvider() {
    lateinit var folder: File
    var canRename = true

    /** Writes it still takes before somebody pulls it out. */
    var writesLeft = Int.MAX_VALUE
    var unplugged = false

    val files: Map<String, ByteArray>
        get() = folder.walk().filter { it.isFile }.associate { it.relativeTo(folder).invariantSeparatorsPath to it.readBytes() }

    val resolver: ContentResolver get() = ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver
    val tree: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT)

    private fun file(id: String): File {
        check(!unplugged) { "Unknown volume" } // what Android's own provider throws is no better
        return if (id == ROOT) folder else folder.resolve(id.removePrefix(ROOT))
    }

    private fun id(file: File) = ROOT + file.relativeTo(folder).invariantSeparatorsPath

    private fun change() {
        if (--writesLeft < 0) unplugged = true
        check(!unplugged) { "Unknown volume" }
    }

    override fun onCreate() = true
    override fun queryRoots(projection: Array<out String>?): Cursor = throw SecurityException("only for the system")

    override fun queryDocument(id: String, projection: Array<out String>?): Cursor = cursor(listOf(file(id)))

    override fun queryChildDocuments(id: String, projection: Array<out String>?, order: String?): Cursor =
        cursor(file(id).listFiles()?.toList() ?: throw FileNotFoundException(id))

    private fun cursor(files: List<File>) = MatrixCursor(
        arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        ),
    ).apply {
        for (f in files) {
            if (!f.exists()) throw FileNotFoundException(f.path)
            val type = if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
            addRow(arrayOf(id(f), f.name, type, f.length(), f.lastModified(), if (canRename) Document.FLAG_SUPPORTS_RENAME else 0))
        }
    }

    override fun createDocument(parent: String, type: String, name: String): String {
        change()
        val file = file(parent).resolve(name)
        check(!file.exists()) { "Android would have called it '$name (1)'" }
        if (type == Document.MIME_TYPE_DIR) file.mkdir() else file.createNewFile()
        return id(file)
    }

    override fun renameDocument(id: String, name: String): String {
        if (!canRename) throw UnsupportedOperationException()
        change()
        val to = file(id).resolveSibling(name)
        check(!to.exists()) { "Android would have called it '$name (1)'" }
        check(file(id).renameTo(to))
        return id(to)
    }

    override fun deleteDocument(id: String) {
        change()
        check(file(id).deleteRecursively())
    }

    override fun isChildDocument(parent: String, id: String) = id.startsWith(parent)

    override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if ('w' in mode) change()
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))
    }

    companion object {
        private const val AUTHORITY = "com.beatvault.test.stick"
        private const val ROOT = "1A2B-3C4D:"

        fun plugIn(folder: File): FakeStick {
            val info = ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            }
            return Robolectric.buildContentProvider(FakeStick::class.java).create(info).get().also { it.folder = folder }
        }
    }
}
