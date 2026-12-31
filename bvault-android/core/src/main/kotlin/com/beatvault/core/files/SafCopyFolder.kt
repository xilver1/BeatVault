package com.beatvault.core.files

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/** A folder the user picked with Android's own picker, or one inside it. */
class SafCopyFolder private constructor(
    private val resolver: ContentResolver,
    private val tree: Uri,
    private val id: String,
) : CopyFolder {

    private class Entry(val id: String, val folder: Boolean, val size: Long?)

    /** Its contents, read once: in a big folder, asking for each name would be slow. */
    private val entries: MutableMap<String, Entry> by lazy { read() }

    override fun folder(name: String): CopyFolder {
        val found = entries[name.key()]
        val folderId = when {
            found?.folder == true -> found.id
            else -> {
                val made = guarded("make $name") {
                    DocumentsContract.createDocument(resolver, uri(id), Document.MIME_TYPE_DIR, name)
                } ?: throw FolderGoneException("can't make $name")
                DocumentsContract.getDocumentId(made).also { entries[name.key()] = Entry(it, true, null) }
            }
        }
        return SafCopyFolder(resolver, tree, folderId)
    }

    override fun sizeOf(name: String): Long? = entries[name.key()]?.takeIf { !it.folder }?.let { it.size ?: -1 }

    override fun write(name: String, from: InputStream) {
        // This type is the one that makes providers keep the name as it is, extension and all.
        val made = guarded("create $name") {
            DocumentsContract.createDocument(resolver, uri(id), "application/octet-stream", name)
        } ?: throw FolderGoneException("can't create $name")
        val fileId = DocumentsContract.getDocumentId(made)
        entries[name.key()] = Entry(fileId, false, null)
        val descriptor = guarded("open $name") { resolver.openFileDescriptor(made, "w") } ?: throw FolderGoneException("can't open $name")
        var size = 0L
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { out ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                // Reading is the server's; a failure there is a plain IOException.
                val read = from.read(buffer)
                if (read < 0) break
                guarded("write $name") { out.write(buffer, 0, read) }
                size += read
            }
            guarded("sync $name") { out.fd.sync() }
        }
        entries[name.key()] = Entry(fileId, false, size)
    }

    override fun delete(name: String) {
        val entry = entries[name.key()] ?: return
        guarded("delete $name") { DocumentsContract.deleteDocument(resolver, uri(entry.id)) }
        entries.remove(name.key())
    }

    private fun read(): MutableMap<String, Entry> = guarded("list") {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cursor = resolver.query(children, COLUMNS, null, null, null) ?: throw FolderGoneException("no answer")
        cursor.use {
            buildMap {
                while (it.moveToNext()) {
                    val folder = it.getString(2) == Document.MIME_TYPE_DIR
                    put(it.getString(1).key(), Entry(it.getString(0), folder, if (it.isNull(3)) null else it.getLong(3)))
                }
            }.toMutableMap()
        }
    }

    private fun uri(of: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, of)

    /** Providers say a folder is gone, full or no longer allowed with all sorts of exceptions. */
    private inline fun <T> guarded(what: String, block: () -> T): T = try {
        block()
    } catch (e: FolderGoneException) {
        throw e
    } catch (e: IOException) {
        throw FolderGoneException("can't $what", e)
    } catch (e: RuntimeException) {
        throw FolderGoneException("can't $what", e)
    }

    companion object {
        private const val BUFFER = 256 * 1024
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
        )

        private fun String.key() = lowercase(Locale.ROOT)

        /** The folder the user picked. A [FolderGoneException] if it can't be used any more. */
        fun at(resolver: ContentResolver, tree: Uri): CopyFolder {
            val id = try {
                DocumentsContract.getTreeDocumentId(tree)
            } catch (e: IllegalArgumentException) {
                throw FolderGoneException("not a folder", e)
            }
            return SafCopyFolder(resolver, tree, id).also {
                try {
                    it.entries
                } catch (e: FileNotFoundException) {
                    throw FolderGoneException("gone", e)
                }
            }
        }

        /** Its name, as the picker showed it; null if it can't be read. */
        fun nameOf(resolver: ContentResolver, tree: Uri): String? = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            resolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
