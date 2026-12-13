package com.beatvault.core.export

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.engine.export.UsbException
import com.beatvault.engine.export.UsbLayout
import com.beatvault.engine.export.read
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/** Milestone M8: the stick through the Storage Access Framework. */
@RunWith(AndroidJUnit4::class)
class SafUsbFileSystemTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var stick: FakeStick
    private lateinit var usb: SafUsbFileSystem

    private val path = "PIONEER/USBANLZ/P000/00000001/ANLZ0000.DAT"
    private val old = ByteArray(300_000) { 1 }
    private val new = ByteArray(500_000) { 2 }

    @Before
    fun plugIn() {
        stick = FakeStick.plugIn(tmp.newFolder())
        usb = SafUsbFileSystem(stick.resolver, stick.tree, freeBytesAt = { 123_456 })
    }

    @Test
    fun writesCreatingTheFoldersAndReplacesWhatWasThere() {
        for (rename in listOf(true, false)) {
            stick.canRename = rename
            for (bytes in listOf(old, new)) {
                val written = usb.write(path) { it.write(bytes) }
                assertEquals(bytes.size.toLong(), written.size)
                assertEquals("nothing else is left", setOf(path), stick.files.keys)
                assertArrayEquals(bytes, stick.files[path])
                assertArrayEquals(bytes, usb.read(path))
            }
        }
    }

    @Test
    fun ifTheContentFailsTheOldFileStays() {
        usb.write(path) { it.write(old) }
        val failure = assertThrows(IOException::class.java) {
            usb.write(path) {
                it.write(new, 0, 1_000)
                throw IOException("network")
            }
        }
        assertEquals("the failure is told as it was", "network", failure.message)
        assertEquals(setOf(path), stick.files.keys)
        assertArrayEquals(old, stick.files[path])
    }

    @Test
    fun whereverItIsPulledOutNoFileIsTakenForWhole() = runBlocking {
        for (rename in listOf(true, false)) for (writes in 0..6) {
            stick.canRename = rename
            stick.folder = tmp.newFolder()
            plugAgain()
            usb.write(path) { it.write(old) }
            stick.writesLeft = writes
            val result = runCatching { usb.write(path) { it.write(new) } }
            plugAgain()
            if (result.isSuccess) continue
            assertTrue("$writes: ${result.exceptionOrNull()}", result.exceptionOrNull() is UsbException)

            // Either a whole file or nothing; a half written one only with its temporary still next to it.
            val bytes = stick.files[path]
            val whole = bytes == null || bytes.contentEquals(old) || bytes.contentEquals(new)
            assertTrue("rename=$rename writes=$writes", whole || path + UsbLayout.TMP_SUFFIX in stick.files)
            // And the listing shows the leftovers, so the next plan cleans them.
            assertEquals(stick.files.keys, usb.list().keys)
        }
    }

    private fun plugAgain() {
        stick.unplugged = false
        stick.writesLeft = Int.MAX_VALUE
        usb = SafUsbFileSystem(stick.resolver, stick.tree, freeBytesAt = { 123_456 })
    }

    @Test
    fun listsOnlyTheFoldersOfAnExportWhateverTheirCase() = runBlocking {
        fun put(path: String) = File(stick.folder, path).run {
            parentFile!!.mkdirs()
            writeText("hello")
        }
        put("contents/ab.mp3")
        put("PIONEER/rekordbox/export.pdb")
        put("DCIM/photo.jpg")
        put("notes.txt")
        val listing = usb.list()
        assertEquals(setOf("Contents/ab.mp3", "PIONEER/rekordbox/export.pdb"), listing.keys)
        assertEquals(5, listing.getValue("Contents/ab.mp3").size)

        // Nor is a second folder created that FAT would refuse.
        usb.write("Contents/cd.mp3") { it.write(old) }
        assertTrue("contents/cd.mp3" in stick.files)
        usb.delete("Contents/AB.mp3")
        assertNull(stick.files["contents/ab.mp3"])
        usb.delete("Contents/nothing.mp3")
    }

    @Test
    fun measuringTheSpaceLeavesNoTrace() {
        assertEquals(123_456, usb.freeBytes())
        assertTrue(stick.files.isEmpty())
    }

    @Test
    fun aMissingStickIsAlwaysTheSameProblem() {
        usb.write(path) { it.write(old) }
        stick.unplugged = true
        val again = SafUsbFileSystem(stick.resolver, stick.tree)
        for (action in listOf<() -> Unit>({ runBlocking { again.list() } }, { again.read(path) }, { again.freeBytes() }, { again.write(path) {} }, { usb.delete(path) })) {
            assertThrows(UsbException::class.java) { action() }
        }
    }
}
