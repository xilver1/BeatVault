package com.beatvault.engine.export

import com.beatvault.engine.export.ExportPlanner.UsbFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The stick, as far as an export is concerned. Paths are relative to its root,
 * with `/`. Every failure of the stick itself is a [UsbException], so it can be
 * told apart from one of the network.
 */
interface UsbFileSystem {
    /** Every file in the folders an export uses, leftovers of interrupted writes included. */
    suspend fun list(): Map<String, UsbFile>

    fun freeBytes(): Long

    /** Null if there is no such file. */
    fun open(path: String): InputStream?

    /**
     * Replaces [path] with what [content] writes, once it is safely on the stick.
     * If [content] throws, the file that was there stays.
     */
    fun write(path: String, content: (OutputStream) -> Unit): UsbFile

    /** Does nothing if there is no such file. */
    fun delete(path: String)
}

/** The stick can't be read or written: most likely, it is not there any more. */
open class UsbException(message: String, cause: Throwable? = null) : IOException(message, cause)

class UsbFullException(cause: Throwable? = null) : UsbException("the stick is full", cause)

fun UsbFileSystem.read(path: String): ByteArray? = open(path)?.use {
    try {
        it.readBytes()
    } catch (e: IOException) {
        throw e as? UsbException ?: UsbException("can't read $path", e)
    }
}
