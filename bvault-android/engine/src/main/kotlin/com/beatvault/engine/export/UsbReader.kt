package com.beatvault.engine.export

import com.beatvault.engine.export.UsbStateCodec.Decoded
import com.beatvault.engine.hash.ContentHash

/** What a stick has on it, before asking the server anything. */
sealed interface UsbContent {
    /** No music library of any kind. */
    data object Empty : UsbContent

    /** Exported by the app, and exactly as it left it. */
    data class Known(val state: UsbState) : UsbContent

    /**
     * It has a database that isn't the one [state] describes, or there is no state at
     * all. Players add the history of what was played to it, so this is not
     * strange; but it may also be from rekordbox. Only its content can tell.
     */
    class Unsure(val state: UsbState?, val pdb: ByteArray) : UsbContent

    /** A library this app can't read, and so must not replace. */
    data object Foreign : UsbContent

    /** Exported by a newer version of the app. */
    data object NewerApp : UsbContent
}

object UsbReader {
    private const val DEVICE_LIBRARY = "PIONEER/rekordbox/exportLibrary.db"

    fun read(usb: UsbFileSystem): UsbContent {
        val pdb = usb.read(UsbLayout.EXPORT_PDB)
        val pdbHash = pdb?.let { ContentHash.fullHash(it) }
        fun UsbState.describesPdb() = pdbHash != null && files[UsbLayout.EXPORT_PDB]?.hash == pdbHash

        // An export cut short at the very end: if its database got there, so did the rest.
        val pending = decode(usb, UsbLayout.STATE_PENDING)
        if (pending is Decoded.Ok && pending.state.describesPdb()) return UsbContent.Known(pending.state)

        val recorded = decode(usb, UsbLayout.STATE)
        if (recorded is Decoded.UnsupportedFormat) return UsbContent.NewerApp
        val state = (recorded as? Decoded.Ok)?.state
        return when {
            pdb == null && state != null -> UsbContent.Known(state) // deleted by hand: it will be written again
            pdb != null && state != null && state.describesPdb() -> UsbContent.Known(state)
            pdb != null -> UsbContent.Unsure(state, pdb)
            usb.open(DEVICE_LIBRARY)?.close() != null -> UsbContent.Foreign
            else -> UsbContent.Empty
        }
    }

    private fun decode(usb: UsbFileSystem, path: String): Decoded? =
        usb.read(path)?.let { UsbStateCodec.decode(it.decodeToString()) }
}
