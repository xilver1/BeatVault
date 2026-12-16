package com.beatvault.engine.export

import com.beatvault.engine.export.ExportPlanner.Kind
import com.beatvault.engine.export.ExportPlanner.Reason
import com.beatvault.engine.export.ExportPlanner.UsbFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone M6 — planning rules of technical design §10.5 and write order of §10.6. */
class ExportPlannerTest {

    private val pdb = ManifestEntry(UsbLayout.EXPORT_PDB, 8192, Source.Staging("00000000000000a1"))
    private val lib = ManifestEntry("PIONEER/rekordbox/exportLibrary.db", 40960, Source.Staging("00000000000000a2"))
    private val anlz = ManifestEntry("PIONEER/USBANLZ/P000/00000001/ANLZ0000.DAT", 3000, Source.Staging("00000000000000a3"))
    private val song = ManifestEntry("Contents/${h(1)}.mp3", 9_000_000, Source.Raw(h(1)))
    private val song2 = ManifestEntry("Contents/${h(2)}.flac", 30_000_000, Source.Raw(h(2)))
    private val manifest = Manifest(listOf(pdb, lib, anlz, song, song2))

    /** Verifier backed by a map; records every read so tests can assert "not read". */
    private class Fake(val sample: Map<String, String> = emptyMap(), val full: Map<String, String> = emptyMap()) :
        ExportPlanner.FileVerifier {
        val reads = mutableListOf<String>()
        override fun sampleHash(path: String) = sample[path].also { reads += path }
        override fun fullHash(path: String) = full[path].also { reads += path }
    }

    private val upToDate: Map<String, UsbFile> = manifest.entries.associate { it.usbPath to UsbFile(it.size, 0) }
    private val matchingHashes = manifest.entries.mapNotNull { e ->
        (e.source as? Source.Staging)?.hash?.let { e.usbPath to it }
    }.toMap()

    private fun plan(
        listing: Map<String, UsbFile>,
        verifier: Fake = Fake(full = matchingHashes),
        state: UsbState? = null,
        free: Long = 1_000_000_000,
        options: ExportPlanner.Options = ExportPlanner.Options(),
        m: Manifest = manifest,
    ) = ExportPlanner.plan(m, listing, state, free, verifier, options)

    private fun ExportPlanner.Plan.step(path: String) = steps.single { it.path == path }

    @Test
    fun emptyStickAddsEverything() {
        val p = plan(emptyMap())
        assertTrue(p.steps.all { it.kind == Kind.Add })
        assertEquals(manifest.entries.sumOf { it.size }, p.bytesToWrite)
    }

    @Test
    fun upToDateStickSkipsEverything() {
        val p = plan(upToDate)
        assertTrue(p.steps.all { it.kind == Kind.Skip })
        assertEquals(0, p.bytesToWrite)
        assertEquals(0, p.bytesRequired)
    }

    @Test
    fun audioWithSameSizeIsSkippedWithoutReadingIt() {
        val fake = Fake(full = matchingHashes)
        val p = plan(upToDate, fake)
        assertEquals(Reason.SameName, p.step(song.usbPath).reason)
        assertFalse(song.usbPath in fake.reads)
    }

    @Test
    fun deepVerifyReadsAudioAndRewritesCorruptCopies() {
        val fake = Fake(sample = mapOf(song.usbPath to h(1), song2.usbPath to "ffffffffffffffff"), full = matchingHashes)
        val p = plan(upToDate, fake, options = ExportPlanner.Options(deepVerifyAudio = true))
        assertEquals(Reason.VerifiedHash, p.step(song.usbPath).reason)
        assertEquals(Kind.Rewrite, p.step(song2.usbPath).kind)
        assertEquals(Reason.ContentDiffers, p.step(song2.usbPath).reason)
    }

    @Test
    fun pdbWithSameSizeButDifferentContentIsRewritten() {
        // Regression for the CLI bug (design §19.1): size alone must not skip a rendered file.
        val fake = Fake(full = matchingHashes + (pdb.usbPath to "00000000000000ff"))
        val p = plan(upToDate, fake)
        assertEquals(Kind.Rewrite, p.step(pdb.usbPath).kind)
        assertEquals(Reason.ContentDiffers, p.step(pdb.usbPath).reason)
    }

