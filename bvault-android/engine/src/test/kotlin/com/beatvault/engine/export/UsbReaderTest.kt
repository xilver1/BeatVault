package com.beatvault.engine.export

import com.beatvault.engine.export.ExportPlanner.UsbFile
import com.beatvault.engine.hash.ContentHash
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.OutputStream

/** Milestone M8: whose library is on the stick. Getting it wrong would erase it. */
class UsbReaderTest {

    private val old = "old database".encodeToByteArray()
    private val new = "new database".encodeToByteArray()

    private fun recorded(pdb: ByteArray, version: String) = state(
        listOf(UsbPlaylist(name = version, hashes = listOf(h(1)))),
        files = mapOf(UsbLayout.EXPORT_PDB to FileRecord(pdb.size.toLong(), ContentHash.fullHash(pdb))),
    )

    private val oldState = recorded(old, "old")
    private val newState = recorded(new, "new")

    private fun read(vararg files: Pair<String, Any>): UsbContent {
        val content = files.toMap().mapValues { (_, v) ->
            when (v) {
                is UsbState -> UsbStateCodec.encode(v).encodeToByteArray()
                is String -> v.encodeToByteArray()
                else -> v as ByteArray
            }
        }
        return UsbReader.read(object : UsbFileSystem {
            override suspend fun list() = emptyMap<String, UsbFile>()
            override fun freeBytes() = 0L
            override fun open(path: String) = content[path]?.inputStream()
            override fun write(path: String, content: (OutputStream) -> Unit) = error("reading must not write")
            override fun delete(path: String) = error("reading must not delete")
        })
    }

    @Test
    fun aStickWithoutMusicIsEmpty() = assertEquals(UsbContent.Empty, read())

    @Test
    fun ourOwnExportIsRecognised() =
        assertEquals(UsbContent.Known(oldState), read(UsbLayout.STATE to oldState, UsbLayout.EXPORT_PDB to old))

    @Test
    fun anExportCutShortCountsOnlyIfItsDatabaseGotThere() {
        assertEquals(
            UsbContent.Known(newState),
            read(UsbLayout.STATE to oldState, UsbLayout.STATE_PENDING to newState, UsbLayout.EXPORT_PDB to new),
        )
        assertEquals(
            UsbContent.Known(oldState),
            read(UsbLayout.STATE to oldState, UsbLayout.STATE_PENDING to newState, UsbLayout.EXPORT_PDB to old),
        )
        assertEquals(UsbContent.Empty, read(UsbLayout.STATE_PENDING to newState))
    }

    @Test
    fun aDatabaseWeDidNotWriteHasToBeLookedInto() {
        val played = read(UsbLayout.STATE to oldState, UsbLayout.EXPORT_PDB to new) as UsbContent.Unsure
        assertEquals(oldState, played.state)
        assertArrayEquals(new, played.pdb)

        assertNull((read(UsbLayout.EXPORT_PDB to new) as UsbContent.Unsure).state)
        assertNull((read(UsbLayout.STATE to "{broken", UsbLayout.EXPORT_PDB to new) as UsbContent.Unsure).state)
    }

    @Test
    fun aLibraryOnlyForNewPlayersIsSomebodyElses() =
        assertEquals(UsbContent.Foreign, read("PIONEER/rekordbox/exportLibrary.db" to new))

    @Test
    fun aNewerAppIsNotSecondGuessed() =
        assertEquals(UsbContent.NewerApp, read(UsbLayout.STATE to """{"format": 2}""", UsbLayout.EXPORT_PDB to old))
}
