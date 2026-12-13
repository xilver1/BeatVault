package com.beatvault.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.core.content.IntentCompat
import androidx.core.net.toUri

/** Which stick the user lets the app write to. Android remembers it, even unplugged. */
interface UsbAccess {
    fun remembered(): String?

    /** False if [picked] isn't the root of a removable drive, the only place a player looks in. */
    fun remember(picked: Uri): Boolean

    /** Where to open the picker: on the stick, if one is plugged in. */
    fun pickerStart(): Uri?
}

class SafUsbAccess(private val context: Context) : UsbAccess {

    override fun remembered(): String? = context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && it.isWritePermission }
        .maxByOrNull { it.persistedTime }?.uri?.toString()

    override fun remember(picked: Uri): Boolean {
        if (!isStickRoot(picked)) return false
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val resolver = context.contentResolver
        // Only the last one: they are limited, and one stick is in use at a time.
        resolver.persistedUriPermissions.filter { it.uri != picked }.forEach {
            runCatching { resolver.releasePersistableUriPermission(it.uri, flags) }
        }
        return runCatching { resolver.takePersistableUriPermission(picked, flags) }.isSuccess
    }

    override fun pickerStart(): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val volume = context.getSystemService(StorageManager::class.java).storageVolumes.firstOrNull { it.isRemovable }
        return volume?.createOpenDocumentTreeIntent()
            ?.let { IntentCompat.getParcelableExtra(it, DocumentsContract.EXTRA_INITIAL_URI, Uri::class.java) }
    }

    companion object {
        private const val STORAGE = "com.android.externalstorage.documents"

        /** Documents are called `{volume}:{path}`, with `primary` for the phone's own storage. */
        fun isStickRoot(tree: Uri): Boolean {
            if (tree.authority != STORAGE || !DocumentsContract.isTreeUri(tree)) return false
            val id = DocumentsContract.getTreeDocumentId(tree)
            return id.endsWith(":") && id != "primary:"
        }

        /** The volume's own name, `1A2B-3C4D`. */
        fun volumeOf(usb: String): String = DocumentsContract.getTreeDocumentId(usb.toUri()).removeSuffix(":")
    }
}