    @Test
    fun renderedFileWithoutServerHashIsAlwaysRewritten() {
        val legacy = pdb.copy(source = Source.Staging(null))
        val p = plan(upToDate, m = Manifest(listOf(legacy)))
        assertEquals(Reason.NoServerHash, p.step(legacy.usbPath).reason)
    }

    @Test
    fun renderedFileRecordedInStateIsSkippedWithoutReading() {
        val st = state(emptyList(), files = mapOf(anlz.usbPath to FileRecord(anlz.size, "00000000000000a3", 60_000)))
        val fake = Fake(full = matchingHashes)
        val listing = upToDate + (anlz.usbPath to UsbFile(anlz.size, 60_000))
        val p = plan(listing, fake, state = st)
        assertEquals(Reason.RecordedInState, p.step(anlz.usbPath).reason)
        assertFalse(anlz.usbPath in fake.reads)
    }

    @Test
    fun recordedFileWithAnotherTimeIsReadAgain() {
        val st = state(emptyList(), files = mapOf(anlz.usbPath to FileRecord(anlz.size, "00000000000000a3", 60_000)))
        // Also an earlier one: players without a clock write whatever they have.
        for (modified in listOf(0L, 90_000L)) {
            val fake = Fake(full = matchingHashes)
            val p = plan(upToDate + (anlz.usbPath to UsbFile(anlz.size, modified)), fake, state = st)
            assertEquals(Reason.VerifiedHash, p.step(anlz.usbPath).reason)
            assertTrue(anlz.usbPath in fake.reads)
        }
    }

    @Test
    fun analysisChangedByAPlayerIsKeptUnlessToldOtherwise() {
        val st = state(emptyList(), files = mapOf(anlz.usbPath to FileRecord(anlz.size, "00000000000000a3", 1)))
        val sameSize = upToDate to Fake(full = matchingHashes + (anlz.usbPath to "00000000000000ff"))
        val grown = upToDate + (anlz.usbPath to UsbFile(anlz.size + 40, 0)) to Fake(full = matchingHashes)
        for ((listing, fake) in listOf(sameSize, grown)) {
            val kept = plan(listing, fake, state = st)
            assertEquals(listOf(anlz.usbPath), kept.changedOutside)
            assertEquals(Kind.Skip, kept.step(anlz.usbPath).kind)
            assertEquals(Reason.ChangedOutside, kept.step(anlz.usbPath).reason)
            assertEquals(0, kept.bytesToWrite)

            val replaced = plan(listing, fake, state = st, options = ExportPlanner.Options(overwriteChangedOutside = true))
            assertEquals(listOf(anlz.usbPath), replaced.changedOutside)
            assertEquals(Kind.Rewrite, replaced.step(anlz.usbPath).kind)
        }
    }

    @Test
    fun ourOwnOldAnalysisIsReplacedWithoutAsking() {
        val st = state(emptyList(), files = mapOf(anlz.usbPath to FileRecord(anlz.size, "00000000000000ee", 1)))
        val p = plan(upToDate, Fake(full = matchingHashes + (anlz.usbPath to "00000000000000ee")), state = st)
        assertEquals(Kind.Rewrite, p.step(anlz.usbPath).kind)
        assertTrue(p.changedOutside.isEmpty())
    }

    @Test
    fun analysisWeWereReplacingWhenInterruptedIsNotTakenForAChange() {
        val st = state(emptyList(), files = mapOf(anlz.usbPath to FileRecord(anlz.size, "00000000000000ee", 1)))
        val listing = upToDate + mapOf(
            anlz.usbPath to UsbFile(10, 5),
            anlz.usbPath + UsbLayout.TMP_SUFFIX to UsbFile(anlz.size, 5),
        )
        val p = plan(listing, state = st)
        assertEquals(Kind.Rewrite, p.step(anlz.usbPath).kind)
        assertTrue(p.changedOutside.isEmpty())
    }

