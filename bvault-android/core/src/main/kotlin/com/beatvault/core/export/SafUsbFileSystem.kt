package com.beatvault.core.export

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.beatvault.engine.export.ExportPlanner.UsbFile
import com.beatvault.engine.export.UsbException
import com.beatvault.engine.export.UsbFileSystem
import com.beatvault.engine.export.UsbFullException
import com.beatvault.engine.export.UsbLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * A stick reached through the Storage Access Framework, the only way Android
 * lets an app write to one. [tree] is what the user picked: the stick's root.
 *
 * Every question to the provider costs a few milliseconds, so what is known
 * about the stick is kept from one to the next. Nothing else writes to it meanwhile.
 */
class SafUsbFileSystem(
    private val resolver: ContentResolver,
    private val tree: Uri,
    private val freeBytesAt: (FileDescriptor) -> Long = ::availableBytes,
) : UsbFileSystem {

    private sealed interface Node {
        val id: String
        val name: String
    }

    private class FileNode(override val id: String, override val name: String, val info: UsbFile, val canRename: Boolean) : Node

    private class DirNode(override val id: String, override val name: String) : Node {
        /** By name in lower case: that is how FAT tells files apart. Null until asked for. */
        @Volatile var children: ConcurrentHashMap<String, Node>? = null
    }

    @Volatile private var root = newRoot()

    private fun newRoot() = DirNode(DocumentsContract.getTreeDocumentId(tree), "")

    // ---- reading

    override suspend fun list(): Map<String, UsbFile> = withContext(Dispatchers.IO.limitedParallelism(READERS)) {
        root = newRoot()
        val found = LinkedHashMap<String, UsbFile>()
        var level = childrenOf(root).values.filterIsInstance<DirNode>()
            .mapNotNull { dir -> FOLDERS[dir.name.key()]?.let { it to dir } }
        // Each track has a folder of its own for its analyses: one at a time would take long.
        while (level.isNotEmpty()) {
            val read = level.map { (path, dir) -> async { path to childrenOf(dir).values } }.awaitAll()
            val next = mutableListOf<Pair<String, DirNode>>()
            for ((path, nodes) in read) for (node in nodes) {
                when (node) {
                    is FileNode -> found["$path/${node.name}"] = node.info
                    is DirNode -> next += "$path/${FOLDERS[node.name.key()] ?: node.name}" to node
                }
            }
            level = next
        }
        found
    }

    override fun open(path: String): InputStream? {
        val file = find(path) as? FileNode ?: return null
        return guarded("open $path") { resolver.openInputStream(uri(file.id)) } ?: throw UsbException("can't open $path")
    }

    override fun freeBytes(): Long {
        // There is no asking a provider; only the file system, through one of its files.
        remove(root, PROBE) // left behind if the stick was pulled out right here
        val probe = create(root, PROBE)
        try {
            return guarded("measure") { descriptor(probe.id, "r").use { freeBytesAt(it.fileDescriptor) } }
        } finally {
            remove(root, PROBE)
        }
    }

    // ---- writing

    override fun write(path: String, content: (OutputStream) -> Unit): UsbFile {
        val folder = folderFor(path.substringBeforeLast('/', ""))
        val name = path.substringAfterLast('/')
        val tmpName = name + UsbLayout.TMP_SUFFIX
        remove(folder, tmpName)
        val tmp = create(folder, tmpName)
        try {
            fill(tmp, content)
        } catch (e: Throwable) {
            runCatching { remove(folder, tmpName) }
            throw e
        }

        remove(folder, name)
        val renamed = if (tmp.canRename) {
            guarded("rename $path") { DocumentsContract.renameDocument(resolver, uri(tmp.id), name) }
        } else {
            null
        }
        val done = if (renamed != null) {
            childrenOf(folder).remove(tmpName.key())
            stat(DocumentsContract.getDocumentId(renamed))
        } else {
            // It can't rename. The temporary file goes last: while it is there, the other may be half written.
            val copy = create(folder, name)
            val source = guarded("open $path") { resolver.openInputStream(uri(tmp.id)) } ?: throw UsbException("can't reopen $path")
            source.use { input -> fill(copy) { output -> guarded("copy $path") { input.copyTo(output, COPY_BUFFER) } } }
            remove(folder, tmpName)
            stat(copy.id)
        }
        if (done !is FileNode || !done.name.equals(name, ignoreCase = true)) throw UsbException("$path was saved as ${done.name}")
        childrenOf(folder)[name.key()] = done
        return done.info
    }

    override fun delete(path: String) {
        val folder = find(path.substringBeforeLast('/', "")) as? DirNode ?: return
        remove(folder, path.substringAfterLast('/'))
    }

    private fun fill(file: Node, content: (OutputStream) -> Unit) {
        val output = ParcelFileDescriptor.AutoCloseOutputStream(guarded("open ${file.name}") { descriptor(file.id, "w") })
        output.use {
            // What [content] throws by itself goes through untouched: it isn't about the stick.
            content(StickOutput(output))
            // Otherwise it might still be in the phone when the stick is pulled out.
            guarded("sync ${file.name}") { output.fd.sync() }
        }
    }

    private inner class StickOutput(private val inner: FileOutputStream) : OutputStream() {
        override fun write(b: Int) = guarded("write") { inner.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = guarded("write") { inner.write(b, off, len) }
    }

    // ---- the provider

    private fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun descriptor(id: String, mode: String): ParcelFileDescriptor =
        resolver.openFileDescriptor(uri(id), mode) ?: throw UsbException("no descriptor")

    private fun find(path: String): Node? {
        var node: Node = root
        for (name in path.split('/').filter { it.isNotEmpty() }) {
            node = childrenOf(node as? DirNode ?: return null)[name.key()] ?: return null
        }
        return node
    }

    private fun folderFor(path: String): DirNode =
        path.split('/').filter { it.isNotEmpty() }.fold(root) { parent, name ->
            val siblings = childrenOf(parent)
            siblings[name.key()]?.let { return@fold it as? DirNode ?: throw UsbException("$name is not a folder") }
            val created = guarded("create $path") {
                DocumentsContract.createDocument(resolver, uri(parent.id), Document.MIME_TYPE_DIR, name)
            } ?: throw UsbException("can't create $path")
            DirNode(DocumentsContract.getDocumentId(created), name).also {
                it.children = ConcurrentHashMap()
                siblings[name.key()] = it
            }
        }

    private fun create(folder: DirNode, name: String): FileNode {
        // This type is the one that makes providers keep the extension as it is.
        val created = guarded("create $name") {
            DocumentsContract.createDocument(resolver, uri(folder.id), "application/octet-stream", name)
        } ?: throw UsbException("can't create $name")
        val node = stat(DocumentsContract.getDocumentId(created)) as? FileNode ?: throw UsbException("$name is a folder")
        childrenOf(folder)[name.key()] = node
        return node
    }

    private fun remove(folder: DirNode, name: String) {
        val siblings = childrenOf(folder)
        val node = siblings[name.key()] ?: return
        val gone = guarded("delete $name") { DocumentsContract.deleteDocument(resolver, uri(node.id)) }
        if (!gone) throw UsbException("can't delete $name")
        siblings.remove(name.key())
    }

    private fun stat(id: String): Node = query(uri(id)).singleOrNull() ?: throw UsbException("$id is gone")

    private fun childrenOf(dir: DirNode): ConcurrentHashMap<String, Node> = dir.children
        ?: query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir.id))
            .associateByTo(ConcurrentHashMap()) { it.name.key() }
            .also { dir.children = it }

    private fun query(uri: Uri): List<Node> = guarded("query") {
        val cursor = resolver.query(uri, COLUMNS, null, null) ?: throw UsbException("no answer")
        cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val (id, name) = it.getString(0) to it.getString(1)
                    val folder = it.getString(2) == Document.MIME_TYPE_DIR
                    val info = UsbFile(it.getLong(3), if (it.isNull(4)) null else it.getLong(4))
                    val canRename = it.getInt(5) and Document.FLAG_SUPPORTS_RENAME != 0
                    add(if (folder) DirNode(id, name) else FileNode(id, name, info, canRename))
                }
            }
        }
    }

    /** Providers answer for a missing stick with all sorts of exceptions. */
    private inline fun <T> guarded(what: String, block: () -> T): T = try {
        block()
    } catch (e: UsbException) {
        throw e
    } catch (e: IOException) {
        throw failure(what, e)
    } catch (e: RuntimeException) {
        throw failure(what, e)
    } catch (e: ErrnoException) {
        throw failure(what, e)
    }

    private fun failure(what: String, e: Exception): UsbException {
        val full = generateSequence<Throwable>(e) { it.cause }.any { it is ErrnoException && it.errno == OsConstants.ENOSPC }
        return if (full) UsbFullException(e) else UsbException("can't $what", e)
    }

    private companion object {
        const val READERS = 4
        const val COPY_BUFFER = 256 * 1024
        const val PROBE = "bvault" + UsbLayout.TMP_SUFFIX
        val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
        )

        /** The folders of an export as it spells them, whatever the case they have on the stick. */
        val FOLDERS = listOf("Contents", "PIONEER", "USBANLZ", "rekordbox", "DeviceLibBackup", "BVAULT").associateBy { it.key() }

        fun String.key() = lowercase(Locale.ROOT)
    }
}

private fun availableBytes(file: FileDescriptor): Long = Os.fstatvfs(file).let { it.f_bavail * it.f_frsize }
