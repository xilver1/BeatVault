package com.beatvault.engine.export

import com.beatvault.engine.export.ExportPlanner.Kind
import com.beatvault.engine.export.ExportPlanner.UsbFile
import com.beatvault.engine.hash.ContentHash
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections

/** Milestone M8: carrying out a plan, with everything that can go wrong on the way. */
class UsbTransferTest {

    /** A stick in memory. */
    private class FakeUsb : UsbFileSystem {
        val files = sortedMapOf<String, ByteArray>()
        val log = mutableListOf<String>()
        var clock = 1_000L
        val times = HashMap<String, Long>()
        private var bytesLeft = Long.MAX_VALUE

        override suspend fun list() = files.mapValues { (path, bytes) -> UsbFile(bytes.size.toLong(), times[path]) }
        override fun freeBytes() = 1_000_000_000L
        override fun open(path: String): InputStream? = files[path]?.inputStream()

        override fun write(path: String, content: (OutputStream) -> Unit): UsbFile {
            val bytes = ByteArrayOutputStream()
            content(object : OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    bytesLeft -= len
                    if (bytesLeft < 0) throw UsbException("unplugged")
                    bytes.write(b, off, len)
                }
            })
            files[path] = bytes.toByteArray()
            times[path] = clock++
            log += path
            return UsbFile(bytes.size().toLong(), times[path])
        }

        override fun delete(path: String) {
            files.remove(path)
            log += "-$path"
        }

        fun unplugAfter(bytes: Long) {
            bytesLeft = bytes
        }

        fun plugBackIn() = unplugAfter(Long.MAX_VALUE)
    }

    private class FakeServer(val files: Map<String, ByteArray>) : ExportSource {
        val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
        var answer: (String, Int) -> InputStream? = { _, _ -> null }

        override suspend fun open(path: String): InputStream {
            val nth = requests.count { it == path }
            requests += path
            return answer(path, nth) ?: files.getValue(path).inputStream()
        }
    }

    private val usb = FakeUsb()

    private fun bytes(seed: Int, size: Int) = ByteArray(size) { (it * 31 + seed).toByte() }

    /** An export with [tracks], as the server would render it; [version] changes its databases. */
    private fun export(vararg tracks: Int, version: Int = 0): Map<String, ByteArray> = buildMap {
        for (t in tracks) {
            val audio = bytes(t, 1_500_000 + t)
            put("Contents/${ContentHash.ofBytes(audio)}.mp3", audio)
            for (ext in listOf("DAT", "EXT", "2EX")) {
                put("PIONEER/USBANLZ/P000/%08X/ANLZ0000.$ext".format(t), bytes(t + ext.hashCode(), 3_000))
            }
        }
        put("PIONEER/rekordbox/exportLibrary.db", bytes(version, 40_960))
        put("PIONEER/DeviceLibBackup/rbDevLibBaInfo_$version.json", bytes(version, 60))
        put(UsbLayout.EXPORT_PDB, bytes(version + 100, 8_192))
    }

    private fun manifest(files: Map<String, ByteArray>) = Manifest(
        files.map { (path, bytes) ->
            val source = if (path.startsWith(UsbLayout.CONTENTS)) Source.Raw(ContentHash.ofBytes(bytes))
            else Source.Staging(ContentHash.fullHash(bytes))
            ManifestEntry(path, bytes.size.toLong(), source)
        },
    )

    private val verifier = object : ExportPlanner.FileVerifier {
        override fun sampleHash(path: String) = usb.files[path]?.let(ContentHash::ofBytes)
        override fun fullHash(path: String) = usb.files[path]?.let { ContentHash.fullHash(it) }
    }

    private suspend fun transfer(
        server: FakeServer,
        options: ExportPlanner.Options = ExportPlanner.Options(),
        onProgress: (UsbTransfer.Progress) -> Unit = {},
    ): UsbTransfer.Result {
        val previous = (UsbReader.read(usb) as? UsbContent.Known)?.state
        val listing = usb.list()
        val plan = ExportPlanner.plan(manifest(server.files), listing, previous, usb.freeBytes(), verifier, options)
        return UsbTransfer(usb, server).run(plan, listing, previous, { state(emptyList(), files = it) }, onProgress)
    }

    private fun assertHolds(files: Map<String, ByteArray>) {
        for ((path, bytes) in files) assertArrayEquals(path, bytes, usb.files[path])
        assertEquals("only the export and its state", files.keys + UsbLayout.STATE, usb.files.keys.toSet())
    }

    private val ok = UsbTransfer.Result(emptyList())

    @Test
    fun anEmptyStickEndsUpWithTheWholeExport() = runTest {
        val files = export(1, 2)
        var last: UsbTransfer.Progress? = null
        assertEquals(ok, transfer(FakeServer(files)) { last = it })
        assertHolds(files)
        val total = files.values.sumOf { it.size.toLong() }
        assertEquals(UsbTransfer.Progress(total, total, files.size, files.size), last)
        assertTrue(UsbReader.read(usb) is UsbContent.Known)
    }

    @Test
    fun theDatabaseIsReplacedAfterEverythingItMentions() = runTest {
        transfer(FakeServer(export(1)))
        val pdb = usb.log.indexOf(UsbLayout.EXPORT_PDB)
        assertEquals(UsbLayout.STATE_PENDING, usb.log[pdb - 1])
        assertEquals(listOf(UsbLayout.STATE, "-" + UsbLayout.STATE_PENDING), usb.log.drop(pdb + 1))
    }

    @Test
    fun exportingAgainOnlyWritesWhatChanged() = runTest {
        transfer(FakeServer(export(1, 2)))
        usb.log.clear()
        val next = FakeServer(export(1, 2, 3, version = 1))
        assertEquals(ok, transfer(next))
        assertHolds(next.files)
        assertTrue("known tracks are left alone", next.requests.none { "/00000001/" in it || "/00000002/" in it })
        assertEquals(1, next.requests.count { it.startsWith(UsbLayout.CONTENTS) })
        assertTrue("the old backup goes", "-PIONEER/DeviceLibBackup/rbDevLibBaInfo_0.json" in usb.log)
    }

    @Test
    fun whereverItIsUnpluggedTheOldLibraryWorksAndItCanBeResumed() = runTest {
        val old = export(1)
        val new = export(1, 2, version = 1)
        // At many points along the way, including inside the databases and the states.
        for (cut in listOf(1L, 700_000, 1_500_100, 1_504_000, 1_511_000, 1_520_000, 1_551_950, 1_552_300, 1_556_000, 1_561_000)) {
            usb.files.clear()
            usb.times.clear()
            usb.plugBackIn()
            transfer(FakeServer(old))
            usb.unplugAfter(cut)
            val failure = runCatching { transfer(FakeServer(new)) }.exceptionOrNull()
            assertTrue("cut at $cut: $failure", failure is UsbException)

            val pdb = usb.files[UsbLayout.EXPORT_PDB]
            if (pdb.contentEquals(old.getValue(UsbLayout.EXPORT_PDB))) {
                for ((path, bytes) in old) {
                    if (path.startsWith(UsbLayout.CONTENTS) || path.startsWith(UsbLayout.ANLZ)) {
                        assertArrayEquals("cut at $cut: $path", bytes, usb.files[path])
                    }
                }
            } else {
                for ((path, bytes) in new) assertArrayEquals("cut at $cut: $path", bytes, usb.files[path])
            }

            usb.plugBackIn()
            assertEquals(ok, transfer(FakeServer(new)))
            assertHolds(new)
        }
    }

    @Test
    fun aFileDamagedOnTheWayIsAskedForAgain() = runTest {
        val files = export(1)
        val server = FakeServer(files)
        server.answer = { path, nth -> if (nth < 2) bytes(99, files.getValue(path).size).inputStream() else null }
        assertEquals(ok, transfer(server))
        assertHolds(files)
    }

    @Test
    fun withAFileMissingTheLibraryIsNotReplaced() = runTest {
        val old = export(1)
        transfer(FakeServer(old))
        val new = export(1, 2, version = 1)
        val song = new.keys.first { it.startsWith(UsbLayout.CONTENTS) && it !in old }
        val server = FakeServer(new)
        server.answer = { path, _ -> if (path == song) throw FileRefusedException("404") else null }

        assertEquals(UsbTransfer.Result(listOf(song)), transfer(server))
        assertEquals(3, server.requests.count { it == song })
        assertNull(usb.files[song])
        assertArrayEquals(old.getValue(UsbLayout.EXPORT_PDB), usb.files[UsbLayout.EXPORT_PDB])

        // The rest is there, so a retry only brings what was missing.
        val retry = FakeServer(new)
        assertEquals(ok, transfer(retry))
        assertHolds(new)
        assertEquals(1, retry.requests.count { it.startsWith(UsbLayout.CONTENTS) })
    }

    @Test
    fun aRefusedDatabaseLeavesEverythingAsItWas() = runTest {
        val old = export(1)
        transfer(FakeServer(old))
        val server = FakeServer(export(1, version = 1))
        server.answer = { path, _ -> if (path == UsbLayout.EXPORT_PDB) throw FileRefusedException("500") else null }
        assertEquals(UsbTransfer.Result(listOf(UsbLayout.EXPORT_PDB)), transfer(server))
        assertArrayEquals(old.getValue(UsbLayout.EXPORT_PDB), usb.files[UsbLayout.EXPORT_PDB])
        assertFalse(UsbLayout.STATE_PENDING in usb.files)
    }

    @Test
    fun losingTheConnectionStopsItInsteadOfSkippingFiles() = runTest {
        val server = FakeServer(export(1, 2))
        server.answer = { path, _ -> if (path.startsWith(UsbLayout.CONTENTS)) throw IOException("offline") else null }
        val failure = runCatching { transfer(server) }.exceptionOrNull()
        assertEquals("offline", failure?.message)
        assertTrue(usb.files.isEmpty())
    }

    @Test
    fun aShortBlipIsSurvived() = runTest {
        val files = export(1)
        val server = FakeServer(files)
        server.answer = { path, nth ->
            if (nth == 0) object : InputStream() {
                private val inner = files.getValue(path).inputStream()
                private var left = 2_000
                override fun read(): Int = if (left-- > 0) inner.read() else throw IOException("reset")
            } else null
        }
        var last: UsbTransfer.Progress? = null
        assertEquals(ok, transfer(server) { last = it })
        assertHolds(files)
        assertEquals("bytes of failed attempts don't count", last!!.bytesTotal, last.bytesDone)
    }

    @Test
    fun aCueSavedOnAPlayerSurvivesAndIsNoticedEveryTime() = runTest {
        transfer(FakeServer(export(1)))
        val path = "PIONEER/USBANLZ/P000/00000001/ANLZ0000.DAT"
        val withCue = usb.files.getValue(path) + bytes(5, 40)
        usb.files[path] = withCue
        repeat(2) { version ->
            assertEquals(ok, transfer(FakeServer(export(1, version = version + 1))))
            assertArrayEquals(withCue, usb.files[path])
        }
        val files = export(1, version = 3)
        assertEquals(ok, transfer(FakeServer(files), ExportPlanner.Options(overwriteChangedOutside = true)))
        assertHolds(files)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cancellingStopsIt() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val files = export(1, 2)
        val server = ExportSource { path ->
            if (path.startsWith(UsbLayout.CONTENTS)) gate.await()
            files.getValue(path).inputStream()
        }
        val plan = ExportPlanner.plan(manifest(files), emptyMap(), null, 1_000_000_000, verifier)
        val running = async { UsbTransfer(usb, server).run(plan, emptyMap(), null, { state(emptyList(), files = it) }) }
        runCurrent()
        running.cancel()
        runCurrent()
        assertTrue(running.isCancelled)
        assertTrue(usb.files.isEmpty())
        assertEquals(Kind.Add, plan.steps.first().kind)
    }
}