    @Test
    fun theBackupOfThePreviousExportIsDeletedButNotOneOfSomebodyElse() {
        val old = "PIONEER/DeviceLibBackup/rbDevLibBaInfo_1.json"
        val notOurs = "PIONEER/DeviceLibBackup/rbDevLibBaInfo_2.json"
        val st = state(emptyList(), files = mapOf(old to FileRecord(60)))
        val p = plan(upToDate + mapOf(old to UsbFile(60), notOurs to UsbFile(60)), state = st)
        assertEquals(listOf(old), p.of(Kind.Delete).map { it.path })
        assertEquals("after the new database is in place", old, p.steps.last().path)
    }

    @Test
    fun sizeChangeIsRewriteWithoutReading() {
        val fake = Fake(full = matchingHashes)
        val p = plan(upToDate + (lib.usbPath to UsbFile(4096, 0)), fake)
        assertEquals(Reason.SizeDiffers, p.step(lib.usbPath).reason)
        assertFalse(lib.usbPath in fake.reads)
    }

    @Test
    fun orphansAreOnlyManagedFilesAndOnlyDeletedOnRequest() {
        val listing = upToDate + mapOf(
            "Contents/${h(9)}.mp3" to UsbFile(5_000_000),
            "PIONEER/USBANLZ/P000/00000009/ANLZ0000.DAT" to UsbFile(2_000),
            "DCIM/photo.jpg" to UsbFile(1_000), // not ours: never touched
            "BVAULT/state.json" to UsbFile(500),
        )
        val kept = plan(listing)
        assertEquals(listOf("Contents/${h(9)}.mp3", "PIONEER/USBANLZ/P000/00000009/ANLZ0000.DAT"), kept.orphans)
        assertEquals(5_002_000, kept.orphanBytes)
        assertTrue(kept.of(Kind.Delete).isEmpty())

        val cleaned = plan(listing, options = ExportPlanner.Options(removeOrphans = true))
        assertEquals(kept.orphans, cleaned.of(Kind.Delete).map { it.path })
        assertEquals(cleaned.freeBytes + 5_002_000, cleaned.freeAfter)
    }

    /** Milestone M24: rekordbox's names can look like ours, and its files are never ours to delete. */
    @Test
    fun theFilesOfAnotherProgramAreNeverOrphans() {
        val theirs = KeptTrack(5, "Contents/${h(5)}.mp3", "Theirs", analyzePath = "PIONEER/USBANLZ/P040/0001C81A/ANLZ0000.DAT")
        val listing = upToDate + (listOf(theirs.path) + theirs.analysisFiles).associateWith { UsbFile(1_000) }
        val state = state(emptyList()).copy(kept = listOf(theirs))
        val p = plan(listing, state = state, options = ExportPlanner.Options(removeOrphans = true))
        assertTrue(p.orphans.isEmpty())
        assertTrue(p.of(Kind.Delete).isEmpty())
        assertTrue("without the state they would look like ours", plan(listing).orphans.isNotEmpty())
    }

    @Test
    fun leftoverTempFilesAreDeletedFirst() {
        val tmp = "Contents/${h(2)}.flac${UsbLayout.TMP_SUFFIX}"
        val p = plan(upToDate - song2.usbPath + (tmp to UsbFile(10_000_000)))
        assertEquals(tmp, p.steps.first().path)
        assertEquals(Reason.LeftoverTemp, p.steps.first().reason)
        assertFalse(tmp in p.orphans)
    }

    @Test
    fun notEnoughSpaceIsBlocking() {
        val p = plan(emptyMap(), free = 10_000_000)
        assertFalse(p.fits)
        assertTrue(plan(emptyMap(), free = p.bytesRequired).fits)
    }

    @Test
    fun orphanDeletionDoesNotCountTowardsSpaceDuringTransfer() {
        val listing = mapOf("Contents/${h(9)}.mp3" to UsbFile(50_000_000))
        val p = plan(listing, free = 1_000, options = ExportPlanner.Options(removeOrphans = true))
        assertFalse("orphans are deleted after the transfer, not before", p.fits)
    }

    @Test
    fun writeOrderIsAudioThenAnlzThenOthersThenPdbLast() {
        val p = plan(emptyMap())
        val order = p.steps.map { it.path }
        assertEquals(listOf(song.usbPath, song2.usbPath), order.take(2))
        assertEquals(anlz.usbPath, order[2])
        assertEquals(UsbLayout.EXPORT_PDB, order.last())
    }
}
